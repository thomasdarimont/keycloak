package org.keycloak.ssf.receiver.event.mapper;

import java.util.List;

import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.ssf.event.SsfEvent;

import org.jboss.logging.Logger;

/**
 * Removes the user sessions of the user identified by the subject of the event.
 */
public class EndSessionsSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(EndSessionsSsfEventAction.class);

    public static final String ID = "end-sessions";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        KeycloakSession session = context.getSession();
        RealmModel realm = context.getRealm();
        SsfEvent ssfEvent = context.getEvent();

        // TODO subject is usually refering to a user, but could also be UserSession, all users of an IdentityProvider or Organization etc. so we might need to be more flexible here
        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no sessions removed. realm=%s eventType=%s",
                    realm.getName(), ssfEvent.getEventType());
            return;
        }

        // TODO should this only affect online sessions or also offline sessions?
        List<UserSessionModel> userSessions = session.sessions().getUserSessionsStream(realm, user)
                .filter(userSession -> shouldRemoveUserSession(context, userSession))
                .toList();
        if (userSessions.isEmpty()) {
            return;
        }

        boolean recordUserEvent = isUserEventRecordingEnabled(realm, EventType.USER_SESSION_DELETED);
        for (var userSession : userSessions) {
            session.sessions().removeUserSession(realm, userSession);
            if (recordUserEvent) {
                fireUserEvent(context, userSession, user);
            }
        }

        LOG.debugf("Removed %s sessions for user. realm=%s userId=%s eventType=%s",
                userSessions.size(), realm.getName(), user.getId(), ssfEvent.getEventType());
    }

    /**
     * Whether the given session of the user is to be removed. All sessions by default.
     */
    protected boolean shouldRemoveUserSession(SsfEventActionContext context, UserSessionModel userSession) {
        return true;
    }

    protected void fireUserEvent(SsfEventActionContext context, UserSessionModel userSession, UserModel user) {
        context.newUserEvent(EventType.USER_SESSION_DELETED, user.getId())
                .session(userSession.getId())
                .success();
    }

    protected boolean isUserEventRecordingEnabled(RealmModel realm, EventType eventType) {
        return realm.isEventsEnabled() && realm.getEnabledEventTypesStream().anyMatch(type -> eventType.name().equals(type));
    }
}
