package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.Details;
import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserManager;
import org.keycloak.models.UserModel;
import org.keycloak.models.cache.UserCache;
import org.keycloak.storage.UserStoragePrivateUtil;
import org.keycloak.storage.UserStorageUtil;

import org.jboss.logging.Logger;

/**
 * Deletes the local user identified by the subject of the event, including the sessions of the
 * user. Meant for events which state that the account no longer exists at the transmitter, e.g.
 * RISC {@code account-purged}.
 *
 * <p>This cannot be undone. It therefore requires a linked identity provider on the receiver and
 * only ever deletes users that are linked to that identity provider, i.e. users that signed in
 * through the transmitter. A local user that merely shares e.g. the email of an {@code email}
 * subject is never deleted.
 *
 * <p>For a user that comes from a user storage provider, e.g. LDAP, only the local copy is
 * deleted: the event concerns the account at the transmitter, not the entry in that storage.
 * Service account users are never deleted.
 */
public class PurgeLinkedUserSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(PurgeLinkedUserSsfEventAction.class);

    public static final String ID = "purge-linked-user";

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
            LOG.debugf("Could not resolve user for SSF event, no user deleted. realm=%s eventType=%s",
                    realm.getName(), context.getEvent().getEventType());
            return;
        }

        // Deleting a user cannot be undone, so it is limited to the users the transmitter is known
        // to authenticate: those linked to the identity provider of the receiver. This holds even
        // if the receiver is configured to also resolve other users of the realm.
        String linkedAlias = context.getLinkedIdentityProviderAlias();
        if (linkedAlias == null) {
            LOG.warnf("SSF event mapper deletes users, but the receiver is not linked to an identity provider, skipping. receiver=%s mapper=%s",
                    context.getMapper().getIdentityProviderAlias(), context.getMapper().getName());
            return;
        }
        if (session.users().getFederatedIdentity(realm, user, linkedAlias) == null) {
            LOG.debugf("SSF event refers to a user that is not linked to the identity provider of the receiver, not deleting it. realm=%s userId=%s identityProvider=%s eventType=%s",
                    realm.getName(), user.getId(), linkedAlias, context.getEvent().getEventType());
            return;
        }

        if (user.getServiceAccountClientLink() != null) {
            LOG.warnf("SSF event refers to a service account user, not deleting it. realm=%s userId=%s eventType=%s",
                    realm.getName(), user.getId(), context.getEvent().getEventType());
            return;
        }

        String userId = user.getId();
        UserManager userManager = new UserManager(session);
        if (!user.isFederated()) {
            userManager.removeUser(realm, user);
        } else {
            // delete the local copy only
            userManager.removeUser(realm, user, UserStoragePrivateUtil.userLocalStorage(session));
            UserCache userCache = UserStorageUtil.userCache(session);
            if (userCache != null) {
                userCache.evict(realm, user);
            }
        }

        context.newUserEvent(EventType.USER_DELETED, userId)
                .detail(Details.IDENTITY_PROVIDER, linkedAlias)
                .success();

        LOG.infof("Deleted user in response to SSF event. realm=%s receiver=%s mapper=%s userId=%s eventType=%s",
                realm.getName(), context.getMapper().getIdentityProviderAlias(), context.getMapper().getName(),
                userId, context.getEvent().getEventType());
    }
}
