package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.Details;
import org.keycloak.models.UserSessionModel;

/**
 * Removes only those user sessions of the user identified by the subject of the event that were
 * established through the identity provider the receiver is linked to. Sessions the user
 * established in another way, e.g. with a local credential or through another identity provider,
 * are kept.
 *
 * <p>Requires a linked identity provider on the receiver. Without one no session can be attributed
 * to the transmitter, and no session is removed.
 */
public class EndLinkedIdpSessionsSsfEventAction extends EndSessionsSsfEventAction {

    public static final String ID = "end-linked-idp-sessions";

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
        // brokered logins note the alias of the identity provider on the user session
        return context.getLinkedIdentityProviderAlias().equals(userSession.getNote(Details.IDENTITY_PROVIDER));
    }
}
