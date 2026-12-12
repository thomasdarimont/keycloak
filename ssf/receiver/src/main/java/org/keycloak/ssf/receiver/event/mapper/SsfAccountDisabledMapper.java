package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.risc.RiscAccountDisabled;

/**
 * Ends sessions of the user or disables it when the transmitter reports with a RISC account-disabled event that the account of the user was disabled.
 */
public class SsfAccountDisabledMapper extends AbstractSingleEventSsfEventMapper {

    public static final String PROVIDER_ID = "ssf-account-disabled-mapper";

    // the values of {@link SsfEventMapper#ACTION} for this mapper type, the default is ACTION_END_SESSIONS

    public static final String ACTION_END_SESSIONS = "END_SESSIONS";

    public static final String ACTION_DISABLE_USER = "DISABLE_USER";

    public static final String ACTION_DISABLE_USER_AND_END_SESSIONS = "DISABLE_USER_AND_END_SESSIONS";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.add(listProperty(ACTION, "Action",
                "What to do with the user. 'END_SESSIONS' ends its sessions, 'DISABLE_USER' disables it and keeps its sessions, "
                        + "'DISABLE_USER_AND_END_SESSIONS' does both. A disabled user is only enabled again by an 'Account Enabled' mapper of this receiver, or by an administrator.",
                List.of(ACTION_END_SESSIONS, ACTION_DISABLE_USER, ACTION_DISABLE_USER_AND_END_SESSIONS), ACTION_END_SESSIONS));
        CONFIG_PROPERTIES.addAll(SsfSessionOptions.configProperties());
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getEventType() {
        return RiscAccountDisabled.TYPE;
    }

    @Override
    public String getDisplayType() {
        return "Account Disabled";
    }

    @Override
    public String getHelpText() {
        return "Ends sessions of the user or disables it when the transmitter reports with a RISC account-disabled event that the account of the user was disabled.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        String action = trimToNull(mapper.getConfig().get(ACTION));
        List<SsfEventAction> actions = new ArrayList<>();
        if (ACTION_DISABLE_USER.equals(action) || ACTION_DISABLE_USER_AND_END_SESSIONS.equals(action)) {
            actions.add(SsfEventActions.get(DisableUserSsfEventAction.ID));
        }
        if (action == null || ACTION_END_SESSIONS.equals(action) || ACTION_DISABLE_USER_AND_END_SESSIONS.equals(action)) {
            actions.addAll(SsfSessionOptions.getActions(mapper, context));
        }
        return actions;
    }
}
