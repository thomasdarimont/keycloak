package org.keycloak.ssf.receiver;

import org.keycloak.provider.Provider;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.stream.SsfStreamRepresentation;

/**
 * Represents a SSF Receiver.
 */
public interface SsfReceiver extends Provider {

    @Override
    default void close() {
    }

    SsfReceiverRegistrationProviderConfig getConfig();

    TransmitterMetadata getTransmitterMetadata();

    TransmitterMetadata refreshTransmitterMetadata();

    void requestVerification();

    String getTransmitterConfigUrl();

    /**
     * Creates a stream ad-hoc at the remote transmitter via its Stream Management API and persists the
     * transmitter-assigned stream state ({@code stream_id}, {@code aud}, {@code events_delivered}) in the
     * receiver configuration. The created stream is marked as Keycloak-managed.
     */
    SsfStreamRepresentation createStream();

    /**
     * Reads the current stream configuration from the remote transmitter, or {@code null} if the
     * transmitter does not know the stream.
     */
    SsfStreamRepresentation fetchStream();

    /**
     * Reads the current stream configuration from the remote transmitter and updates the persisted
     * stream state ({@code events_requested}, {@code events_delivered}, audience) in the receiver
     * configuration. Returns {@code null} if the transmitter does not know the stream.
     */
    SsfStreamRepresentation refreshStream();

    /**
     * Deletes the configured stream at the remote transmitter and clears the persisted stream state
     * from the receiver configuration. Requires a configured stream id.
     */
    void deleteStream();

    /**
     * Updates the {@code events_requested} of the configured stream at the remote transmitter to the
     * event types handled by the SSF event mappers of this receiver, and persists the resulting
     * stream state. Only supported for Keycloak-managed streams.
     */
    SsfStreamRepresentation syncStream();

    /**
     * Describes how the SSF event mappers of this receiver relate to its stream, based on the
     * persisted stream state. Does not call the transmitter.
     */
    SsfReceiverStreamSyncStatus getStreamSyncStatus();
}
