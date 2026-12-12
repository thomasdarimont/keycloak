package org.keycloak.ssf.receiver.event.mapper;

/**
 * Something an SSF Receiver does in response to a received SSF event, selected per event type
 * via an {@link SsfEventMapper}.
 */
public interface SsfEventAction {

    /**
     * Identifier of the action as stored in the {@link SsfEventMapper#ACTION} mapper config.
     */
    String getId();

    void execute(SsfEventActionContext context);
}
