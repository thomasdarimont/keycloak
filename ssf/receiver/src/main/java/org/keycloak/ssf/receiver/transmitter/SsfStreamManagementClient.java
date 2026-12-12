package org.keycloak.ssf.receiver.transmitter;

import java.util.List;
import java.util.Set;

import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.stream.CreateStreamRequest;
import org.keycloak.ssf.stream.SsfStreamRepresentation;
import org.keycloak.ssf.stream.StreamStatus;

/**
 * Client for the Stream Management API of a remote SSF Transmitter, see SSF 1.0 §7.1.1.
 * <p>
 * Operations target the {@code configuration_endpoint} advertised in the transmitter metadata.
 */
public interface SsfStreamManagementClient {

    /**
     * Creates a new stream at the remote transmitter, see SSF 1.0 §7.1.1.1.
     */
    SsfStreamRepresentation createStream(SsfReceiver receiver, CreateStreamRequest createStreamRequest);

    /**
     * Reads the stream configuration from the remote transmitter, see SSF 1.0 §7.1.1.2.
     */
    SsfStreamRepresentation getStream(SsfReceiver receiver, String streamId);

    /**
     * Lists all streams associated with the authenticated caller at the remote transmitter,
     * i.e. a GET on the configuration endpoint without a {@code stream_id}, see SSF 1.0 §7.1.1.2.
     */
    List<SsfStreamRepresentation> listStreams(SsfReceiver receiver);

    /**
     * Reads the current stream status from the transmitter's status endpoint, see SSF 1.0 §8.1.1.
     * Returns {@code null} when the transmitter does not advertise a status endpoint or does not
     * know the stream.
     */
    StreamStatus getStreamStatus(SsfReceiver receiver, String streamId);

    /**
     * Deletes the stream at the remote transmitter, see SSF 1.0 §7.1.1.5.
     */
    void deleteStream(SsfReceiver receiver, String streamId);

    /**
     * Updates the {@code events_requested} of the given stream at the transmitter, see SSF 1.0 §7.1.1.3.
     *
     * @return the updated stream configuration as returned by the transmitter
     */
    SsfStreamRepresentation updateStreamEventsRequested(SsfReceiver receiver, String streamId, Set<String> eventsRequested);
}
