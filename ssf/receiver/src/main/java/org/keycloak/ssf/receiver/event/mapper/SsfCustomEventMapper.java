package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.util.JsonSerialization;

import org.jboss.logging.Logger;

/**
 * Configures how an SSF Receiver handles a received SSF event: which {@link SsfEventAction} is
 * executed for which event type, optionally restricted by a condition on a claim of the event.
 *
 * <p>This reuses the identity provider mapper infrastructure for storage, admin API and
 * import/export. The broker login hooks of {@link org.keycloak.broker.provider.IdentityProviderMapper}
 * do not apply to SSF Receivers and are left as no-ops.
 *
 * <p>Several mappers can match the same event, in which case all of their actions are executed,
 * ordered by the {@link #PRIORITY priority} of the mappers.
 *
 * <p>Matching and action lookup are instance methods so that a custom mapper type can extend this
 * class, register under its own provider id and change either.
 */
public class SsfCustomEventMapper extends AbstractSsfEventMapper {

    protected static final Logger LOG = Logger.getLogger(SsfCustomEventMapper.class);

    public static final String PROVIDER_ID = "ssf-event-mapper";

    /**
     * Optional parameter of the action, its meaning depends on the action. For
     * {@link TriggerWorkflowSsfEventAction} it is the id or name of the workflow to trigger.
     */
    public static final String ACTION_PARAM = "ssf.actionParam";

    /**
     * Upper bound for the length of a claim value a condition is evaluated against.
     */
    protected static final int MAX_CONDITION_VALUE_LENGTH = 1024;

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.add(eventTypeProperty());

        ProviderConfigProperty action = new ProviderConfigProperty();
        action.setName(ACTION);
        action.setLabel("Action");
        action.setHelpText("What to do when a matching event is received. 'end-sessions' removes the sessions of the user the event refers to, "
                + "'end-linked-idp-sessions' removes only the sessions the user established through the identity provider the receiver is linked to and, if the event names a session, only those that originate from that session, "
                + "'end-offline-sessions' removes the offline sessions of that user, which the other session actions keep, "
                + "'disable-user' disables that user, 'enable-user' enables that user again if it was disabled by this receiver, 'unlink-user' removes the link of that user to the identity provider the receiver is linked to, 'purge-linked-user' deletes that user for good if it is linked to that identity provider, 'trigger-workflow' activates the workflow named in the action parameter for that user, "
                + "'ignore' accepts the event without doing anything.");
        action.setType(ProviderConfigProperty.LIST_TYPE);
        action.setOptions(SsfEventActions.getIds());
        action.setDefaultValue(EndSessionsSsfEventAction.ID);
        action.setRequired(true);
        CONFIG_PROPERTIES.add(action);

        ProviderConfigProperty actionParam = new ProviderConfigProperty();
        actionParam.setName(ACTION_PARAM);
        actionParam.setLabel("Action parameter");
        actionParam.setHelpText("Optional parameter of the action. For 'trigger-workflow' the id or name of the workflow to trigger.");
        actionParam.setType(ProviderConfigProperty.STRING_TYPE);
        CONFIG_PROPERTIES.add(actionParam);

        CONFIG_PROPERTIES.addAll(conditionProperties());
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    protected static ProviderConfigProperty eventTypeProperty() {
        ProviderConfigProperty eventType = new ProviderConfigProperty();
        eventType.setName(EVENT_TYPE);
        eventType.setLabel("SSF event type");
        eventType.setHelpText("The SSF event type this mapper applies to, as alias (e.g. CaepSessionRevoked) or full event type URI.");
        eventType.setType(ProviderConfigProperty.STRING_TYPE);
        eventType.setRequired(true);
        return eventType;
    }

