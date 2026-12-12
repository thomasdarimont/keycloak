package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.Details;
import org.keycloak.models.UserSessionModel;

/**
 * Removes only those user sessions of the user identified by the subject of the event that were
 * established through the identity provider the receiver is linked to. Sessions the user
 * established in another way, e.g. with a local credential or through another identity provider,
 * are kept.
 *
 * <p>If the subject of the event names a session at the transmitter, as CAEP session-revoked does,
 * only the sessions that originate from that session are removed: a user who signed out on one
 * device keeps the sessions established from another.
 *
 * <p>Requires a linked identity provider on the receiver. Without one no session can be attributed
 * to the transmitter, and no session is removed.
 */
public class EndLinkedIdpSessionsSsfEventAction extends EndSessionsSsfEventAction {

    public static final String ID = "end-linked-idp-sessions";

    protected static final String ALL_SESSIONS = "ALL";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        if (context.getLinkedIdentityProviderAlias() == null) {
            LOG.warnf("SSF event mapper ends the sessions of the linked identity provider, but the receiver has none, skipping. receiver=%s mapper=%s",
                    context.getMapper().getIdentityProviderAlias(), context.getMapper().getName());
            return;
        }

        super.execute(context);
    }

    @Override
    protected boolean shouldRemoveUserSession(SsfEventActionContext context, UserSessionModel userSession) {

        String linkedAlias = context.getLinkedIdentityProviderAlias();
        // brokered logins note the alias of the identity provider on the user session
        if (!linkedAlias.equals(userSession.getNote(Details.IDENTITY_PROVIDER))) {
            return false;
        }

        String transmitterSessionId = getSpecificTransmitterSessionId(context);
        if (transmitterSessionId == null) {
            return true;
        }

        // brokered logins also note the session at the identity provider they originate from, in
        // the form the identity provider uses for backchannel logout: <alias>.<sid>
        return (linkedAlias + "." + transmitterSessionId).equals(userSession.getBrokerSessionId());
    }

    /**
     * The session at the transmitter the event is limited to, or {@code null} if it refers to all
     * sessions of the user.
     */
    protected String getSpecificTransmitterSessionId(SsfEventActionContext context) {
        String sessionId = context.getSubjectSessionId();
        // The Keycloak transmitter names the session "ALL" when all sessions of a user were ended.
        // How to treat that is not settled, so it is handled as before: as no specific session.
        if (ALL_SESSIONS.equals(sessionId)) {
            return null;
        }
        return sessionId;
    }
}
