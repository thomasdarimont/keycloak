package org.keycloak.ssf.receiver;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.ws.rs.core.Response;

import org.keycloak.common.util.SecretGenerator;
import org.keycloak.common.util.Time;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.models.utils.KeycloakModelUtils;
import org.keycloak.services.Urls;
import org.keycloak.ssf.Ssf;
import org.keycloak.ssf.SsfException;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.receiver.event.mapper.SsfEventActionContext;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMappers;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.receiver.transmitter.SsfStreamManagementClient;
import org.keycloak.ssf.receiver.transmitter.SsfStreamManagementException;
import org.keycloak.ssf.receiver.transmitter.SsfTransmitterClient;
import org.keycloak.ssf.receiver.verification.SsfStreamVerificationState;
import org.keycloak.ssf.receiver.verification.SsfStreamVerificationStore;
import org.keycloak.ssf.stream.CreateStreamRequest;
import org.keycloak.ssf.stream.PushDeliveryMethodRepresentation;
import org.keycloak.ssf.stream.SsfStreamRepresentation;
import org.keycloak.ssf.stream.StreamStatus;
import org.keycloak.urls.UrlType;

import org.jboss.logging.Logger;

public class DefaultSsfReceiver implements SsfReceiver {

    protected static final Logger LOG = Logger.getLogger(DefaultSsfReceiver.class);

    protected final KeycloakSession session;

    protected final SsfReceiverProvider receiverProvider;

    protected SsfReceiverRegistrationProviderConfig receiverProviderConfig;

    public DefaultSsfReceiver(KeycloakSession session, SsfReceiverRegistrationProviderConfig receiverProviderConfig) {
        this.session = session;
        this.receiverProvider = session.getProvider(SsfReceiverProvider.class);
        this.receiverProviderConfig = receiverProviderConfig;
    }

    @Override
    public SsfReceiverRegistrationProviderConfig getConfig() {
        return receiverProviderConfig;
    }

    @Override
    public void close() {
        // NOOP
    }

    @Override
    public TransmitterMetadata refreshTransmitterMetadata() {

        SsfTransmitterClient transmitterClient = receiverProvider.transmitterClient();

        RealmModel realm = session.getContext().getRealm();
        boolean cleared = transmitterClient.clearTransmitterMetadata(this);
        if (cleared) {
            LOG.debugf("Cleared Transmitter metadata. realm=%s receiver=%s", realm.getName(), receiverProviderConfig.getAlias());
        }

        TransmitterMetadata transmitterMetadata = transmitterClient.loadTransmitterMetadata(this);

        LOG.debugf("Refreshed Transmitter metadata. realm=%s receiver=%s", realm.getName(), receiverProviderConfig.getAlias());

        return transmitterMetadata;
    }

    @Override
    public String getTransmitterConfigUrl() {

        String transmitterConfigUrl = receiverProviderConfig.getSsfConfigurationUrl();
        if (transmitterConfigUrl == null) {
            String configUrl = receiverProviderConfig.getIssuer();
            if (configUrl == null) {
                throw new SsfException("Issuer is not configured for receiver: " + receiverProviderConfig.getAlias());
            }
            if (!configUrl.endsWith("/")) {
                configUrl += "/";
            }
            transmitterConfigUrl = configUrl + Ssf.SSF_WELL_KNOWN_METADATA_PATH;
        }

        return transmitterConfigUrl;
    }

    @Override
    public TransmitterMetadata getTransmitterMetadata() {

        SsfTransmitterClient transmitterClient = receiverProvider.transmitterClient();
        TransmitterMetadata transmitterMetadata = transmitterClient.loadTransmitterMetadata(this);
        return transmitterMetadata;
    }

