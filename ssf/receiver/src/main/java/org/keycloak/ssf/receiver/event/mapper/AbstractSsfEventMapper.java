package org.keycloak.ssf.receiver.event.mapper;

import java.util.List;

import org.keycloak.broker.provider.AbstractIdentityProviderMapper;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.IdentityProviderSyncMode;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderFactory;

import org.jboss.logging.Logger;

/**
 * Base class for {@link SsfEventMapper} implementations: the settings shared by all mapper types
 * and helpers to describe their configuration.
 */
public abstract class AbstractSsfEventMapper extends AbstractIdentityProviderMapper implements SsfEventMapper {

    protected static final Logger LOG = Logger.getLogger(AbstractSsfEventMapper.class);

    public static final String[] COMPATIBLE_PROVIDERS = {SsfReceiverRegistrationProviderFactory.PROVIDER_ID};

    @Override
    public String[] getCompatibleProviders() {
        return COMPATIBLE_PROVIDERS;
    }

    @Override
    public String getDisplayCategory() {
        // the family of mapper types that handle SSF events
        return "SSF Event Handling";
    }

    @Override
    public boolean supportsSyncMode(IdentityProviderSyncMode syncMode) {
        // sync modes are a broker login concept and have no meaning for SSF events
        return true;
    }

    @Override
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

    @Override
    public boolean isRecordEvent(IdentityProviderMapperModel mapper) {
        return Boolean.parseBoolean(mapper.getConfig().get(RECORD_EVENT));
    }

    protected static ProviderConfigProperty priorityProperty() {
        ProviderConfigProperty priority = new ProviderConfigProperty();
        priority.setName(PRIORITY);
        priority.setLabel("Priority");
        priority.setHelpText("When several mappers match an event, their actions are executed by ascending priority, "
                + "mappers with the same priority by name. Defaults to 0.");
        priority.setType(ProviderConfigProperty.STRING_TYPE);
        priority.setDefaultValue(String.valueOf(DEFAULT_PRIORITY));
        return priority;
    }

    protected static ProviderConfigProperty recordEventProperty() {
        ProviderConfigProperty recordEvent = new ProviderConfigProperty();
        recordEvent.setName(RECORD_EVENT);
        recordEvent.setLabel("Record event");
        recordEvent.setHelpText("If enabled, an SSF_EVENT_RECEIVED event is recorded in the realm whenever this mapper handled an event, "
                + "including the actions that were executed. Changes to a user are recorded as events of their own in any case, "
                + "so this is mainly useful to see that an event arrived when it leads to no change.");
        recordEvent.setType(ProviderConfigProperty.BOOLEAN_TYPE);
        recordEvent.setDefaultValue("false");
        return recordEvent;
    }

    protected static ProviderConfigProperty listProperty(String name, String label, String helpText, List<String> options, String defaultValue) {
        ProviderConfigProperty property = new ProviderConfigProperty();
        property.setName(name);
        property.setLabel(label);
        property.setHelpText(helpText);
        property.setType(ProviderConfigProperty.LIST_TYPE);
        property.setOptions(options);
        property.setDefaultValue(defaultValue);
        property.setRequired(true);
        return property;
    }

    protected static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
