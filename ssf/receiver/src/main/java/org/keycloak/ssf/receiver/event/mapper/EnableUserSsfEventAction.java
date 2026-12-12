package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.events.EventType;
import org.keycloak.models.UserModel;

import org.jboss.logging.Logger;

/**
 * Enables the local user identified by the subject of the event again, the counterpart of
 * {@link DisableUserSsfEventAction}.
 *
 * <p>A user can be disabled for reasons the transmitter does not know about, e.g. by an
 * administrator of this realm. Therefore only users that were disabled by the
 * {@link DisableUserSsfEventAction} of the same receiver are enabled, which that action notes in
 * the user attribute {@link DisableUserSsfEventAction#DISABLED_BY_RECEIVER_ATTRIBUTE}.
 */
public class EnableUserSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(EnableUserSsfEventAction.class);

    public static final String ID = "enable-user";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {

        UserModel user = context.resolveUser();
        if (user == null) {
            LOG.debugf("Could not resolve user for SSF event, no user enabled. realm=%s eventType=%s",
                    context.getRealm().getName(), context.getEvent().getEventType());
            return;
        }

        String receiverAlias = context.getMapper().getIdentityProviderAlias();
        String disabledBy = user.getFirstAttribute(DisableUserSsfEventAction.DISABLED_BY_RECEIVER_ATTRIBUTE);
        if (!receiverAlias.equals(disabledBy)) {
            LOG.debugf("SSF event refers to a user that was not disabled by this receiver, not enabling it. realm=%s receiver=%s userId=%s eventType=%s",
                    context.getRealm().getName(), receiverAlias, user.getId(), context.getEvent().getEventType());
            return;
        }

        // the note is used up either way: if the user is enabled already, somebody else took over
        user.removeAttribute(DisableUserSsfEventAction.DISABLED_BY_RECEIVER_ATTRIBUTE);
        if (user.isEnabled()) {
            return;
        }

        user.setEnabled(true);
        context.newUserEvent(EventType.USER_ENABLED, user.getId()).success();
        LOG.debugf("Enabled user. realm=%s userId=%s eventType=%s",
                context.getRealm().getName(), user.getId(), context.getEvent().getEventType());
    }
}
