package org.keycloak.ssf.receiver;

import org.keycloak.models.KeycloakSession;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.event.listener.DefaultSsfReceiverEventListener;
import org.keycloak.ssf.receiver.event.listener.SsfReceiverEventListener;
import org.keycloak.ssf.receiver.event.parser.DefaultSsfSecurityEventTokenParser;
import org.keycloak.ssf.receiver.event.parser.SsfSecurityEventTokenParser;
import org.keycloak.ssf.receiver.event.processor.DefaultSsfReceiverEventProcessor;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.ssf.receiver.event.processor.SsfReceiverEventProcessor;
import org.keycloak.ssf.receiver.transmitter.DefaultSsfStreamManagementClient;
import org.keycloak.ssf.receiver.transmitter.DefaultSsfTransmitterClient;
import org.keycloak.ssf.receiver.transmitter.SsfStreamManagementClient;
import org.keycloak.ssf.receiver.transmitter.SsfTransmitterClient;
import org.keycloak.ssf.receiver.verification.DefaultSsfStreamVerificationStore;
import org.keycloak.ssf.receiver.verification.DefaultSsfVerificationClient;
import org.keycloak.ssf.receiver.verification.SsfStreamVerificationStore;
import org.keycloak.ssf.receiver.verification.SsfVerificationClient;

public class DefaultSsfReceiverProvider implements SsfReceiverProvider {

    protected final KeycloakSession session;

    protected SsfSecurityEventTokenParser securityEventTokenParser;

    protected SsfReceiverEventProcessor eventProcessor;

    protected SsfReceiverEventListener eventListener;

    protected SsfStreamVerificationStore verificationStore;

    protected SsfTransmitterClient transmitterClient;

    protected SsfVerificationClient verificationClient;

    protected SsfStreamManagementClient streamManagementClient;

    public DefaultSsfReceiverProvider(KeycloakSession session) {
        this.session = session;
    }

    protected SsfSecurityEventTokenParser getSsfEventParser() {
        if (securityEventTokenParser == null) {
            securityEventTokenParser = new DefaultSsfSecurityEventTokenParser(session);
        }
        return securityEventTokenParser;
    }

    protected SsfReceiverEventProcessor getSecurityEventProcessor() {
        if (eventProcessor == null) {
            eventProcessor = new DefaultSsfReceiverEventProcessor(
                    getEventListener(),
                    getVerificationStore()
            );
        }
        return eventProcessor;
    }

    protected SsfReceiverEventListener getEventListener() {
        if (eventListener == null) {
            eventListener = new DefaultSsfReceiverEventListener(session);
        }
        return eventListener;
    }

    protected SsfTransmitterClient getTransmitterClient() {
        if (transmitterClient == null) {
            transmitterClient = new DefaultSsfTransmitterClient(session);
        }
        return transmitterClient;
    }

    @Override
    public SsfVerificationClient verificationClient() {
        return getVerificationClient();
    }

    protected SsfVerificationClient getVerificationClient() {
        if (verificationClient == null) {
            verificationClient = new DefaultSsfVerificationClient(session);
        }
        return verificationClient;
    }

    @Override
    public SsfSecurityEventToken parseSecurityEventToken(String encodedSecurityEventToken, SsfEventContext eventContext) {
        var parser = getSsfEventParser();
        if (parser == null) {
            return null;
        }
        return parser.parseSecurityEventToken(encodedSecurityEventToken, eventContext.getReceiver());
    }

    @Override
    public void validateSecurityEventToken(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext) {
        SsfReceiverEventProcessor eventedProcessor = eventProcessor();
        if (eventedProcessor == null) {
            return;
        }
        eventedProcessor.validateSecurityEventToken(securityEventToken, eventContext);
    }

    @Override
    public void processEvents(SsfSecurityEventToken securityEventToken, SsfEventContext eventContext) {
        SsfReceiverEventProcessor eventedProcessor = eventProcessor();
        if (eventedProcessor == null) {
            return;
        }
        eventedProcessor.processEvents(securityEventToken, eventContext);
    }

    @Override
    public SsfStreamVerificationStore verificationStore() {
        return getVerificationStore();
    }

    protected SsfStreamVerificationStore getVerificationStore() {
        if (verificationStore == null) {
            verificationStore = new DefaultSsfStreamVerificationStore(session);
        }
        return verificationStore;
    }

    public SsfReceiverEventProcessor eventProcessor() {
        return getSecurityEventProcessor();
    }

    @Override
    public SsfTransmitterClient transmitterClient() {
        return getTransmitterClient();
    }

    @Override
    public SsfStreamManagementClient streamManagementClient() {
        if (streamManagementClient == null) {
            streamManagementClient = new DefaultSsfStreamManagementClient(session);
        }
        return streamManagementClient;
    }

    @Override
    public SsfEventContext createEventContext(SsfSecurityEventToken securityEventToken, SsfReceiver receiver) {

        SsfEventContext context = new SsfEventContext();
        context.setSecurityEventToken(securityEventToken);
        context.setSession(session);
        context.setReceiver(receiver);

        return context;
    }

}
