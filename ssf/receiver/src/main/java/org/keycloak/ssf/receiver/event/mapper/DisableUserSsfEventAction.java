package org.keycloak.ssf.receiver.event.mapper;

import org.keycloak.models.UserModel;

import org.jboss.logging.Logger;

/**
 * Disables the local user identified by the subject of the event. Existing sessions of the
 * user are left alone, combine with {@link EndSessionsSsfEventAction} to also remove them.
 * Service account users are never disabled.
 */
public class DisableUserSsfEventAction implements SsfEventAction {

    protected static final Logger LOG = Logger.getLogger(DisableUserSsfEventAction.class);

    public static final String ID = "disable-user";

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
        LOG.debugf("Disabled user. realm=%s userId=%s eventType=%s",
                context.getRealm().getName(), user.getId(), context.getEvent().getEventType());
    }
}
