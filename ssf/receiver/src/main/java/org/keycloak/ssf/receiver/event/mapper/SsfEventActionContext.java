package org.keycloak.ssf.receiver.event.mapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.keycloak.events.Details;
import org.keycloak.events.EventBuilder;
import org.keycloak.events.EventType;
import org.keycloak.models.FederatedIdentityModel;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.subject.ComplexSubjectId;
import org.keycloak.ssf.subject.IssuerSubjectId;
import org.keycloak.ssf.subject.OpaqueSubjectId;
import org.keycloak.ssf.subject.SubjectId;
import org.keycloak.ssf.subject.SubjectResolution;
import org.keycloak.ssf.subject.SubjectResolver;
import org.keycloak.util.JsonSerialization;

import org.jboss.logging.Logger;

/**
 * Everything an {@link SsfEventAction} needs to act on a received SSF event.
 *
 * <p>The subject is handed over as received rather than as a resolved user, because a subject
 * does not have to identify a user: it can also refer to a session or a tenant. Actions that
 * operate on a user call {@link #resolveUser()}.
 */
public class SsfEventActionContext {

    /**
     * Value of the event detail {@link Details#REASON} for changes made in response to an SSF event.
     */
    public static final String REASON_SSF_EVENT = "ssf_event";

    protected static final Logger LOG = Logger.getLogger(SsfEventActionContext.class);

    private final SsfEventContext eventContext;

    private final SsfEvent event;

    private final SubjectId subjectId;

    private final IdentityProviderMapperModel mapper;

    private final List<String> executedActionIds = new ArrayList<>();

    private boolean userResolved;

    private UserModel resolvedUser;

    public SsfEventActionContext(SsfEventContext eventContext, SsfEvent event, SubjectId subjectId, IdentityProviderMapperModel mapper) {
        this.eventContext = eventContext;
        this.event = event;
        this.subjectId = subjectId;
        this.mapper = mapper;
    }

    /**
     * The ids of the actions that were executed with this context so far, in execution order.
     */
    public List<String> getExecutedActionIds() {
        return List.copyOf(executedActionIds);
    }

    public void addExecutedAction(SsfEventAction action) {
        executedActionIds.add(action.getId());
    }

    public SsfEventContext getEventContext() {
        return eventContext;
    }

    public KeycloakSession getSession() {
        return eventContext.getSession();
    }

    public RealmModel getRealm() {
        return eventContext.getRealm();
    }

    public SsfEvent getEvent() {
        return event;
    }

    public SubjectId getSubjectId() {
        return subjectId;
    }

    /**
     * The alias of the event type of the event, e.g. {@code RiscAccountDisabled}.
     *
     * @return the alias or {@code null} if the event type has none
     */
    public String getEventAlias() {
        SsfEventRegistry registry = SsfEventRegistry.of(getSession());
        String alias = registry != null && event.getEventType() != null
                ? registry.resolveAliasForEventType(event.getEventType()) : null;
        return alias != null ? alias : event.getAlias();
    }

    /**
     * The mapper that selected the action.
     */
    public IdentityProviderMapperModel getMapper() {
        return mapper;
    }

    /**
     * The optional {@link SsfCustomEventMapper#ACTION_PARAM parameter} of the action, e.g. the workflow to trigger.
     *
     * @return the trimmed parameter or {@code null} if none is configured
     */
    public String getActionParam() {
        String actionParam = mapper.getConfig().get(SsfCustomEventMapper.ACTION_PARAM);
        if (actionParam == null || actionParam.isBlank()) {
            return null;
        }
        return actionParam.trim();
    }

    /**
     * @return the alias of the identity provider the receiver is linked to, or {@code null} if it has none
     */
    public String getLinkedIdentityProviderAlias() {
        return eventContext.getReceiver().getConfig().getLinkedIdentityProviderAlias();
    }

    /**
     * The identifier of the session the event refers to at the transmitter, if the subject names
     * one: the {@code session} member of a complex subject in {@code opaque} format, as used e.g.
     * for CAEP session-revoked. {@code null} if the subject does not refer to a session.
     */
    public String getSubjectSessionId() {
        if (subjectId instanceof ComplexSubjectId complexSubjectId
                && complexSubjectId.getSession() instanceof OpaqueSubjectId sessionSubjectId) {
            String sessionId = sessionSubjectId.getId();
            return sessionId == null || sessionId.isBlank() ? null : sessionId;
        }
        return null;
    }

    /**
     * Resolves the subject of the event to a local user.
     *
     * <p>If the receiver has a {@link SsfReceiverRegistrationProviderConfig#LINKED_IDENTITY_PROVIDER_ALIAS linked identity provider},
     * the user is resolved through the federated identities of that identity provider, see
     * {@link #resolveUserViaLinkedIdentityProvider}. Otherwise the realm-wide {@link SubjectResolver} is used.
     *
     * @return the user, or {@code null} if the subject is missing, does not identify a user or the user is unknown
     */
    public UserModel resolveUser() {
        // Resolved once per event and mapper: the result is still needed after the action ran,
        // e.g. to record the event for a user the action just deleted.
        if (!userResolved) {
            resolvedUser = doResolveUser();
            userResolved = true;
        }
        return resolvedUser;
    }

