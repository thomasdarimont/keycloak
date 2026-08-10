package org.keycloak.ssf.receiver;

import org.keycloak.provider.Provider;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.ssf.receiver.transmitter.SsfStreamManagementClient;
import org.keycloak.ssf.receiver.transmitter.SsfTransmitterClient;
import org.keycloak.ssf.receiver.verification.SsfStreamVerificationStore;
import org.keycloak.ssf.receiver.verification.SsfVerificationClient;

/**
 * SsfProvider exposes the SSF Receiver infrastructure components.
 */
public interface SsfReceiverProvider extends Provider {

    @Override
    default void close() {
        // NOOP
    }

    SsfSecurityEventToken parseSecurityEventToken(String encodedSecurityEventToken, SsfEventContext eventContext);

    SsfEventContext createEventContext(SsfSecurityEventToken securityEventToken, SsfReceiver receiver);

    /**
     * Validates the claims of the parsed Security Event Token against the receiver configuration,
     * e.g. issuer and audience. Fails with an error response when validation fails.
     */
    void validateSecurityEventToken(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext);

    void processEvents(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext);

    SsfStreamVerificationStore verificationStore();

    SsfVerificationClient verificationClient();

    SsfTransmitterClient transmitterClient();

    SsfStreamManagementClient streamManagementClient();

}
