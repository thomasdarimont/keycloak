package org.keycloak.ssf.receiver.resources;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resources.KeycloakOpenAPI;
import org.keycloak.services.resources.admin.fgap.AdminPermissionEvaluator;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderFactory;
import org.keycloak.ssf.receiver.transmitter.SsfStreamManagementException;
import org.keycloak.ssf.stream.SsfStreamRepresentation;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.logging.Logger;

/**
 * SsfReceiverAdminResource provides access to SSF Receiver operations.
 */
public class SsfReceiverAdminResource {

    protected static final Logger LOG = Logger.getLogger(SsfReceiverAdminResource.class);

    protected final KeycloakSession session;

    protected final AdminPermissionEvaluator auth;

    public SsfReceiverAdminResource(KeycloakSession session, AdminPermissionEvaluator auth) {
        this.session = session;
        this.auth = auth;
    }

    /**
     * This calls the verification_endpoint provided by the associated SSF Transmitter.
     * <p>
     * Note that the verification_endpoint is called with the current stream_id and the transmitter access token.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/verify}
     *
     * @param alias
     * @return
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Trigger SSF Stream Verification for the given receiver in this realm.")
    @APIResponses(value = {
            @APIResponse(responseCode = "204", description = "No Content"),
            @APIResponse(responseCode = "400", description = "Bad Request"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @POST
    @Path("/{receiverAlias}/verify")
    public Response requestVerification(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireManageIdentityProviders();

        RealmModel realm = session.getContext().getRealm();
        SsfReceiver receiver = SsfReceiverRegistrationProviderFactory.getSsfReceiver(session, realm, receiverAlias);
        if (receiver == null) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        // TODO handle pending verifications

        try {
            receiver.requestVerification();
        } catch (Exception e) {
            LOG.warn("Failed to trigger stream verification for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR, SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream verification failed");
        }

        return Response.noContent().type(MediaType.APPLICATION_JSON).build();
    }

    /**
     * Creates a stream ad-hoc at the remote transmitter via its Stream Management API. The
     * transmitter-assigned stream state is persisted in the receiver configuration and the
     * stream is marked as Keycloak-managed.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Create an SSF stream for the given receiver at the remote transmitter.")
    @APIResponses(value = {
            @APIResponse(responseCode = "201", description = "Created"),
            @APIResponse(responseCode = "400", description = "Bad Request"),
            @APIResponse(responseCode = "404", description = "Not Found"),
            @APIResponse(responseCode = "409", description = "Conflict"),
    })
    @POST
    @Path("/{receiverAlias}/stream")
    @Produces(MediaType.APPLICATION_JSON)
    public Response createStream(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireManageIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        if (receiver.getConfig().getStreamId() != null && !receiver.getConfig().getStreamId().isBlank()) {
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.CONFLICT,
                    SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST,
                    "Receiver already has a stream configured");
        }

        try {
            SsfStreamRepresentation stream = receiver.createStream();
            return Response.status(Response.Status.CREATED).type(MediaType.APPLICATION_JSON).entity(stream).build();
        } catch (SsfStreamManagementException e) {
            LOG.warn("Failed to create stream for receiver: " + receiverAlias, e);
            if (e.getStatusCode() == Response.Status.CONFLICT.getStatusCode()) {
                throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.CONFLICT,
                        SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, e.getMessage());
            }
            if (e.getStatusCode() == Response.Status.BAD_REQUEST.getStatusCode()) {
                throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                        SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, e.getMessage());
            }
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream creation failed");
        } catch (Exception e) {
            LOG.warn("Failed to create stream for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream creation failed");
        }
    }

    /**
     * Reads the current stream configuration from the remote transmitter.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Read the SSF stream of the given receiver from the remote transmitter.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @GET
    @Path("/{receiverAlias}/stream")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getStream(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireViewIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null || receiver.getConfig().getStreamId() == null || receiver.getConfig().getStreamId().isBlank()) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        try {
            SsfStreamRepresentation stream = receiver.fetchStream();
            if (stream == null) {
                return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
            }
            return Response.ok(stream).type(MediaType.APPLICATION_JSON).build();
        } catch (Exception e) {
            LOG.warn("Failed to read stream for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream read failed");
        }
    }

    /**
     * Refreshes the persisted stream state ({@code events_requested}, {@code events_delivered},
     * audience) of the given receiver from the remote transmitter.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream/refresh}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Refresh the persisted SSF stream state of the given receiver from the remote transmitter.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @POST
    @Path("/{receiverAlias}/stream/refresh")
    @Produces(MediaType.APPLICATION_JSON)
    public Response refreshStream(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireManageIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null || receiver.getConfig().getStreamId() == null || receiver.getConfig().getStreamId().isBlank()) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        try {
            SsfStreamRepresentation stream = receiver.refreshStream();
            if (stream == null) {
                return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
            }
            return Response.ok(stream).type(MediaType.APPLICATION_JSON).build();
        } catch (Exception e) {
            LOG.warn("Failed to refresh stream for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream refresh failed");
        }
    }

    /**
     * Describes how the SSF event mappers of the given receiver relate to its stream: which mapper
     * event types the stream does not request yet, which ones the transmitter does not deliver,
     * and the resulting state per mapper. Computed from the persisted stream state, the remote
     * transmitter is not called.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream/sync-status}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Describe how the SSF event mappers of the given receiver relate to its stream.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @GET
    @Path("/{receiverAlias}/stream/sync-status")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getStreamSyncStatus(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireViewIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        return Response.ok(receiver.getStreamSyncStatus()).type(MediaType.APPLICATION_JSON).build();
    }

    /**
     * Updates the events requested by the stream of the given receiver at the remote transmitter
     * to the event types handled by its SSF event mappers, and persists the resulting stream
     * state. Only supported for streams created by Keycloak.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream/sync}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Sync the events requested by the SSF stream of the given receiver with its SSF event mappers.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
            @APIResponse(responseCode = "400", description = "Bad Request"),
            @APIResponse(responseCode = "404", description = "Not Found"),
            @APIResponse(responseCode = "409", description = "Conflict"),
    })
    @POST
    @Path("/{receiverAlias}/stream/sync")
    @Produces(MediaType.APPLICATION_JSON)
    public Response syncStream(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireManageIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null || receiver.getConfig().getStreamId() == null || receiver.getConfig().getStreamId().isBlank()) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        try {
            receiver.syncStream();
            return Response.ok(receiver.getStreamSyncStatus()).type(MediaType.APPLICATION_JSON).build();
        } catch (SsfStreamManagementException e) {
            LOG.warn("Failed to sync stream for receiver: " + receiverAlias, e);
            if (e.getStatusCode() == Response.Status.CONFLICT.getStatusCode()) {
                throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.CONFLICT,
                        SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, e.getMessage());
            }
            if (e.getStatusCode() == Response.Status.BAD_REQUEST.getStatusCode()) {
                throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                        SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, e.getMessage());
            }
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR,
                    "Stream sync failed. The transmitter may not support stream updates, in which case the stream has to be deleted and created again.");
        } catch (Exception e) {
            LOG.warn("Failed to sync stream for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream sync failed");
        }
    }

    /**
     * Deletes the configured stream of the given receiver at the remote transmitter and clears the
     * persisted stream state. Only the locally configured stream id is ever deleted — never other
     * streams the caller may own at the transmitter.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/stream}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "Delete the configured SSF stream of the given receiver at the remote transmitter.")
    @APIResponses(value = {
            @APIResponse(responseCode = "204", description = "No Content"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @DELETE
    @Path("/{receiverAlias}/stream")
    public Response deleteStream(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireManageIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null || receiver.getConfig().getStreamId() == null || receiver.getConfig().getStreamId().isBlank()) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        try {
            receiver.deleteStream();
            return Response.noContent().type(MediaType.APPLICATION_JSON).build();
        } catch (Exception e) {
            LOG.warn("Failed to delete stream for receiver: " + receiverAlias, e);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.INTERNAL_SERVER_ERROR,
                    SsfSetPushDeliveryFailureResponse.ERROR_INTERNAL_ERROR, "Stream deletion failed");
        }
    }

    /**
     * Lists the SSF event types available for the "events requested" configuration of SSF Receivers:
     * all receiver-requestable event types known to the registry, in alias form where available.
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/available-events}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "List the SSF event type aliases available for SSF Receiver configuration.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
    })
    @GET
    @Path("/available-events")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAvailableEvents() {

        auth.realm().requireViewIdentityProviders();

        SsfEventRegistry registry = SsfEventRegistry.of(session);
        if (registry == null) {
            return Response.ok(List.of()).type(MediaType.APPLICATION_JSON).build();
        }

        List<String> eventAliases = registry.getReceiverRequestableEventTypes().stream()
                .map(eventType -> {
                    String alias = registry.resolveAliasForEventType(eventType);
                    return alias != null ? alias : eventType;
                })
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();

        return Response.ok(eventAliases).type(MediaType.APPLICATION_JSON).build();
    }

    /**
     * Lists the SSF event types that can be selected for an SSF event mapper of the given receiver:
     * the event types known to the event registry and, if the receiver has a stream, the event
     * types the transmitter supports for it. Each entry carries the event type URI, its alias if
     * it has one, and whether the transmitter supports it ({@code null} if not known, e.g. without
     * a stream).
     *
     * <p>
     * The endpoint is available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers/{receiverAlias}/event-types}
     */
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "List the SSF event types selectable for the SSF event mappers of the given receiver.")
    @APIResponses(value = {
            @APIResponse(responseCode = "200", description = "OK"),
            @APIResponse(responseCode = "404", description = "Not Found"),
    })
    @GET
    @Path("/{receiverAlias}/event-types")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getEventTypes(@PathParam("receiverAlias") String receiverAlias) {

        auth.realm().requireViewIdentityProviders();

        SsfReceiver receiver = lookupReceiver(receiverAlias);
        if (receiver == null) {
            return Response.status(Response.Status.NOT_FOUND).type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        SsfEventRegistry registry = SsfEventRegistry.of(session);

        // persisted as comma-separated aliases or event type URIs
        Set<String> supportedByTransmitter = new LinkedHashSet<>();
        String storedSupported = receiver.getConfig().getStreamEventsSupported();
        if (storedSupported != null && !storedSupported.isBlank()) {
            for (String aliasOrEventType : storedSupported.split(",")) {
                String trimmed = aliasOrEventType.trim();
                if (!trimmed.isEmpty()) {
                    String eventType = registry != null ? registry.resolveEventTypeForAlias(trimmed) : null;
                    supportedByTransmitter.add(eventType != null ? eventType : trimmed);
                }
            }
        }
        boolean supportKnown = !supportedByTransmitter.isEmpty();

        Set<String> eventTypes = new LinkedHashSet<>();
        if (registry != null) {
            eventTypes.addAll(registry.getReceiverRequestableEventTypes());
        }
        eventTypes.addAll(supportedByTransmitter);

        List<Map<String, Object>> result = eventTypes.stream()
                .map(eventType -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    String alias = registry != null ? registry.resolveAliasForEventType(eventType) : null;
                    if (alias != null) {
                        entry.put("alias", alias);
                    }
                    entry.put("eventType", eventType);
                    if (supportKnown) {
                        entry.put("supportedByTransmitter", supportedByTransmitter.contains(eventType));
                    }
                    return entry;
                })
                .sorted(Comparator.comparing(entry -> String.valueOf(entry.getOrDefault("alias", entry.get("eventType"))),
                        String.CASE_INSENSITIVE_ORDER))
                .toList();

        return Response.ok(result).type(MediaType.APPLICATION_JSON).build();
    }

    protected SsfReceiver lookupReceiver(String receiverAlias) {
        RealmModel realm = session.getContext().getRealm();
        return SsfReceiverRegistrationProviderFactory.getSsfReceiver(session, realm, receiverAlias);
    }
}
