package org.keycloak.ssf.receiver.verification;

import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpRequest;
import org.keycloak.models.KeycloakSession;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.receiver.transmitter.TransmitterClientAuthenticator;

import org.jboss.logging.Logger;

public class DefaultSsfVerificationClient implements SsfVerificationClient {

    protected static final Logger LOG = Logger.getLogger(DefaultSsfVerificationClient.class);

    protected final KeycloakSession session;

    protected final TransmitterClientAuthenticator transmitterClientAuthenticator;

    public DefaultSsfVerificationClient(KeycloakSession session) {
        this.session = session;
        this.transmitterClientAuthenticator = new TransmitterClientAuthenticator(session);
    }

    @Override
    public void requestVerification(SsfReceiver receiver, TransmitterMetadata metadata, String state) {

        var verificationRequest = new SsfStreamVerificationRequest();
        verificationRequest.setStreamId(receiver.getConfig().getStreamId());
        verificationRequest.setState(state);

        LOG.debugf("Sending verification request to %s. %s", metadata.getVerificationEndpoint(), verificationRequest);
        var verificationHttpCall = prepareHttpCall(metadata.getVerificationEndpoint(),
                receiver.getConfig(),
                verificationRequest);
        try (var response = verificationHttpCall.asResponse()) {
            LOG.debugf("Received verification response. status=%s", response.getStatus());

            if (response.getStatus() != 204) {
                throw new SsfStreamVerificationException("Expected a 204 response but got: " + response.getStatus());
            }
        } catch (SsfStreamVerificationException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamVerificationException("Could not send verification request", e);
        }
    }

    protected SimpleHttpRequest prepareHttpCall(String verifyUri,
                                                SsfReceiverRegistrationProviderConfig config,
                                                SsfStreamVerificationRequest verificationRequest) {
        SimpleHttpRequest httpRequest = createHttpClient(session).doPost(verifyUri);
        transmitterClientAuthenticator.authenticate(httpRequest, config);
        return httpRequest.json(verificationRequest);
    }

    protected SimpleHttp createHttpClient(KeycloakSession session) {
        return SimpleHttp.create(session);
    }
}
