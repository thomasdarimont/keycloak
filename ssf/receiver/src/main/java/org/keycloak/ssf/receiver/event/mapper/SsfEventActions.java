package org.keycloak.ssf.receiver.event.mapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@link SsfEventAction actions} that can be selected in an {@link SsfCustomEventMapper}.
 */
public final class SsfEventActions {

    private static final Map<String, SsfEventAction> ACTIONS = new LinkedHashMap<>();

    static {
        register(new EndSessionsSsfEventAction());
        register(new EndLinkedIdpSessionsSsfEventAction());
        register(new EndOfflineSessionsSsfEventAction());
        register(new DisableUserSsfEventAction());
        register(new EnableUserSsfEventAction());
        register(new UnlinkUserSsfEventAction());
        register(new PurgeLinkedUserSsfEventAction());
        register(new TriggerWorkflowSsfEventAction());
        register(new IgnoreSsfEventAction());
    }

    private SsfEventActions() {
    }

    private static void register(SsfEventAction action) {
        ACTIONS.put(action.getId(), action);
    }

    /**
     * @return the action with the given id or {@code null} if there is none
     */
    public static SsfEventAction get(String actionId) {
        return actionId == null ? null : ACTIONS.get(actionId);
    }

    public static List<String> getIds() {
        return List.copyOf(ACTIONS.keySet());
    }
}
