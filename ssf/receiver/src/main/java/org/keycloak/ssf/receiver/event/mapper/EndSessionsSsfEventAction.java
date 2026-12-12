package org.keycloak.ssf.receiver.event.mapper;

import java.io.IOException;
import java.util.List;

import org.keycloak.events.Details;
import org.keycloak.events.EventBuilder;
import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.util.JsonSerialization;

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

        EventBuilder eventBuilder = new EventBuilder(realm, session);
        boolean recordUserEvent = isUserEventRecordingEnabled(realm, EventType.USER_SESSION_DELETED);
        for (var userSession : userSessions) {
            session.sessions().removeUserSession(realm, userSession);
            if (recordUserEvent) {
                fireUserEvent(context, ssfEvent, userSession, eventBuilder, user);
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

    protected void fireUserEvent(SsfEventActionContext context, SsfEvent ssfEvent, UserSessionModel userSession, EventBuilder eventBuilder, UserModel user) {

        SsfEventContext eventContext = context.getEventContext();
        SsfSecurityEventToken securityEventToken = eventContext.getSecurityEventToken();
        eventBuilder.event(EventType.USER_SESSION_DELETED)
                .user(user)
                .session(userSession.getId())
                .detail(Details.REASON, "user_session_revoked")
                .detail("ssf_set_jti", securityEventToken.getJti())
                .detail("ssf_set_txn", securityEventToken.getTxn())
                .detail("ssf_set_event_type", ssfEvent.getEventType())
                // the local alias of the event type, omitted if it has none
                .detail("ssf_set_event_alias", context.getEventAlias())
                .detail("ssf_set_issuer", securityEventToken.getIss())
                .detail("ssf_set_event", writeAsString(ssfEvent, "SecurityEvent"))
                .detail("ssf_set_sub_id", writeAsString(securityEventToken.getSubjectId(), "SubjectId"))
                .detail("ssf_receiver_alias", eventContext.getReceiver().getConfig().getAlias())
                .success();
    }

    protected String writeAsString(Object value, String description) {
        try {
            return JsonSerialization.writeValueAsString(value);
        } catch (IOException e) {
            LOG.warn("Failed to serialize " + description, e);
            return "Failed to serialize " + description;
        }
    }

    protected boolean isUserEventRecordingEnabled(RealmModel realm, EventType eventType) {
        return realm.isEventsEnabled() && realm.getEnabledEventTypesStream().anyMatch(type -> eventType.name().equals(type));
    }
}
