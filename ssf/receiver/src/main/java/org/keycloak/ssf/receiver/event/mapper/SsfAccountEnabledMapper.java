package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.risc.RiscAccountEnabled;

/**
 * Enables the user again when the transmitter reports with a RISC account-enabled event that the account of the user was enabled, but only if the user was disabled by an 'Account Disabled' mapper of this receiver. A user disabled in another way, e.g. by an administrator, stays disabled.
 */
public class SsfAccountEnabledMapper extends AbstractSingleEventSsfEventMapper {

    public static final String PROVIDER_ID = "ssf-account-enabled-mapper";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getEventType() {
        return RiscAccountEnabled.TYPE;
    }

    @Override
    public String getDisplayType() {
        return "Account Enabled";
    }

    @Override
    public String getHelpText() {
        return "Enables the user again when the transmitter reports with a RISC account-enabled event that the account of the user was enabled, but only if the user was disabled by an 'Account Disabled' mapper of this receiver. A user disabled in another way, e.g. by an administrator, stays disabled.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        return List.of(SsfEventActions.get(EnableUserSsfEventAction.ID));
    }
}
