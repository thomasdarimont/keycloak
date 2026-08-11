package org.keycloak.ssf.receiver.event.processor;

import org.keycloak.ssf.event.token.SsfSecurityEventToken;

/**
 * Processor for the SsfEvents contained in a {@link SsfEventContext}.
 */
public interface SsfReceiverEventProcessor {

    void processEvents(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext);

    /**
     * Validates the claims of the parsed Security Event Token against the receiver configuration,
     * e.g. issuer and audience. Fails with an error response when validation fails.
     */
    void validateSecurityEventToken(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext);
}
