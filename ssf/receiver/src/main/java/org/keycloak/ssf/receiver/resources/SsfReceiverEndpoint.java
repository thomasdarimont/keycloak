package org.keycloak.ssf.receiver.resources;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.keycloak.events.EventBuilder;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resources.KeycloakOpenAPI;
import org.keycloak.ssf.Ssf;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.receiver.SsfReceiver;
import org.keycloak.ssf.receiver.SsfReceiverProvider;
import org.keycloak.ssf.receiver.event.parser.SecurityEventTokenParsingException;
import org.keycloak.ssf.receiver.event.processor.SecurityEventTokenValidationException;
import org.keycloak.ssf.receiver.event.processor.SsfEventContext;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.logging.Logger;

/**
 * Endpoint resource for a single SSF Receiver, exposed via the identity provider
 * callback endpoint at {@code /realms/{realm}/broker/{alias}/endpoint}.
 * <p>
 * SET push delivery (RFC 8935) is served by the dedicated {@code /push} sub-path, leaving
 * room for additional receiver endpoints in future versions.
 * <p>
 * The endpoint is only reachable for existing and enabled {@code ssf-receiver} identity providers,
 * see {@code IdentityBrokerService#getEndpoint(String)}.
 */
public class SsfReceiverEndpoint {

    protected static final Logger LOG = Logger.getLogger(SsfReceiverEndpoint.class);

    protected final KeycloakSession session;

    protected final RealmModel realm;

    protected final EventBuilder event;

    protected final SsfReceiver receiver;

    public SsfReceiverEndpoint(KeycloakSession session, RealmModel realm, EventBuilder event, SsfReceiver receiver) {
        this.session = session;
        this.realm = realm;
        this.event = event;
        this.receiver = receiver;
    }

    /**
     * Handles legacy SSF requests, which don't send `Content-type: application/secevent+jwt` in the request.
     */
    @POST
    @Path("push")
    @Produces(MediaType.APPLICATION_JSON)
    // no @Consumes: catch-all for requests with a wrong or missing content-type
    public Response invalidSecurityEventTokenRequest(@HeaderParam(HttpHeaders.CONTENT_TYPE) String contentType) {
        LOG.debugf("Rejected security event token request with invalid content-type. realm=%s receiverAlias=%s contentType=%s",
                realm.getName(), receiver.getConfig().getAlias(), contentType);
        // see 2.3. Failure Response https://www.rfc-editor.org/rfc/rfc8935.html#section-2.3
        throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, "Invalid content type");
    }

    /**
     * Handles PUSH based SET delivery via HTTP, see RFC 8935.
     */
    @POST
    @Path("push")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(Ssf.APPLICATION_SECEVENT_JWT_TYPE)
    @Tag(name = KeycloakOpenAPI.Ssf.Tags.RECEIVER)
    @Operation(summary = "SSF Push delivery endpoint for this receiver.")
    @APIResponses(value = {
            @APIResponse(responseCode = "202", description = "Accepted"),
            @APIResponse(responseCode = "400", description = "Bad request"),
    })
    public Response ingestSecurityEventToken(String encodedSecurityEventToken,
                                             @HeaderParam(HttpHeaders.AUTHORIZATION) String authToken) {

        String receiverAlias = receiver.getConfig().getAlias();

        checkPushAuthorizationToken(receiver, authToken);

        SsfReceiverProvider receiverProvider = session.getProvider(SsfReceiverProvider.class);

        SsfEventContext eventContext = receiverProvider.createEventContext(null, receiver);

        SsfSecurityEventToken securityEventToken = parseSecurityEventToken(receiverProvider, encodedSecurityEventToken, eventContext);

        if (securityEventToken == null) {
            LOG.debugf("Rejected invalid security event token via push delivery. realm=%s receiverAlias=%s", realm.getName(), receiverAlias);
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                    SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, "Invalid security event token");
        }

        // Security Event Token is parsed and signature validated from here on
        LOG.debugf("Ingesting security event token via push delivery. realm=%s receiverAlias=%s jti=%s", realm.getName(), receiverAlias, securityEventToken.getJti());

        eventContext.setSecurityEventToken(securityEventToken);

        try {
            // Validate SET claims (issuer, audience) against the receiver configuration
            // before any contained event is handled.
            receiverProvider.validateSecurityEventToken(securityEventToken, eventContext);

            handleEvents(receiverProvider, securityEventToken, eventContext);
        } catch (SecurityEventTokenValidationException validationException) {
            LOG.debugf("Rejected security event token via push delivery. realm=%s receiverAlias=%s jti=%s error=%s",
                    realm.getName(), receiverAlias, securityEventToken.getJti(), validationException.getErrorCode());
            // translate the transport-agnostic validation failure into an
            // RFC 8935 §2.3 push delivery failure response
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                    validationException.getErrorCode(), validationException.getMessage());
        }

        if (!eventContext.isProcessedSuccessfully()) {
            // See 2.3. Failure Response https://www.rfc-editor.org/rfc/rfc8935.html#section-2.3
            return Response.serverError().type(MediaType.APPLICATION_JSON).build();
        }

        // See 2.2. Success Response https://www.rfc-editor.org/rfc/rfc8935.html#section-2.2
        return Response.accepted().type(MediaType.APPLICATION_JSON).build();
    }

    protected SsfSecurityEventToken parseSecurityEventToken(SsfReceiverProvider receiverProvider, String encodedSecurityEventToken, SsfEventContext eventContext) {
        try {
            return receiverProvider.parseSecurityEventToken(encodedSecurityEventToken, eventContext);
        } catch (SecurityEventTokenParsingException sepe) {
            // see https://www.rfc-editor.org/rfc/rfc8935.html#section-2.4
            throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                    SsfSetPushDeliveryFailureResponse.ERROR_INVALID_REQUEST, sepe.getMessage());
        }
    }

    protected void handleEvents(SsfReceiverProvider receiverProvider, SsfSecurityEventToken securityEventToken, SsfEventContext eventContext) {
        receiverProvider.processEvents(securityEventToken, eventContext);
    }

    protected void checkPushAuthorizationToken(SsfReceiver receiver, String receivedAuthHeader) {

        String expectedAuthHeader = receiver.getConfig() != null ? receiver.getConfig().getPushAuthorizationHeader() : null;

        if (expectedAuthHeader != null) {
            if (!isValidPushAuthorizationHeader(receiver, receivedAuthHeader, expectedAuthHeader)) {
                throw SsfSetPushDeliveryFailureResponse.newFailureResponse(Response.Status.BAD_REQUEST,
                        SsfSetPushDeliveryFailureResponse.ERROR_AUTHENTICATION_FAILED, "Invalid push authorization header");
            }
        }
    }

    protected boolean isValidPushAuthorizationHeader(SsfReceiver receiver, String authHeader, String expectedAuthHeader) {
        if (authHeader == null) {
            return false;
        }

        if (authHeader.startsWith("Bearer ")) {
            authHeader = authHeader.substring("Bearer ".length());
        }

        // Use constant-time comparison to prevent timing attacks
        return MessageDigest.isEqual(expectedAuthHeader.getBytes(StandardCharsets.UTF_8), authHeader.getBytes(StandardCharsets.UTF_8));
    }
}
