package org.keycloak.ssf.receiver.event.mapper;

/**
 * Accepts the event without doing anything. Useful to document that an event type is
 * deliberately not acted upon.
 */
public class IgnoreSsfEventAction implements SsfEventAction {

    public static final String ID = "ignore";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public void execute(SsfEventActionContext context) {
        // NOOP
    }
}