    @Override
    public void requestVerification() {

        SsfStreamVerificationStore storage = receiverProvider.verificationStore();

        // clear any pending verification state
        RealmModel realm = session.getContext().getRealm();
        SsfStreamVerificationState verificationState = storage.getVerificationState(realm, receiverProviderConfig.getAlias(), receiverProviderConfig.getStreamId());
        if (verificationState != null) {
            LOG.debugf("Resetting pending verification state for stream. %s", verificationState);
            storage.clearVerificationState(realm, receiverProviderConfig.getAlias(), receiverProviderConfig.getStreamId());
        }

        SsfTransmitterClient ssfTransmitterClient = receiverProvider.transmitterClient();
        TransmitterMetadata transmitterMetadata = ssfTransmitterClient.loadTransmitterMetadata(this);
        String state = UUID.randomUUID().toString();

        String receiverAlias = receiverProviderConfig.getAlias();
        String streamId = receiverProviderConfig.getStreamId();
        String realmId = realm.getId();

        // Store verification state in a separate transaction to ensure it is committed
        // before the outbound HTTP call to the transmitter. The transmitter may send
        // the verification event back immediately, and the push endpoint handling that
        // event runs in a different transaction that must be able to read the state.
        KeycloakSessionFactory sessionFactory = session.getKeycloakSessionFactory();
        KeycloakModelUtils.runJobInTransaction(sessionFactory, innerSession -> {
            RealmModel innerRealm = innerSession.realms().getRealm(realmId);
            SsfReceiverProvider innerReceiverProvider = innerSession.getProvider(SsfReceiverProvider.class);
            innerReceiverProvider.verificationStore().setVerificationState(innerRealm, receiverAlias, streamId, state);
        });

        receiverProvider.verificationClient().requestVerification(this, transmitterMetadata, state);
    }

    @Override
    public SsfStreamRepresentation createStream() {

        if (!isBlank(receiverProviderConfig.getStreamId())) {
            throw new SsfException("Receiver already has a stream configured: " + receiverProviderConfig.getStreamId());
        }

        Set<String> requestedEventTypes = requestedEventTypes();
        if (requestedEventTypes.isEmpty()) {
            // a stream that requests no events would be created successfully and then silently do nothing
            throw new SsfStreamManagementException(
                    "The receiver has no SSF event mappers. Add at least one mapper for the events to handle before creating the stream.",
                    Response.Status.BAD_REQUEST.getStatusCode());
        }

        // Generate a push authorization secret if none was configured, so ad-hoc created
        // streams never leave the push endpoint protected by the SET signature alone.
        String pushAuthorizationHeader = receiverProviderConfig.getPushAuthorizationHeader();
        if (isBlank(pushAuthorizationHeader)) {
            pushAuthorizationHeader = SecretGenerator.getInstance().randomString(32);
            receiverProviderConfig.setPushAuthorizationHeader(pushAuthorizationHeader);
        }

        CreateStreamRequest createStreamRequest = new CreateStreamRequest();
        createStreamRequest.setDescription(createStreamDescription());
        createStreamRequest.setEventsRequested(requestedEventTypes);
        PushDeliveryMethodRepresentation delivery = new PushDeliveryMethodRepresentation(
                getPushEndpointUri(),
                // The wire value carries the Bearer prefix, the config value is the bare token.
                "Bearer " + pushAuthorizationHeader);
        createStreamRequest.setDelivery(delivery);

        SsfStreamManagementClient streamManagementClient = receiverProvider.streamManagementClient();
        SsfStreamRepresentation stream = streamManagementClient.createStream(this, createStreamRequest);

        if (stream == null || isBlank(stream.getId())) {
            throw new SsfException("Transmitter did not return a stream id on stream creation");
        }

        receiverProviderConfig.setStreamId(stream.getId());
        receiverProviderConfig.setStreamManagedByKeycloak(true);
        applyStreamState(stream, createStreamRequest.getEventsRequested());

        session.identityProviders().update(receiverProviderConfig);

        RealmModel realm = session.getContext().getRealm();
        LOG.debugf("Created stream at transmitter. realm=%s receiver=%s streamId=%s",
                realm.getName(), receiverProviderConfig.getAlias(), stream.getId());

        return stream;
    }

    @Override
    public SsfStreamRepresentation fetchStream() {

        String streamId = receiverProviderConfig.getStreamId();
        if (isBlank(streamId)) {
            throw new SsfException("Receiver has no stream configured: " + receiverProviderConfig.getAlias());
        }

        return receiverProvider.streamManagementClient().getStream(this, streamId);
    }

