package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.keycloak.broker.provider.AbstractIdentityProviderMapper;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.IdentityProviderSyncMode;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderFactory;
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
public class SsfEventMapper extends AbstractIdentityProviderMapper {

    protected static final Logger LOG = Logger.getLogger(SsfEventMapper.class);

    public static final String PROVIDER_ID = "ssf-event-mapper";

    /**
     * The SSF event type this mapper applies to, as registry alias (e.g. {@code CaepSessionRevoked})
     * or full event type URI.
     */
    public static final String EVENT_TYPE = "ssf.eventType";

    /**
     * The id of the {@link SsfEventAction} to execute.
     */
    public static final String ACTION = "ssf.action";

    /**
     * Optional parameter of the action, its meaning depends on the action. For
     * {@link TriggerWorkflowSsfEventAction} it is the id or name of the workflow to trigger.
     */
    public static final String ACTION_PARAM = "ssf.actionParam";

    /**
     * Optional name of a top-level claim of the event payload the mapper is restricted by.
     */
    public static final String CONDITION_CLAIM = "ssf.conditionClaim";

    /**
     * Regular expression the value of the {@link #CONDITION_CLAIM} must match entirely.
     */
    public static final String CONDITION_PATTERN = "ssf.conditionPattern";

    /**
     * Optional priority of the mapper as integer. When several mappers match an event, their
     * actions are executed by ascending priority. Defaults to {@value #DEFAULT_PRIORITY}.
     */
    public static final String PRIORITY = "ssf.priority";

    public static final int DEFAULT_PRIORITY = 0;

    /**
     * Whether a {@code SSF_EVENT_RECEIVED} Keycloak event is recorded when the mapper handled an event.
     */
    public static final String RECORD_EVENT = "ssf.recordEvent";

    /**
     * Upper bound for the length of a claim value a condition is evaluated against.
     */
    protected static final int MAX_CONDITION_VALUE_LENGTH = 1024;

    public static final String[] COMPATIBLE_PROVIDERS = {SsfReceiverRegistrationProviderFactory.PROVIDER_ID};

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        ProviderConfigProperty eventType = new ProviderConfigProperty();
        eventType.setName(EVENT_TYPE);
        eventType.setLabel("SSF event type");
        eventType.setHelpText("The SSF event type this mapper applies to, as alias (e.g. CaepSessionRevoked) or full event type URI.");
        eventType.setType(ProviderConfigProperty.STRING_TYPE);
        eventType.setRequired(true);
        CONFIG_PROPERTIES.add(eventType);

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

        ProviderConfigProperty conditionClaim = new ProviderConfigProperty();
        conditionClaim.setName(CONDITION_CLAIM);
        conditionClaim.setLabel("Condition claim");
        conditionClaim.setHelpText("Optional. Name of a top-level claim of the event, e.g. credential_type. "
                + "If set, the mapper only applies when the claim is present and its value matches the condition pattern.");
        conditionClaim.setType(ProviderConfigProperty.STRING_TYPE);
        CONFIG_PROPERTIES.add(conditionClaim);

        ProviderConfigProperty conditionPattern = new ProviderConfigProperty();
        conditionPattern.setName(CONDITION_PATTERN);
        conditionPattern.setLabel("Condition pattern");
        conditionPattern.setHelpText("Regular expression the value of the condition claim must match entirely, e.g. password|otp.");
        conditionPattern.setType(ProviderConfigProperty.STRING_TYPE);
        CONFIG_PROPERTIES.add(conditionPattern);

        ProviderConfigProperty priority = new ProviderConfigProperty();
        priority.setName(PRIORITY);
        priority.setLabel("Priority");
        priority.setHelpText("When several mappers match an event, their actions are executed by ascending priority, "
                + "mappers with the same priority by name. Defaults to 0.");
        priority.setType(ProviderConfigProperty.STRING_TYPE);
        priority.setDefaultValue(String.valueOf(DEFAULT_PRIORITY));
        CONFIG_PROPERTIES.add(priority);

        ProviderConfigProperty recordEvent = new ProviderConfigProperty();
        recordEvent.setName(RECORD_EVENT);
        recordEvent.setLabel("Record event");
        recordEvent.setHelpText("If enabled, an SSF_EVENT_RECEIVED event is recorded in the realm whenever this mapper handled an event, "
                + "including the action that was executed. Useful to keep an audit trail for selected events, also for ignored ones.");
        recordEvent.setType(ProviderConfigProperty.BOOLEAN_TYPE);
        recordEvent.setDefaultValue("false");
        CONFIG_PROPERTIES.add(recordEvent);
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String[] getCompatibleProviders() {
        return COMPATIBLE_PROVIDERS;
    }

    @Override
    public String getDisplayCategory() {
        // the family of mapper types that handle SSF events, shared with future, more specific mapper types
        return "SSF Event Handling";
    }

    @Override
    public String getDisplayType() {
        return "Event Mapper";
    }

    @Override
    public String getHelpText() {
        return "Selects the action an SSF Receiver executes when it receives an SSF event of the given type.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public boolean supportsSyncMode(IdentityProviderSyncMode syncMode) {
        // sync modes are a broker login concept and have no meaning for SSF events
        return true;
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

    /**
     * The priority of the given mapper, see {@link #PRIORITY}.
     */
    public int getPriority(IdentityProviderMapperModel mapper) {
        String priority = trimToNull(mapper.getConfig().get(PRIORITY));
        if (priority == null) {
            return DEFAULT_PRIORITY;
        }
        try {
            return Integer.parseInt(priority);
        } catch (NumberFormatException e) {
            LOG.warnf("SSF event mapper has an invalid priority, using the default. receiver=%s mapper=%s priority=%s",
                    mapper.getIdentityProviderAlias(), mapper.getName(), priority);
            return DEFAULT_PRIORITY;
        }
    }

    /**
     * Whether a Keycloak event should be recorded when the given mapper handled an event.
     */
    public boolean isRecordEvent(IdentityProviderMapperModel mapper) {
        return Boolean.parseBoolean(mapper.getConfig().get(RECORD_EVENT));
    }

    /**
     * The SSF event types the given mapper handles, as full event type URIs. The receiver requests
     * the union of the event types of all its mappers when it creates its stream.
     *
     * <p>This default implementation handles the one configured event type. Mapper types that handle
     * a whole family of events override this together with {@link #matches}.
     */
    public Set<String> getHandledEventTypes(IdentityProviderMapperModel mapper, SsfEventRegistry registry) {
        String configured = trimToNull(mapper.getConfig().get(EVENT_TYPE));
        if (configured == null) {
            return Set.of();
        }
        String eventTypeForAlias = registry != null ? registry.resolveEventTypeForAlias(configured) : null;
        return Set.of(eventTypeForAlias != null ? eventTypeForAlias : configured);
    }

    protected static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
