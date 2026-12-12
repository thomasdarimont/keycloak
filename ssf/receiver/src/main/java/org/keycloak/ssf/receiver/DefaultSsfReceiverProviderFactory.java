package org.keycloak.ssf.receiver;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.keycloak.Config;
import org.keycloak.common.Profile;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.provider.EnvironmentDependentProviderFactory;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.receiver.event.mapper.AbstractSingleEventSsfEventMapper;
import org.keycloak.ssf.receiver.event.mapper.IgnoreSsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountDisabledMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountEnabledMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountPurgedMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfCredentialChangeMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfCustomEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfSessionRevokedMapper;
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
            if (event instanceof RealmModel.IdentityProviderCreatedEvent createdEvent) {
                onIdentityProviderCreated(createdEvent);
            } else if (event instanceof RealmModel.IdentityProviderRemovedEvent removedEvent) {
                onIdentityProviderRemoved(removedEvent);
            }
        });
    }

    /**
     * Creates the SSF event mappers of a newly created SSF Receiver identity provider from its
     * {@link SsfReceiverRegistrationProviderConfig#INITIAL_EVENT_TYPES initial event types} and
     * removes the selection from the receiver config again, so that the mappers are the only
     * place that defines which events are handled.
     *
     * <p>A receiver created without a selection starts without mappers and handles no events.
     * That is also the case for a receiver restored by a realm import: the selection is never
     * part of an export, and its mappers are imported as they were.
     */
    protected void onIdentityProviderCreated(RealmModel.IdentityProviderCreatedEvent createdEvent) {
        IdentityProviderModel createdIdp = createdEvent.getCreatedIdentityProvider();
        if (!SsfReceiverRegistrationProviderFactory.PROVIDER_ID.equals(createdIdp.getProviderId())) {
            return;
        }

        Set<String> initialEventTypes = new SsfReceiverRegistrationProviderConfig(createdIdp).initialEventTypes();
        if (initialEventTypes.isEmpty()) {
            return;
        }

        KeycloakSession session = createdEvent.getKeycloakSession();
        String receiverAlias = createdIdp.getAlias();

        boolean linkedToIdentityProvider = new SsfReceiverRegistrationProviderConfig(createdIdp).getLinkedIdentityProviderAlias() != null;
        SsfEventRegistry registry = SsfEventRegistry.of(session);
        Set<String> mapperNames = new HashSet<>();
        for (String aliasOrEventType : initialEventTypes) {
            String resolved = registry != null ? registry.resolveEventTypeForAlias(aliasOrEventType) : null;
            String eventType = resolved != null ? resolved : aliasOrEventType;
            session.identityProviders().createMapper(
                    initialEventMapper(receiverAlias, uniqueMapperName(eventType, mapperNames), eventType, registry, linkedToIdentityProvider));
        }
        LOG.debugf("Created initial SSF event mappers. realm=%s receiver=%s eventTypes=%s",
                createdEvent.getRealm().getName(), receiverAlias, initialEventTypes);

        createdIdp.getConfig().remove(SsfReceiverRegistrationProviderConfig.INITIAL_EVENT_TYPES);
        session.identityProviders().update(createdIdp);
    }

    /**
     * The mapper types for the events that have one of their own, by event type.
     */
    protected static final Map<String, AbstractSingleEventSsfEventMapper> TYPED_EVENT_MAPPERS = Stream.of(
                    new SsfSessionRevokedMapper(), new SsfCredentialChangeMapper(), new SsfAccountDisabledMapper(),
                    new SsfAccountEnabledMapper(), new SsfAccountPurgedMapper())
            .collect(Collectors.toMap(AbstractSingleEventSsfEventMapper::getEventType, Function.identity()));

    /**
     * The initial mapper for a selected event type. Events with a mapper type of their own get a
     * mapper of that type with its defaults, which end the sessions of the user where the event
     * indicates that they can no longer be trusted: those established through the linked identity
     * provider if the receiver has one, all sessions of the user otherwise. For every other event type there is no generally
     * sensible reaction, so it is ignored but recorded, which makes the events visible until an
     * action is chosen.
     */
    protected IdentityProviderMapperModel initialEventMapper(String receiverAlias, String mapperName, String eventType,
                                                             SsfEventRegistry registry, boolean linkedToIdentityProvider) {

        AbstractSingleEventSsfEventMapper typedMapper = TYPED_EVENT_MAPPERS.get(eventType);
        if (typedMapper != null) {
            return typedMapper.createModel(receiverAlias, mapperName, linkedToIdentityProvider);
        }

        // the mapper refers to the event by its alias where there is one, which is easier to read than the URI
        String alias = registry != null ? registry.resolveAliasForEventType(eventType) : null;
        String configuredEventType = alias != null ? alias : eventType;

        IdentityProviderMapperModel mapper = SsfCustomEventMapper.createModel(receiverAlias, mapperName, configuredEventType, IgnoreSsfEventAction.ID);
        mapper.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
        return mapper;
    }

    /**
     * Derives a mapper name from the last path segment of the event type URI, e.g. {@code session-revoked}.
     */
    protected String uniqueMapperName(String eventType, Set<String> usedNames) {
        String trimmed = eventType.endsWith("/") ? eventType.substring(0, eventType.length() - 1) : eventType;
        int lastSlash = trimmed.lastIndexOf('/');
        String baseName = lastSlash >= 0 && lastSlash < trimmed.length() - 1 ? trimmed.substring(lastSlash + 1) : trimmed;

        String name = baseName;
        for (int i = 2; !usedNames.add(name); i++) {
            name = baseName + "-" + i;
        }
        return name;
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