    @Override
    public SsfStreamRepresentation refreshStream() {

        SsfStreamRepresentation stream = fetchStream();
        if (stream == null) {
            return null;
        }

        applyStreamState(stream, null);
        refreshStreamStatus();
        session.identityProviders().update(receiverProviderConfig);

        RealmModel realm = session.getContext().getRealm();
        LOG.debugf("Refreshed stream state from transmitter. realm=%s receiver=%s streamId=%s",
                realm.getName(), receiverProviderConfig.getAlias(), receiverProviderConfig.getStreamId());

        return stream;
    }

    @Override
    public SsfStreamRepresentation syncStream() {

        String streamId = receiverProviderConfig.getStreamId();
        if (isBlank(streamId)) {
            throw new SsfException("Receiver has no stream configured: " + receiverProviderConfig.getAlias());
        }

        if (!receiverProviderConfig.isKeycloakManagedStream()) {
            throw new SsfStreamManagementException(
                    "The stream was not created by Keycloak. Change the events requested by the stream at the transmitter and refresh the stream.",
                    Response.Status.CONFLICT.getStatusCode());
        }

        Set<String> requestedEventTypes = requestedEventTypes();
        if (requestedEventTypes.isEmpty()) {
            throw new SsfStreamManagementException(
                    "The receiver has no SSF event mappers. Add at least one mapper for the events to handle, or delete the stream.",
                    Response.Status.BAD_REQUEST.getStatusCode());
        }

        SsfStreamRepresentation stream = receiverProvider.streamManagementClient()
                .updateStreamEventsRequested(this, streamId, requestedEventTypes);

        applyStreamState(stream, requestedEventTypes);
        refreshStreamStatus();
        session.identityProviders().update(receiverProviderConfig);

        RealmModel realm = session.getContext().getRealm();
        LOG.debugf("Synced events requested by stream with event mappers. realm=%s receiver=%s streamId=%s eventTypes=%s",
                realm.getName(), receiverProviderConfig.getAlias(), streamId, requestedEventTypes);

        return stream;
    }

    @Override
    public SsfReceiverStreamSyncStatus getStreamSyncStatus() {

        SsfEventRegistry registry = SsfEventRegistry.of(session);

        String streamId = receiverProviderConfig.getStreamId();
        boolean hasStream = !isBlank(streamId);
        Set<String> requested = storedEventTypes(receiverProviderConfig.getStreamEventsRequested(), registry);
        Set<String> delivered = storedEventTypes(receiverProviderConfig.getStreamEventsDelivered(), registry);
        // e.g. an externally created stream whose state was never refreshed
        boolean streamStateKnown = !requested.isEmpty() || !delivered.isEmpty();

        SsfReceiverStreamSyncStatus status = new SsfReceiverStreamSyncStatus();
        status.setStreamId(hasStream ? streamId : null);
        status.setKeycloakManaged(receiverProviderConfig.isKeycloakManagedStream());
        status.setLastRefreshedAt(receiverProviderConfig.getStreamLastRefreshedAt());

        String linkedAlias = receiverProviderConfig.getLinkedIdentityProviderAlias();
        status.setLinkedIdentityProviderAlias(linkedAlias);
        status.setLinkedIdentityProviderMissing(linkedAlias != null && session.identityProviders().getByAlias(linkedAlias) == null);

        // lets the mappers evaluate their configuration against this receiver, without an event
        SsfEventContext configurationContext = new SsfEventContext();
        configurationContext.setSession(session);
        configurationContext.setReceiver(this);

        Set<String> handled = new LinkedHashSet<>();
        // in execution order, which is also the order of the mappers in the returned status
        SsfEventMappers.getInExecutionOrder(session, receiverProviderConfig.getAlias()).forEach(mapper -> {
            SsfEventMapper eventMapper = SsfEventMappers.getEventMapper(session, mapper);

            SsfReceiverStreamSyncStatus.MapperStatus mapperStatus = new SsfReceiverStreamSyncStatus.MapperStatus();
            mapperStatus.setName(mapper.getName());
            mapperStatus.setPriority(eventMapper.getPriority(mapper));

            SsfReceiverStreamSyncStatus.State mapperState = hasStream
                    ? SsfReceiverStreamSyncStatus.State.DELIVERED : SsfReceiverStreamSyncStatus.State.NO_STREAM;
            for (String eventType : eventMapper.getHandledEventTypes(mapper, registry)) {
                handled.add(eventType);

                SsfReceiverStreamSyncStatus.State eventState;
                if (!hasStream) {
                    eventState = SsfReceiverStreamSyncStatus.State.NO_STREAM;
                } else if (!streamStateKnown) {
                    eventState = SsfReceiverStreamSyncStatus.State.UNKNOWN;
                } else if (!requested.contains(eventType)) {
                    eventState = SsfReceiverStreamSyncStatus.State.PENDING_SYNC;
                    status.getNotRequested().add(eventType);
                } else if (!delivered.contains(eventType)) {
                    eventState = SsfReceiverStreamSyncStatus.State.NOT_DELIVERED;
                    status.getNotDelivered().add(eventType);
                } else {
                    eventState = SsfReceiverStreamSyncStatus.State.DELIVERED;
                }

                mapperStatus.getEventTypes().put(eventType, eventState);
                String eventAlias = registry != null ? registry.resolveAliasForEventType(eventType) : null;
                mapperStatus.getEventAliases().add(eventAlias != null ? eventAlias : eventType);
                if (eventState.compareTo(mapperState) > 0) {
                    mapperState = eventState;
                }
            }
            mapperStatus.setState(mapperState);
            // what the mapper does as configured, e.g. for the mapper list of the admin console
            eventMapper.getActions(mapper, new SsfEventActionContext(configurationContext, null, null, mapper))
                    .forEach(action -> mapperStatus.getActions().add(action.getId()));
            status.getMappers().put(mapper.getId(), mapperStatus);
        });

        if (hasStream && streamStateKnown) {
            requested.stream().filter(eventType -> !handled.contains(eventType)).forEach(status.getRequestedWithoutMapper()::add);
        }

        status.setInSync(hasStream && streamStateKnown
                && status.getNotRequested().isEmpty() && status.getRequestedWithoutMapper().isEmpty());

        return status;
    }

