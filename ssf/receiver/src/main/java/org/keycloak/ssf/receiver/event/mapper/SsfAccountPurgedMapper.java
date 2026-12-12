package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.risc.RiscAccountPurged;

/**
 * Ends sessions of the user, unlinks it from the identity provider or deletes it when the transmitter reports with a RISC account-purged event that the account of the user was removed.
 */
public class SsfAccountPurgedMapper extends AbstractSingleEventSsfEventMapper {

    public static final String PROVIDER_ID = "ssf-account-purged-mapper";

    // the values of {@link SsfEventMapper#ACTION} for this mapper type, the default is ACTION_END_SESSIONS

    public static final String ACTION_END_SESSIONS = "END_SESSIONS";

    public static final String ACTION_UNLINK_USER = "UNLINK_USER";

    public static final String ACTION_DELETE_LINKED_USER = "DELETE_LINKED_USER";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.add(listProperty(ACTION, "Action",
                "What to do with the user. 'END_SESSIONS' ends its sessions. 'UNLINK_USER' ends its sessions and removes its link to the identity provider the receiver is linked to, "
                        + "so the user can still sign in in another way. 'DELETE_LINKED_USER' deletes the user for good, if it is linked to that identity provider. "
                        + "The last two require a linked identity provider.",
                List.of(ACTION_END_SESSIONS, ACTION_UNLINK_USER, ACTION_DELETE_LINKED_USER), ACTION_END_SESSIONS));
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
        return RiscAccountPurged.TYPE;
    }

    @Override
    public String getDisplayType() {
        return "Account Purged";
    }

    @Override
    public String getHelpText() {
        return "Ends sessions of the user, unlinks it from the identity provider or deletes it when the transmitter reports with a RISC account-purged event that the account of the user was removed.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        String action = trimToNull(mapper.getConfig().get(ACTION));
        if (ACTION_DELETE_LINKED_USER.equals(action)) {
            // deleting the user removes its sessions as well
            return List.of(SsfEventActions.get(PurgeLinkedUserSsfEventAction.ID));
        }
        List<SsfEventAction> actions = new ArrayList<>(SsfSessionOptions.getActions(mapper, context));
        if (ACTION_UNLINK_USER.equals(action)) {
            actions.add(SsfEventActions.get(UnlinkUserSsfEventAction.ID));
        }
        return actions;
    }
}
