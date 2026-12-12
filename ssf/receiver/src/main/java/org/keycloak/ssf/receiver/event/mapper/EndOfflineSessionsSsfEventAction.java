package org.keycloak.ssf.receiver.event.mapper;

import java.util.List;

import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.services.managers.UserSessionManager;

import org.jboss.logging.Logger;

/**
 * Removes the offline sessions of the local user identified by the subject of the event, which
 * invalidates the offline tokens issued for them.
 *
 * <p>The other session actions leave offline sessions alone, like a logout does. Combine this
 * action with them for events after which offline access must not continue either, e.g. a
 * credential change.
 */
public class EndOfflineSessionsSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(EndOfflineSessionsSsfEventAction.class);

    public static final String ID = "end-offline-sessions";

    /**
     * Event detail marking a removed session as an offline session.
     */
    public static final String DETAIL_OFFLINE_SESSION = "offline_session";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        KeycloakSession session = context.getSession();
        RealmModel realm = context.getRealm();

        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no offline sessions removed. realm=%s eventType=%s",
                    realm.getName(), context.getEvent().getEventType());
            return;
        }

        List<UserSessionModel> offlineSessions = session.sessions().getOfflineUserSessionsStream(realm, user).toList();
        if (offlineSessions.isEmpty()) {
            return;
        }

        UserSessionManager userSessionManager = new UserSessionManager(session);
        for (UserSessionModel offlineSession : offlineSessions) {
            String sessionId = offlineSession.getId();
            userSessionManager.revokeOfflineUserSession(offlineSession);
            context.newUserEvent(EventType.USER_SESSION_DELETED, user.getId())
                    .session(sessionId)
                    .detail(DETAIL_OFFLINE_SESSION, "true")
                    .success();
        }

        LOG.debugf("Removed %s offline sessions for user. realm=%s userId=%s eventType=%s",
                offlineSessions.size(), realm.getName(), user.getId(), context.getEvent().getEventType());
    }
}
