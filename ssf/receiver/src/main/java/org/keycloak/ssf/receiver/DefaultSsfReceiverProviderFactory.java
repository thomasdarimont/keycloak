package org.keycloak.ssf.receiver;

import org.keycloak.Config;
import org.keycloak.common.Profile;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.provider.EnvironmentDependentProviderFactory;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderFactory;

import org.jboss.logging.Logger;

public class DefaultSsfReceiverProviderFactory implements SsfReceiverProviderFactory, EnvironmentDependentProviderFactory {

    protected static final Logger LOG = Logger.getLogger(DefaultSsfReceiverProviderFactory.class);

    @Override
    public String getId() {
        return "default";
    }

    @Override
    public SsfReceiverProvider create(KeycloakSession keycloakSession) {
        return new DefaultSsfReceiverProvider(keycloakSession);
    }

    @Override
    public void init(Config.Scope scope) {
    }

    @Override
    public void postInit(KeycloakSessionFactory keycloakSessionFactory) {
        keycloakSessionFactory.register(event -> {
            if (event instanceof RealmModel.IdentityProviderRemovedEvent removedEvent) {
                onIdentityProviderRemoved(removedEvent);
            }
        });
    }

    /**
     * Best-effort deletion of Keycloak-managed streams at the remote transmitter when the owning
     * SSF Receiver identity provider is removed. Failures are logged but never block the removal.
     */
    protected void onIdentityProviderRemoved(RealmModel.IdentityProviderRemovedEvent removedEvent) {

        IdentityProviderModel removedIdp = removedEvent.getRemovedIdentityProvider();
        if (!SsfReceiverRegistrationProviderFactory.PROVIDER_ID.equals(removedIdp.getProviderId())) {
            return;
        }

        SsfReceiverRegistrationProviderConfig config = new SsfReceiverRegistrationProviderConfig(removedIdp);
        String streamId = config.getStreamId();
        if (!config.isKeycloakManagedStream() || streamId == null || streamId.isBlank()) {
            return;
        }

        KeycloakSession session = removedEvent.getKeycloakSession();
        try {
            SsfReceiver receiver = resolveReceiver(session, config);
            if (receiver == null) {
                return;
            }
            SsfReceiverProvider receiverProvider = getReceiverProvider(session);
            if (receiverProvider == null) {
                return;
            }
            receiverProvider.streamManagementClient().deleteStream(receiver, streamId);
            LOG.debugf("Deleted Keycloak-managed stream at transmitter on receiver removal. realm=%s receiver=%s streamId=%s",
                    removedEvent.getRealm().getName(), config.getAlias(), streamId);
        } catch (Exception e) {
            LOG.warnf(e, "Could not delete Keycloak-managed stream at transmitter on receiver removal. realm=%s receiver=%s streamId=%s",
                    removedEvent.getRealm().getName(), config.getAlias(), streamId);
        }
    }

    protected SsfReceiverProvider getReceiverProvider(KeycloakSession session) {
        return session.getProvider(SsfReceiverProvider.class);
    }

    protected SsfReceiver resolveReceiver(KeycloakSession session, SsfReceiverRegistrationProviderConfig config) {
        return new DefaultSsfReceiver(session, config);
    }

    @Override
    public void close() {

    }

    @Override
    public boolean isSupported(Config.Scope config) {
        return Profile.isFeatureEnabled(Profile.Feature.SSF);
    }
}