    protected static List<ProviderConfigProperty> conditionProperties() {
        ProviderConfigProperty conditionClaim = new ProviderConfigProperty();
        conditionClaim.setName(CONDITION_CLAIM);
        conditionClaim.setLabel("Condition claim");
        conditionClaim.setHelpText("Optional. Name of a top-level claim of the event, e.g. credential_type. "
                + "If set, the mapper only applies when the claim is present and its value matches the condition pattern.");
        conditionClaim.setType(ProviderConfigProperty.STRING_TYPE);

        ProviderConfigProperty conditionPattern = new ProviderConfigProperty();
        conditionPattern.setName(CONDITION_PATTERN);
        conditionPattern.setLabel("Condition pattern");
        conditionPattern.setHelpText("Regular expression the value of the condition claim must match entirely, e.g. password|otp.");
        conditionPattern.setType(ProviderConfigProperty.STRING_TYPE);
        return List.of(conditionClaim, conditionPattern);
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getDisplayType() {
        return "Custom Event (advanced)";
    }

    @Override
    public String getHelpText() {
        return "Selects the action an SSF Receiver executes when it receives an SSF event of the given type. "
                + "For events without a mapper type of their own, e.g. custom events, and for combinations the other mapper types do not offer.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    /**
     * Creates the model of an event mapper for the given receiver.
     */
    public static IdentityProviderMapperModel createModel(String receiverAlias, String name, String eventType, String actionId) {
        IdentityProviderMapperModel model = new IdentityProviderMapperModel();
        model.setName(name);
        model.setIdentityProviderAlias(receiverAlias);
        model.setIdentityProviderMapper(PROVIDER_ID);
        Map<String, String> config = new HashMap<>();
        config.put(EVENT_TYPE, eventType);
        config.put(ACTION, actionId);
        model.setConfig(config);
        return model;
    }

    /**
     * Checks whether the given mapper applies to the given event, i.e. the event type matches and
     * the optional condition is fulfilled.
     */
    @Override
    public boolean matches(IdentityProviderMapperModel mapper, SsfEvent event, SsfEventRegistry registry) {
        return matchesEventType(mapper, event, registry) && matchesCondition(mapper, event);
    }

    protected boolean matchesEventType(IdentityProviderMapperModel mapper, SsfEvent event, SsfEventRegistry registry) {

        String configured = trimToNull(mapper.getConfig().get(EVENT_TYPE));
        if (configured == null || event.getEventType() == null) {
            return false;
        }

        if (configured.equals(event.getEventType())) {
            return true;
        }

        String eventTypeForAlias = registry != null ? registry.resolveEventTypeForAlias(configured) : null;
        return event.getEventType().equals(eventTypeForAlias);
    }

    protected boolean matchesCondition(IdentityProviderMapperModel mapper, SsfEvent event) {

        String claim = trimToNull(mapper.getConfig().get(CONDITION_CLAIM));
        if (claim == null) {
            // no condition configured
            return true;
        }

        String pattern = trimToNull(mapper.getConfig().get(CONDITION_PATTERN));
        if (pattern == null) {
            LOG.warnf("SSF event mapper has a condition claim but no condition pattern and never matches. receiver=%s mapper=%s",
                    mapper.getIdentityProviderAlias(), mapper.getName());
            return false;
        }

        // only top-level string claims are supported
        Object value = JsonSerialization.mapper.convertValue(event, Map.class).get(claim);
        if (!(value instanceof String stringValue) || stringValue.length() > MAX_CONDITION_VALUE_LENGTH) {
            return false;
        }

        try {
            return Pattern.matches(pattern, stringValue);
        } catch (PatternSyntaxException e) {
            LOG.warnf("SSF event mapper has an invalid condition pattern and never matches. receiver=%s mapper=%s pattern=%s",
                    mapper.getIdentityProviderAlias(), mapper.getName(), pattern);
            return false;
        }
    }

    /**
     * The action selected by the given mapper.
     *
     * @return the action or {@code null} if the mapper refers to an unknown action
     */
    public SsfEventAction getAction(IdentityProviderMapperModel mapper) {
        return SsfEventActions.get(mapper.getConfig().get(ACTION));
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        SsfEventAction action = getAction(mapper);
        if (action == null) {
            LOG.warnf("SSF event mapper refers to an unknown action, skipping. receiver=%s mapper=%s action=%s",
                    mapper.getIdentityProviderAlias(), mapper.getName(), mapper.getConfig().get(ACTION));
            return List.of();
        }
        return List.of(action);
    }

    /**
     * The SSF event types the given mapper handles, as full event type URIs. The receiver requests
     * the union of the event types of all its mappers when it creates its stream.
     *
     * <p>This default implementation handles the one configured event type. Mapper types that handle
     * a whole family of events override this together with {@link #matches}.
     */
    @Override
    public Set<String> getHandledEventTypes(IdentityProviderMapperModel mapper, SsfEventRegistry registry) {
        String configured = trimToNull(mapper.getConfig().get(EVENT_TYPE));
        if (configured == null) {
            return Set.of();
        }
        String eventTypeForAlias = registry != null ? registry.resolveEventTypeForAlias(configured) : null;
        return Set.of(eventTypeForAlias != null ? eventTypeForAlias : configured);
    }
}