    protected UserModel doResolveUser() {
        if (subjectId == null) {
            return null;
        }

        SsfReceiverRegistrationProviderConfig receiverConfig = eventContext.getReceiver().getConfig();
        String linkedAlias = receiverConfig.getLinkedIdentityProviderAlias();
        if (linkedAlias != null) {
            return resolveUserViaLinkedIdentityProvider(linkedAlias, receiverConfig.isRestrictToLinkedIdentityProvider());
        }

        return resolveUserInRealm();
    }

    /**
     * Resolves the subject through the linked identity provider of the receiver:
     * <ul>
     *     <li>The {@code sub} of an {@code iss_sub} subject is the id of the user at the
     *     transmitter, and is looked up as federated identity of the linked identity provider.
     *     The {@code iss} needs no counterpart in the configuration of the identity provider,
     *     so this also works for SAML identity providers and for transmitters whose SSF issuer
     *     differs from the issuer they use for logins.</li>
     *     <li>Other subjects, e.g. {@code email}, are resolved in the realm.</li>
     * </ul>
     * With {@code restrict}, only users that have a federated identity of the linked identity
     * provider are returned: a transmitter can only affect the users it authenticates.
     */
    protected UserModel resolveUserViaLinkedIdentityProvider(String linkedAlias, boolean restrict) {

        KeycloakSession session = getSession();
        RealmModel realm = getRealm();

        if (session.identityProviders().getByAlias(linkedAlias) == null) {
            LOG.warnf("The linked identity provider of the SSF receiver does not exist, cannot resolve the subject. realm=%s receiver=%s linkedIdentityProvider=%s",
                    realm.getName(), eventContext.getReceiver().getConfig().getAlias(), linkedAlias);
            return null;
        }

        SubjectId userSubject = subjectId instanceof ComplexSubjectId complex ? complex.getUser() : subjectId;
        if (userSubject instanceof IssuerSubjectId issuerSubject && issuerSubject.getSub() != null) {
            UserModel user = session.users().getUserByFederatedIdentity(realm,
                    new FederatedIdentityModel(linkedAlias, issuerSubject.getSub(), null));
            if (user != null) {
                return user;
            }
        }

        UserModel user = resolveUserInRealm();
        if (user == null || !restrict) {
            return user;
        }

        if (session.users().getFederatedIdentity(realm, user, linkedAlias) == null) {
            LOG.debugf("Subject resolves to a user that is not linked to the identity provider of the SSF receiver, ignoring. realm=%s receiver=%s linkedIdentityProvider=%s userId=%s",
                    realm.getName(), eventContext.getReceiver().getConfig().getAlias(), linkedAlias, user.getId());
            return null;
        }
        return user;
    }

    protected UserModel resolveUserInRealm() {
        if (SubjectResolver.resolve(getSession(), getRealm(), subjectId) instanceof SubjectResolution.User userResolution) {
            return userResolution.user();
        }
        return null;
    }

    /**
     * Creates a Keycloak event of the given type with the details that describe the received SSF
     * event: its type, alias and content, the identifiers, issuer and subject of the SET and the
     * receiver. All events recorded for an SSF event share these details.
     * The caller adds further details and completes it with {@link EventBuilder#success()}.
     */
    public EventBuilder newEvent(EventType eventType) {

        EventBuilder eventBuilder = new EventBuilder(getRealm(), getSession())
                .event(eventType)
                .detail("ssf_receiver_alias", mapper.getIdentityProviderAlias())
                .detail("ssf_set_event_type", event.getEventType())
                // the local alias of the event type, omitted if it has none
                .detail("ssf_set_event_alias", getEventAlias())
                .detail("ssf_set_event", writeAsString(event));

        SsfSecurityEventToken securityEventToken = eventContext.getSecurityEventToken();
        if (securityEventToken != null) {
            eventBuilder.detail("ssf_set_jti", securityEventToken.getJti())
                    .detail("ssf_set_txn", securityEventToken.getTxn())
                    .detail("ssf_set_issuer", securityEventToken.getIss());
        }

        if (subjectId != null) {
            eventBuilder.detail("ssf_set_sub_id", writeAsString(subjectId));
        }

        return eventBuilder;
    }

    /**
     * Creates a Keycloak user event of the given type for a change this action made to the given
     * user. In addition to the details of {@link #newEvent(EventType)}, the detail
     * {@link Details#REASON} states that an SSF event caused the change and {@code ssf_event_mapper}
     * names the mapper whose action made it.
     * The caller adds further details and completes it with {@link EventBuilder#success()}.
     */
    public EventBuilder newUserEvent(EventType eventType, String userId) {
        return newEvent(eventType)
                .user(userId)
                .detail(Details.REASON, REASON_SSF_EVENT)
                .detail("ssf_event_mapper", mapper.getName());
    }

    protected String writeAsString(Object value) {
        try {
            return JsonSerialization.writeValueAsString(value);
        } catch (IOException e) {
            LOG.warn("Failed to serialize " + value.getClass().getSimpleName(), e);
            return null;
        }
    }
}
