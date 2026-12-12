package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.EventType;
import org.keycloak.models.UserModel;

import org.jboss.logging.Logger;

/**
 * Disables the local user identified by the subject of the event. Existing sessions of the
 * user are left alone, combine with {@link EndSessionsSsfEventAction} to also remove them.
 * Service account users are never disabled.
 *
 * <p>The receiver that disabled a user is noted in the user attribute
 * {@link #DISABLED_BY_RECEIVER_ATTRIBUTE}, so that {@link EnableUserSsfEventAction} only enables
 * users again that were disabled this way.
 */
public class DisableUserSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(DisableUserSsfEventAction.class);

    public static final String ID = "disable-user";

    /**
     * User attribute holding the alias of the receiver that disabled the user.
     */
    public static final String DISABLED_BY_RECEIVER_ATTRIBUTE = "ssf.disabledByReceiver";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no user disabled. realm=%s eventType=%s",
                    context.getRealm().getName(), context.getEvent().getEventType());
            return;
        }

        // disabling the service account user of a client would break that client
        if (user.getServiceAccountClientLink() != null) {
            LOG.warnf("SSF event refers to a service account user, not disabling it. realm=%s userId=%s eventType=%s",
                    context.getRealm().getName(), user.getId(), context.getEvent().getEventType());
            return;
        }

        if (!user.isEnabled()) {
            return;
        }

        user.setEnabled(false);
        user.setSingleAttribute(DISABLED_BY_RECEIVER_ATTRIBUTE, context.getMapper().getIdentityProviderAlias());
        context.newUserEvent(EventType.USER_DISABLED, user.getId()).success();
        LOG.debugf("Disabled user. realm=%s userId=%s eventType=%s",
                context.getRealm().getName(), user.getId(), context.getEvent().getEventType());
    }
}
