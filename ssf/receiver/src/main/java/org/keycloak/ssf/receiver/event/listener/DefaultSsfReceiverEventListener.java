package org.keycloak.ssf.receiver.event.listener;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.keycloak.events.EventBuilder;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.UserModel;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.event.caep.CaepEvent;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.event.SsfReceiverEventTypes;
import org.keycloak.ssf.receiver.event.mapper.SsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.SsfEventActionContext;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMappers;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.ssf.subject.SubjectId;
import org.keycloak.util.JsonSerialization;

import org.jboss.logging.Logger;

/**
 * Default {@link SsfReceiverEventListener} implementation.
 *
 * <p>What happens in response to an event is not decided here: it is configured per receiver via
 * {@link SsfEventMapper SSF event mappers}, each selecting an {@link SsfEventAction} for an event
 * type. This listener resolves the subject of the event and executes the actions of all matching
 * mappers, ordered by their priority. Events without a matching mapper are accepted and otherwise ignored.
 */
public class DefaultSsfReceiverEventListener implements SsfReceiverEventListener {

    protected static final Logger LOG = Logger.getLogger(DefaultSsfReceiverEventListener.class);

    protected final KeycloakSession session;

    public DefaultSsfReceiverEventListener(KeycloakSession session) {
        this.session = session;
    }

    @Override
    public void onEvent(SsfEventContext eventContext, String eventTokenJti, SsfEvent event) {

        String receiverAlias = eventContext.getReceiver().getConfig().getAlias();
        SubjectId subjectId = resolveSubjectId(eventContext, event);
        LOG.debugf("SSF event received. receiver=%s jti=%s eventType=%s eventAlias=%s subjectId=%s",
                receiverAlias, eventTokenJti, event.getEventType(), event.getAlias(), subjectId);

        SsfEventRegistry registry = SsfEventRegistry.of(session);
        List<IdentityProviderMapperModel> mappers = SsfEventMappers.getInExecutionOrder(session, receiverAlias);

        int matches = 0;
        List<SsfEventActionContext> recorded = new ArrayList<>();
        for (IdentityProviderMapperModel mapper : mappers) {
            SsfEventMapper eventMapper = getEventMapper(mapper);
            if (eventMapper == null || !eventMapper.matches(mapper, event, registry)) {
                continue;
            }
            matches++;
            SsfEventActionContext actionContext = executeAction(eventContext, event, subjectId, mapper, eventMapper);
            if (actionContext != null && eventMapper.isRecordEvent(mapper)) {
                recorded.add(actionContext);
            }
        }

        if (matches == 0) {
            LOG.debugf("No SSF event mapper matches, ignoring event. receiver=%s jti=%s eventType=%s",
                    receiverAlias, eventTokenJti, event.getEventType());
        }

        if (!recorded.isEmpty()) {
            recordEvent(recorded);
        }
    }

    protected SsfEventMapper getEventMapper(IdentityProviderMapperModel mapper) {
        return SsfEventMappers.getEventMapper(session, mapper);
    }

    /**
     * Executes the action of the given mapper.
     *
     * @return the context the action was executed with, or {@code null} if the mapper refers to an unknown action
     */
    protected SsfEventActionContext executeAction(SsfEventContext eventContext, SsfEvent event, SubjectId subjectId,
                                                  IdentityProviderMapperModel mapper, SsfEventMapper eventMapper) {

        SsfEventAction action = eventMapper.getAction(mapper);
        if (action == null) {
            LOG.warnf("SSF event mapper refers to an unknown action, skipping. receiver=%s mapper=%s action=%s",
                    mapper.getIdentityProviderAlias(), mapper.getName(), mapper.getConfig().get(SsfEventMapper.ACTION));
            return null;
        }

        LOG.debugf("Executing SSF event action. receiver=%s mapper=%s action=%s eventType=%s",
                mapper.getIdentityProviderAlias(), mapper.getName(), action.getId(), event.getEventType());
        SsfEventActionContext actionContext = new SsfEventActionContext(eventContext, event, subjectId, mapper);
        if (eventMapper.isRecordEvent(mapper)) {
            // resolve before the action runs, which may delete the user
            actionContext.resolveUser();
        }
        action.execute(actionContext);
        return actionContext;
    }

    /**
     * Records that an SSF event was received and handled. A single event is recorded per received SSF
     * event, listing the mappers that are configured to record it and their actions in execution order.
     *
     * @param actionContexts the contexts of the executed mappers that record the event, never empty
     */
    protected void recordEvent(List<SsfEventActionContext> actionContexts) {

        SsfEventActionContext first = actionContexts.get(0);
        SsfSecurityEventToken securityEventToken = first.getEventContext().getSecurityEventToken();

        String mapperNames = actionContexts.stream()
                .map(context -> context.getMapper().getName())
                .collect(Collectors.joining(","));
        String actionIds = actionContexts.stream()
                .map(context -> context.getMapper().getConfig().get(SsfEventMapper.ACTION))
                .collect(Collectors.joining(","));

        EventBuilder eventBuilder = new EventBuilder(first.getRealm(), session)
                .event(SsfReceiverEventTypes.SSF_EVENT_RECEIVED)
                .detail("ssf_set_event_type", first.getEvent().getEventType())
                // the local alias of the event type, omitted if it has none
                .detail("ssf_set_event_alias", first.getEventAlias())
                .detail("ssf_receiver_alias", first.getMapper().getIdentityProviderAlias())
                .detail("ssf_mappers", mapperNames)
                .detail("ssf_actions", actionIds);

        if (securityEventToken != null) {
            eventBuilder.detail("ssf_set_jti", securityEventToken.getJti())
                    .detail("ssf_set_txn", securityEventToken.getTxn())
                    .detail("ssf_set_issuer", securityEventToken.getIss());
        }

        if (first.getSubjectId() != null) {
            eventBuilder.detail("ssf_set_sub_id", writeAsString(first.getSubjectId()));
        }

        // resolved before the first recording mapper ran, a later action may have deleted the user
        UserModel user = first.resolveUser();
        if (user != null) {
            eventBuilder.user(user);
        }

        eventBuilder.success();
    }

    protected String writeAsString(Object value) {
        try {
            return JsonSerialization.writeValueAsString(value);
        } catch (IOException e) {
            LOG.warn("Failed to serialize " + value.getClass().getSimpleName(), e);
            return null;
        }
    }

    /**
     * Resolves the subject of the given SSF event.
     * <p>
     * With SSF 1.0 the subject of a security event is conveyed via the SET-level {@code sub_id} claim.
     * Earlier SSE CAEP versions transmitted the subject as an event-level {@code subject} claim, which is
     * still used by some transmitters (e.g. Apple Business Manager) and serves as a fallback here.
     */
    protected SubjectId resolveSubjectId(SsfEventContext eventContext, SsfEvent event) {

        SsfSecurityEventToken securityEventToken = eventContext.getSecurityEventToken();
        if (securityEventToken != null && securityEventToken.getSubjectId() != null) {
            return securityEventToken.getSubjectId();
        }

        if (event instanceof CaepEvent caepEvent) {
            return caepEvent.getSubjectId();
        }

        return null;
    }
}