    /**
     * Parses a persisted, comma-separated event type list (aliases or full event type URIs) into
     * full event type URIs.
     */
    protected Set<String> storedEventTypes(String stored, SsfEventRegistry registry) {
        Set<String> eventTypes = new LinkedHashSet<>();
        if (isBlank(stored)) {
            return eventTypes;
        }
        for (String aliasOrEventType : stored.split(",")) {
            String trimmed = aliasOrEventType.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String eventType = registry != null ? registry.resolveEventTypeForAlias(trimmed) : null;
            eventTypes.add(eventType != null ? eventType : trimmed);
        }
        return eventTypes;
    }

    /**
     * {@inheritDoc}
     * <p>
     * SSF 1.0 §7.1.1.5 requires a {@code stream_id} on deletion, so only the locally configured
     * stream is ever deleted — never other streams the caller may own at the transmitter.
     */
    @Override
    public void deleteStream() {

        String streamId = receiverProviderConfig.getStreamId();
        if (isBlank(streamId)) {
            throw new SsfException("Receiver has no stream configured: " + receiverProviderConfig.getAlias());
        }

        receiverProvider.streamManagementClient().deleteStream(this, streamId);

        receiverProviderConfig.getConfig().remove(SsfReceiverRegistrationProviderConfig.STREAM_ID);
        receiverProviderConfig.setStreamManagedByKeycloak(false);
        receiverProviderConfig.setStreamEventsDelivered(null);
        receiverProviderConfig.setStreamEventsRequested(null);
        receiverProviderConfig.setStreamEventsSupported(null);
        receiverProviderConfig.setStreamStatus(null);
        receiverProviderConfig.setStreamLastRefreshedAt(null);

        session.identityProviders().update(receiverProviderConfig);

        RealmModel realm = session.getContext().getRealm();
        LOG.debugf("Deleted stream at transmitter. realm=%s receiver=%s streamId=%s",
                realm.getName(), receiverProviderConfig.getAlias(), streamId);
    }

