package org.keycloak.ssf.receiver.registration;

import org.keycloak.broker.provider.IdentityProvider;
import org.keycloak.broker.provider.IdentityProviderMapper;
import org.keycloak.events.EventBuilder;
import org.keycloak.keys.PublicKeyStorageProvider;
import org.keycloak.keys.PublicKeyStorageUtils;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.receiver.DefaultSsfReceiver;
import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMapper;
import org.keycloak.ssf.receiver.keys.TransmitterPublicKeyLoader;
import org.keycloak.ssf.receiver.resources.SsfReceiverEndpoint;

/**
 * SsfReceiverRegistrationProvider is an adapter that uses the Identity Provider infrastructure to manage SSF Receivers.
 */
public class SsfReceiverRegistrationProvider implements IdentityProvider<SsfReceiverRegistrationProviderConfig> {

    private final KeycloakSession session;

    private final SsfReceiverRegistrationProviderConfig model;

    public SsfReceiverRegistrationProvider(KeycloakSession session, SsfReceiverRegistrationProviderConfig model) {
        this.session = session;
        this.model = model;
    }

    @Override
    public SsfReceiverRegistrationProviderConfig getConfig() {
        return new SsfReceiverRegistrationProviderConfig(model);
    }

    /**
     * Exposes the SET push delivery endpoint for this receiver at {@code /realms/{realm}/broker/{alias}/endpoint}.
     */
    @Override
    public Object callback(RealmModel realm, EventBuilder event) {
        return new SsfReceiverEndpoint(session, realm, event, createReceiver());
    }

    /**
     * SSF Receivers are not used for user authentication, so broker login mappers do not apply.
     * Only {@link SsfEventMapper SSF event mappers} are supported.
     */
    @Override
    public boolean isMapperSupported(IdentityProviderMapper mapper) {
        return mapper instanceof SsfEventMapper;
    }

    @Override
    public boolean reloadKeys() {
        if (!model.isEnabled()) {
            return false;
        }

        SsfReceiver receiver = createReceiver();
        TransmitterMetadata transmitterMetadata = receiver.refreshTransmitterMetadata();
        if (transmitterMetadata == null || transmitterMetadata.getJwksUri() == null) {
            return false;
        }

        String modelKey = PublicKeyStorageUtils.getIdpModelCacheKey(session.getContext().getRealm().getId(), model.getInternalId());
        PublicKeyStorageProvider keyStorage = session.getProvider(PublicKeyStorageProvider.class);
        return keyStorage.reloadKeys(modelKey, new TransmitterPublicKeyLoader(session, transmitterMetadata));
    }

    protected SsfReceiver createReceiver() {
        return new DefaultSsfReceiver(session, getConfig());
    }

    @Override
    public void close() {
        // NOOP
    }
}
