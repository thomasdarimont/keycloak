package org.keycloak.ssf.receiver.transmitter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpRequest;
import org.keycloak.models.KeycloakSession;
import org.keycloak.ssf.SsfException;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.stream.CreateStreamRequest;
import org.keycloak.ssf.stream.SsfStreamRepresentation;
import org.keycloak.ssf.stream.StreamStatus;
import org.keycloak.util.JsonSerialization;

import com.fasterxml.jackson.databind.JsonNode;
import org.jboss.logging.Logger;

/**
 * Default {@link SsfStreamManagementClient} implementation based on {@link SimpleHttp}.
 */
public class DefaultSsfStreamManagementClient implements SsfStreamManagementClient {

    protected static final Logger LOG = Logger.getLogger(DefaultSsfStreamManagementClient.class);

    protected final KeycloakSession session;

    protected final TransmitterClientAuthenticator transmitterClientAuthenticator;

    public DefaultSsfStreamManagementClient(KeycloakSession session) {
        this.session = session;
        this.transmitterClientAuthenticator = new TransmitterClientAuthenticator(session);
    }

    @Override
    public SsfStreamRepresentation createStream(SsfReceiver receiver, CreateStreamRequest createStreamRequest) {

        String configurationEndpoint = getConfigurationEndpoint(receiver);

        LOG.debugf("Sending stream creation request. receiver=%s url=%s", receiver.getConfig().getAlias(), configurationEndpoint);
        SimpleHttpRequest httpRequest = createHttpClient().doPost(configurationEndpoint);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());
        httpRequest.json(createStreamRequest);

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream creation response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status == 409) {
                throw new SsfStreamManagementException(
                        "A stream already exists for this receiver at the transmitter. Delete the existing stream first.", status);
            }
            if (status != 201 && status != 200) {
                throw new SsfStreamManagementException("Stream creation failed. Expected a 201 response but got: " + status, status);
            }
            return response.asJson(SsfStreamRepresentation.class);
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamManagementException("Could not create stream at transmitter", e);
        }
    }

    @Override
    public SsfStreamRepresentation getStream(SsfReceiver receiver, String streamId) {

        String configurationEndpoint = getConfigurationEndpoint(receiver);

        SimpleHttpRequest httpRequest = createHttpClient().doGet(configurationEndpoint)
                .param("stream_id", streamId);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream read response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status == 404) {
                return null;
            }
            if (status != 200) {
                throw new SsfException("Stream read failed. Expected a 200 response but got: " + status);
            }
            return response.asJson(SsfStreamRepresentation.class);
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfException("Could not read stream from transmitter", e);
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * SSF 1.0 §7.1.1.5 requires the {@code stream_id} parameter on deletion — use
     * {@link #listStreams(SsfReceiver)} first to resolve the ids of the caller's streams when the
     * stream id is not known locally. A 404 response is treated as success — the stream is already gone.
     */
    @Override
    public List<SsfStreamRepresentation> listStreams(SsfReceiver receiver) {

        String configurationEndpoint = getConfigurationEndpoint(receiver);

        SimpleHttpRequest httpRequest = createHttpClient().doGet(configurationEndpoint);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream list response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status == 404) {
                return List.of();
            }
            if (status != 200) {
                throw new SsfStreamManagementException("Stream listing failed. Expected a 200 response but got: " + status, status);
            }

            // SSF 1.0 §7.1.1.2 defines an array response for GET without stream_id, but some
            // transmitters return a single stream object — tolerate both shapes.
            JsonNode json = response.asJson();
            List<SsfStreamRepresentation> streams = new ArrayList<>();
            if (json == null) {
                return streams;
            }
            if (json.isArray()) {
                for (JsonNode element : json) {
                    streams.add(JsonSerialization.mapper.treeToValue(element, SsfStreamRepresentation.class));
                }
            } else {
                streams.add(JsonSerialization.mapper.treeToValue(json, SsfStreamRepresentation.class));
            }
            return streams;
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamManagementException("Could not list streams at transmitter", e);
        }
    }

    @Override
    public StreamStatus getStreamStatus(SsfReceiver receiver, String streamId) {

        TransmitterMetadata metadata = receiver.getTransmitterMetadata();
        String statusEndpoint = metadata != null ? metadata.getStatusEndpoint() : null;
        if (statusEndpoint == null) {
            LOG.debugf("Transmitter does not advertise a status_endpoint. receiver=%s", receiver.getConfig().getAlias());
            return null;
        }

        SimpleHttpRequest httpRequest = createHttpClient().doGet(statusEndpoint)
                .param("stream_id", streamId);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream status response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status == 404) {
                return null;
            }
            if (status != 200) {
                throw new SsfStreamManagementException("Stream status read failed. Expected a 200 response but got: " + status, status);
            }
            return response.asJson(StreamStatus.class);
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamManagementException("Could not read stream status from transmitter", e);
        }
    }

    @Override
    public void deleteStream(SsfReceiver receiver, String streamId) {

        if (streamId == null || streamId.isBlank()) {
            throw new SsfException("streamId is required for stream deletion");
        }

        String configurationEndpoint = getConfigurationEndpoint(receiver);

        SimpleHttpRequest httpRequest = createHttpClient().doDelete(configurationEndpoint)
                .param("stream_id", streamId);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream deletion response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status == 404) {
                LOG.debugf("No stream to delete at transmitter. receiver=%s streamId=%s", receiver.getConfig().getAlias(), streamId);
                return;
            }
            if (status != 204 && status != 200 && status != 202) {
                throw new SsfStreamManagementException("Stream deletion failed. Expected a 204 response but got: " + status, status);
            }
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamManagementException("Could not delete stream at transmitter", e);
        }
    }

    @Override
    public SsfStreamRepresentation updateStreamEventsRequested(SsfReceiver receiver, String streamId, Set<String> eventsRequested) {

        if (streamId == null || streamId.isBlank()) {
            throw new SsfException("streamId is required for a stream update");
        }

        String configurationEndpoint = getConfigurationEndpoint(receiver);

        Map<String, Object> update = new LinkedHashMap<>();
        update.put("stream_id", streamId);
        update.put("events_requested", eventsRequested);

        SimpleHttpRequest httpRequest = createHttpClient().doPatch(configurationEndpoint);
        transmitterClientAuthenticator.authenticate(httpRequest, receiver.getConfig());
        httpRequest.json(update);

        try (var response = httpRequest.asResponse()) {
            int status = response.getStatus();
            LOG.debugf("Received stream update response. receiver=%s status=%s", receiver.getConfig().getAlias(), status);
            if (status != 200) {
                throw new SsfStreamManagementException("Stream update failed. Expected a 200 response but got: " + status, status);
            }
            return response.asJson(SsfStreamRepresentation.class);
        } catch (SsfException e) {
            throw e;
        } catch (Exception e) {
            throw new SsfStreamManagementException("Could not update stream at transmitter", e);
        }
    }

    protected String getConfigurationEndpoint(SsfReceiver receiver) {
        TransmitterMetadata metadata = receiver.getTransmitterMetadata();
        if (metadata == null || metadata.getConfigurationEndpoint() == null) {
            throw new SsfException("Transmitter metadata does not advertise a configuration_endpoint");
        }
        return metadata.getConfigurationEndpoint();
    }

    protected SimpleHttp createHttpClient() {
        return SimpleHttp.create(session);
    }
}