    /**
     * Applies the transmitter-provided stream state to the receiver configuration:
     * {@code events_requested} / {@code events_delivered} snapshots and — if none was configured —
     * the transmitter-assigned audience. {@code fallbackEventsRequested} covers transmitters that
     * omit {@code events_requested} in the create response.
     */
    protected void applyStreamState(SsfStreamRepresentation stream, Set<String> fallbackEventsRequested) {

        List<String> eventsRequested = urisToStrings(stream.getEventsRequested());
        if (eventsRequested.isEmpty() && fallbackEventsRequested != null) {
            eventsRequested = List.copyOf(fallbackEventsRequested);
        }
        receiverProviderConfig.setStreamEventsRequested(joinEventTypesAsAliases(eventsRequested));
        receiverProviderConfig.setStreamEventsDelivered(joinEventTypesAsAliases(urisToStrings(stream.getEventsDelivered())));
        receiverProviderConfig.setStreamEventsSupported(joinEventTypesAsAliases(urisToStrings(stream.getEventsSupported())));

        receiverProviderConfig.setStreamLastRefreshedAt((long) Time.currentTime());

        // The transmitter assigns the aud claim of the stream, adopt it if none was configured.
        String audience = audienceToString(stream.getAudience());
        if (isBlank(receiverProviderConfig.getStreamAudience()) && !isBlank(audience)) {
            receiverProviderConfig.setStreamAudience(audience);
        }
    }

    protected String createStreamDescription() {
        String description = receiverProviderConfig.getDescription();
        if (!isBlank(description)) {
            return description;
        }
        return "Keycloak SSF Receiver " + receiverProviderConfig.getAlias();
    }

    /**
     * Updates the persisted stream status from the transmitter's status endpoint. Best-effort —
     * transmitters without a status endpoint or transient failures keep the last known status.
     */
    protected void refreshStreamStatus() {
        try {
            StreamStatus streamStatus = receiverProvider.streamManagementClient()
                    .getStreamStatus(this, receiverProviderConfig.getStreamId());
            if (streamStatus != null && !isBlank(streamStatus.getStatus())) {
                receiverProviderConfig.setStreamStatus(streamStatus.getStatus());
            }
        } catch (Exception e) {
            LOG.debugf(e, "Could not read stream status from transmitter. receiver=%s", receiverProviderConfig.getAlias());
        }
    }

    /**
     * The {@code events_requested} for an ad-hoc created stream, as full event type URIs: exactly
     * the event types handled by the SSF event mappers of this receiver.
     */
    protected Set<String> requestedEventTypes() {
        return eventTypesHandledByMappers(SsfEventRegistry.of(session));
    }

    /**
     * The event types handled by the SSF event mappers of this receiver.
     */
    protected Set<String> eventTypesHandledByMappers(SsfEventRegistry registry) {
        Set<String> eventTypes = new LinkedHashSet<>();
        SsfEventMappers.getInExecutionOrder(session, receiverProviderConfig.getAlias()).forEach(mapper ->
                eventTypes.addAll(SsfEventMappers.getEventMapper(session, mapper).getHandledEventTypes(mapper, registry)));
        return eventTypes;
    }

    /**
     * The SET push delivery endpoint of this receiver, served via the identity provider callback endpoint.
     */
    protected URI getPushEndpointUri() {
        RealmModel realm = session.getContext().getRealm();
        String realmIssuer = Urls.realmIssuer(session.getContext().getUri(UrlType.FRONTEND).getBaseUri(), realm.getName());
        return URI.create(realmIssuer + "/broker/" + receiverProviderConfig.getAlias() + "/endpoint/push");
    }

    protected List<String> urisToStrings(List<URI> uris) {
        if (uris == null || uris.isEmpty()) {
            return List.of();
        }
        return uris.stream().map(URI::toString).toList();
    }

    /**
     * Joins the given event type URIs into a comma-separated list, using the registry alias
     * (e.g. {@code CaepSessionRevoked}) where one is known — mirroring the alias support of the
     * SSF Transmitter configuration. Unknown event types are kept as full URIs.
     */
    protected String joinEventTypesAsAliases(List<String> eventTypes) {
        if (eventTypes == null || eventTypes.isEmpty()) {
            return null;
        }
        SsfEventRegistry registry = SsfEventRegistry.of(session);
        return eventTypes.stream()
                .map(eventType -> {
                    String alias = registry != null ? registry.resolveAliasForEventType(eventType) : null;
                    return alias != null ? alias : eventType;
                })
                .collect(Collectors.joining(","));
    }

    protected String audienceToString(Object audience) {
        if (audience == null) {
            return null;
        }
        if (audience instanceof List<?> list) {
            return list.stream().map(String::valueOf).collect(Collectors.joining(","));
        }
        return String.valueOf(audience);
    }

    protected static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
