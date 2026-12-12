package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.Details;
import org.keycloak.events.EventType;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;

import org.jboss.logging.Logger;

/**
 * Removes the link between the local user identified by the subject of the event and the identity
 * provider the receiver is linked to. The user itself, its sessions and its links to other
 * identity providers are kept, so the user can still sign in in another way but no longer through
 * the account at the transmitter.
 *
 * <p>A less drastic alternative to {@link PurgeLinkedUserSsfEventAction} for events which state that the
 * account no longer exists at the transmitter, in particular for users that are linked to several
 * identity providers. Combine with {@link EndLinkedIdpSessionsSsfEventAction} to also remove the
 * sessions established through the identity provider.
 *
 * <p>Requires a linked identity provider on the receiver.
 */
public class UnlinkUserSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(UnlinkUserSsfEventAction.class);

    public static final String ID = "unlink-user";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        RealmModel realm = context.getRealm();

        String linkedAlias = context.getLinkedIdentityProviderAlias();
        if (linkedAlias == null) {
            LOG.warnf("SSF event mapper unlinks users from the linked identity provider, but the receiver has none, skipping. receiver=%s mapper=%s",
                    context.getMapper().getIdentityProviderAlias(), context.getMapper().getName());
            return;
        }

        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no user unlinked. realm=%s eventType=%s",
                    realm.getName(), context.getEvent().getEventType());
            return;
        }

        boolean unlinked = context.getSession().users().removeFederatedIdentity(realm, user, linkedAlias);
        if (unlinked) {
            context.newUserEvent(EventType.REMOVE_FEDERATED_IDENTITY, user.getId())
                    .detail(Details.IDENTITY_PROVIDER, linkedAlias)
                    .success();
        }
        LOG.debugf("Unlinked user from identity provider. realm=%s userId=%s identityProvider=%s unlinked=%s eventType=%s",
                realm.getName(), user.getId(), linkedAlias, unlinked, context.getEvent().getEventType());
    }
}
