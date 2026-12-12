package org.keycloak.tests.ssf.receiver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.ws.rs.core.HttpHeaders;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.common.Profile;
import org.keycloak.common.util.Time;
import org.keycloak.crypto.ECDSASignatureSignerContext;
import org.keycloak.crypto.KeyUse;
import org.keycloak.crypto.KeyWrapper;
import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpResponse;
import org.keycloak.jose.jwk.JWK;
import org.keycloak.jose.jwk.JWKBuilder;
import org.keycloak.jose.jws.JWSBuilder;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.ssf.Ssf;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.caep.CaepSessionRevoked;
import org.keycloak.ssf.event.token.SsfSecurityEventToken;
import org.keycloak.ssf.metadata.TransmitterMetadata;
import org.keycloak.ssf.subject.EmailSubjectId;
import org.keycloak.ssf.subject.SubjectId;
import org.keycloak.testframework.annotations.InjectAdminClient;
import org.keycloak.testframework.annotations.InjectHttpServer;
import org.keycloak.testframework.annotations.InjectKeycloakUrls;
import org.keycloak.testframework.annotations.InjectRealm;
import org.keycloak.testframework.annotations.InjectSimpleHttp;
import org.keycloak.testframework.annotations.KeycloakIntegrationTest;
import org.keycloak.testframework.oauth.OAuthClient;
import org.keycloak.testframework.oauth.annotations.InjectOAuthClient;
import org.keycloak.testframework.realm.ManagedRealm;
import org.keycloak.testframework.realm.RealmBuilder;
import org.keycloak.testframework.realm.RealmConfig;
import org.keycloak.testframework.realm.UserBuilder;
import org.keycloak.testframework.server.DefaultKeycloakServerConfig;
import org.keycloak.testframework.server.KeycloakServerConfigBuilder;
import org.keycloak.testframework.server.KeycloakUrls;
import org.keycloak.testframework.util.HttpServerUtil;
import org.keycloak.tests.utils.KeyUtils;
import org.keycloak.testsuite.util.oauth.AccessTokenResponse;
import org.keycloak.util.JsonSerialization;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.apache.http.entity.StringEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@KeycloakIntegrationTest(config = SsfReceiverTests.SsfKeycloakServerConfig.class)
public class SsfReceiverTests {

    @InjectRealm(config = SsfReceiverRealm.class)
    ManagedRealm realm;

    @InjectSimpleHttp
    SimpleHttp http;

    @InjectHttpServer
    HttpServer mockTransmitterServer;

    @InjectOAuthClient
    OAuthClient oauthClient;

    @InjectAdminClient
    Keycloak adminClient;

    @InjectKeycloakUrls
    KeycloakUrls keycloakUrls;

    KeyWrapper keyWrapper;

    IdentityProviderRepresentation ssfReceiverProviderRegistration;

    @BeforeEach
    public void setup() throws IOException {

        // create keypair
        KeyPair es256KeyPair = KeyUtils.generateECKey("ES256");

        keyWrapper = new KeyWrapper();
        keyWrapper.setAlgorithm("ES256");
        keyWrapper.setKid("ssf-transmitter-key-1");
        keyWrapper.setPrivateKey(es256KeyPair.getPrivate());

        ssfReceiverProviderRegistration = createSsfReceiverRegistration();

        realm.admin().identityProviders().create(ssfReceiverProviderRegistration);

        // create public key JWKS
        JWK ecPubKey = JWKBuilder.create().ec(es256KeyPair.getPublic(), KeyUse.SIG);
        ecPubKey.setKeyId(keyWrapper.getKid());
        Map<String, Object> jwks = new HashMap<>(Map.of("keys", List.of(ecPubKey)));

        mockTransmitterServer.createContext("/jwks.json", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {

                String jwksString = JsonSerialization.writeValueAsString(jwks);

                HttpServerUtil.sendResponse(exchange, 200,
                        Map.of("Content-Type", List.of("application/json")),
                        jwksString
                );
            }
        });

        mockTransmitterServer.createContext("/.well-known/ssf-configuration", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {

                // create minimal mock ssf-configuration
                TransmitterMetadata transmitterMetadata = new TransmitterMetadata();
                transmitterMetadata.setIssuer("http://127.0.0.1:8500");
                transmitterMetadata.setSpecVersion("1_0");
                transmitterMetadata.setJwksUri("http://127.0.0.1:8500/jwks.json");
                transmitterMetadata.setVerificationEndpoint("http://127.0.0.1:8500/verify");
                transmitterMetadata.setConfigurationEndpoint("http://127.0.0.1:8500/stream-config");
                transmitterMetadata.setStatusEndpoint("http://127.0.0.1:8500/stream-status");
                transmitterMetadata.setDeliveryMethodSupported(
                        Set.of("urn:ietf:rfc:8935") // PUSH Delivery
                );
                transmitterMetadata.setDefaultSubjects("NONE");
                String transmitterMetadataJson = JsonSerialization.writeValueAsString(transmitterMetadata);

                HttpServerUtil.sendResponse(exchange, 200,
                        Map.of("Content-Type", List.of("application/json")),
                        transmitterMetadataJson
                );
            }
        });

    }

    @AfterEach
    public void cleanup() {
        // Remove IdP created in setup to avoid conflicts on next test run
        try {
            realm.admin().identityProviders().get("dummy-transmitter").remove();
        } catch (Exception ignored) {
        }

        // Remove mock server contexts to allow re-creation in next setup
        try {
            mockTransmitterServer.removeContext("/jwks.json");
        } catch (Exception ignored) {
        }
        try {
            mockTransmitterServer.removeContext("/.well-known/ssf-configuration");
        } catch (Exception ignored) {
        }
    }

    public IdentityProviderRepresentation createSsfReceiverRegistration() {
        var ssfReceiverRegistration = new IdentityProviderRepresentation();
        ssfReceiverRegistration.setAlias("dummy-transmitter");
        ssfReceiverRegistration.setProviderId("ssf-receiver");
        ssfReceiverRegistration.setDisplayName("Dummy SSF Receiver");
        ssfReceiverRegistration.setEnabled(true);
        Map<String, String> config = new HashMap<>();
        config.put("clientId", "dummy-transmitter-client");
        config.put("streamId", "dummy-stream-id");
        config.put("description", "Description SSF Receiver");
        config.put("streamAudience", "https://keycloak-stream-audience");
        config.put("issuer", "http://127.0.0.1:8500");
        config.put("transmitterToken", "dummy-transmitter-token");
        config.put("transmitterTokenType", "ACCESS_TOKEN");
        config.put("pushAuthorizationHeader", "expected-push-auth-header");
        // creates the SSF event mapper that ends the sessions of a user on session-revoked
        config.put("initialEventTypes", "CaepSessionRevoked");
        // The mock transmitter in this test signs SETs with an ES256 key
        // (see keyWrapper setup in @BeforeEach). The receiver's JWS alg
        // allow-list defaults to {RS256} per CAEP interop profile §2.6, so
        // we widen it here to accept the ES256 signatures produced by the
        // mock.
        config.put("expectedSignatureAlgorithms", "ES256");
        ssfReceiverRegistration.setConfig(config);
        return ssfReceiverRegistration;
    }

    public SsfSecurityEventToken generateSecurityEventToken(SubjectId subjectId, SsfEvent event) {

        var securityEventToken = new SsfSecurityEventToken();
        securityEventToken.setJti(UUID.randomUUID().toString());
        securityEventToken.setIss("http://127.0.0.1:8500");
        securityEventToken.setTxn(UUID.randomUUID().toString());
        securityEventToken.setAud(new String[]{"https://keycloak-stream-audience"});
        securityEventToken.setIat(Time.currentTime());
        securityEventToken.setSubjectId(subjectId);
        securityEventToken.setEvents(Map.of(event.getEventType(), event));

        return securityEventToken;
    }

    @Test
    public void testSetPushDelivery() throws InterruptedException {

        // generate a SSF SET for session revoked
        var testerSubject = new EmailSubjectId();
        testerSubject.setEmail("tester@local.test");

        var sessionRevoked = new CaepSessionRevoked();
        sessionRevoked.setEventTimestamp(System.currentTimeMillis());

        var securityEventToken = generateSecurityEventToken(testerSubject, sessionRevoked);

        String encodedSetToken = encodeSecurityEventToken(securityEventToken, keyWrapper);

        // password grant implicitly creates an active user session
        AccessTokenResponse accessTokenResponse = oauthClient
                .passwordGrantRequest("tester", "test")
                .send();

        String userAccessToken = accessTokenResponse.getAccessToken();

        // check if access token is associated with active user session
        var introspectionResponse = oauthClient.doIntrospectionAccessTokenRequest(userAccessToken);
        try {
            Assertions.assertTrue(introspectionResponse.asJsonNode().get("active").asBoolean());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        TimeUnit.SECONDS.sleep(1);

        // PUSH session revoked CAEP event via SSF
        sendSsfSetViaPushDelivery(encodedSetToken);

        TimeUnit.SECONDS.sleep(1);

        // access token should no longer be associated with active user session
        introspectionResponse = oauthClient.doIntrospectionAccessTokenRequest(userAccessToken);
        try {
            Assertions.assertFalse(introspectionResponse.asJsonNode().get("active").asBoolean());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testSetPushDeliveryRejectsWrongIssuer() throws IOException {

        var testerSubject = new EmailSubjectId();
        testerSubject.setEmail("tester@local.test");

        var sessionRevoked = new CaepSessionRevoked();
        sessionRevoked.setEventTimestamp(System.currentTimeMillis());

        var securityEventToken = generateSecurityEventToken(testerSubject, sessionRevoked);
        // a properly signed SET whose iss does not match the receiver's configured issuer
        securityEventToken.setIss("https://evil.example.com");

        String encodedSetToken = encodeSecurityEventToken(securityEventToken, keyWrapper);

        String pushAuthorizationHeader = "Bearer " + ssfReceiverProviderRegistration.getConfig().get("pushAuthorizationHeader");
        String ssfPushEndpoint = realm.getBaseUrl() + "/broker/" + ssfReceiverProviderRegistration.getAlias() + "/endpoint/push";

        try (SimpleHttpResponse response = http.doPost(ssfPushEndpoint)
                .header(HttpHeaders.CONTENT_TYPE, Ssf.APPLICATION_SECEVENT_JWT_TYPE)
                .header(HttpHeaders.AUTHORIZATION, pushAuthorizationHeader)
                .entity(new StringEntity(encodedSetToken))
                .asResponse()) {
            Assertions.assertEquals(400, response.getStatus(),
                    "SET with mismatching issuer should be rejected with 400");
            Map<?, ?> body = response.asJson(Map.class);
            Assertions.assertEquals("invalid_issuer", body.get("err"),
                    "Failure response should carry the invalid_issuer error code: " + body);
        }
    }

    @Test
    public void testVerificationWithClientCredentials() throws IOException {

        String ccReceiverAlias = "cc-transmitter";

        // Track what the mock verify endpoint receives
        AtomicReference<String> receivedVerifyAuthHeader = new AtomicReference<>();
        AtomicReference<String> receivedTokenRequestBody = new AtomicReference<>();

        // Mock /token endpoint that validates client credentials and returns an access token
        mockTransmitterServer.createContext("/token", exchange -> {
            try {
                InputStream is = exchange.getRequestBody();
                String body = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                receivedTokenRequestBody.set(body);

                // Return a mock access token response
                String tokenResponse = "{\"access_token\":\"mock-cc-token\",\"token_type\":\"bearer\",\"expires_in\":300}";
                HttpServerUtil.sendResponse(exchange, 200,
                        Map.of("Content-Type", List.of("application/json")),
                        tokenResponse
                );
            } catch (Exception e) {
                HttpServerUtil.sendResponse(exchange, 500, Map.of(), "Internal Error");
            }
        });

        // Mock /verify endpoint that records the Authorization header and returns 204
        mockTransmitterServer.createContext("/verify", exchange -> {
            receivedVerifyAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            HttpServerUtil.sendResponse(exchange, 204, Map.of());
        });

        // Create an SSF receiver with CLIENT_CREDENTIALS auth method
        var ccReceiverRegistration = new IdentityProviderRepresentation();
        ccReceiverRegistration.setAlias(ccReceiverAlias);
        ccReceiverRegistration.setProviderId("ssf-receiver");
        ccReceiverRegistration.setDisplayName("CC SSF Receiver");
        ccReceiverRegistration.setEnabled(true);
        Map<String, String> ccConfig = new HashMap<>();
        ccConfig.put("streamId", "cc-stream-id");
        ccConfig.put("description", "Client Credentials SSF Receiver");
        ccConfig.put("streamAudience", "https://keycloak-stream-audience");
        ccConfig.put("issuer", "http://127.0.0.1:8500");
        ccConfig.put("transmitterAuthMethod", "CLIENT_CREDENTIALS");
        ccConfig.put("tokenUrl", "http://127.0.0.1:8500/token");
        ccConfig.put("clientId", "test-cc-client");
        ccConfig.put("clientSecret", "test-cc-secret");
        ccConfig.put("clientAuthMethod", "client_secret_post");
        ccConfig.put("pushAuthorizationHeader", "expected-push-auth-header");
        ccReceiverRegistration.setConfig(ccConfig);

        realm.admin().identityProviders().create(ccReceiverRegistration);

        try {
            // Trigger verification via admin API
            String verifyUrl = keycloakUrls.getAdmin() + "/realms/" + realm.getName() + "/ssf/receivers/" + ccReceiverAlias + "/verify";
            try (SimpleHttpResponse response = http.doPost(verifyUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .entity(new StringEntity(""))
                    .asResponse()) {
                Assertions.assertEquals(204, response.getStatus(),
                        "Verification should succeed with 204");
            }

            // Assert the mock token endpoint was called with client credentials
            String tokenBody = receivedTokenRequestBody.get();
            Assertions.assertNotNull(tokenBody, "Token endpoint should have been called");
            Assertions.assertTrue(tokenBody.contains("grant_type=client_credentials"),
                    "Token request should contain grant_type=client_credentials");
            Assertions.assertTrue(tokenBody.contains("client_id=test-cc-client"),
                    "Token request should contain client_id");
            Assertions.assertTrue(tokenBody.contains("client_secret=test-cc-secret"),
                    "Token request should contain client_secret");

            // Assert the verification endpoint received the dynamically obtained token
            Assertions.assertEquals("Bearer mock-cc-token", receivedVerifyAuthHeader.get(),
                    "Verification endpoint should receive the dynamically obtained token");
        } finally {
            // Cleanup: remove the receiver
            realm.admin().identityProviders().get(ccReceiverAlias).remove();
            mockTransmitterServer.removeContext("/token");
            mockTransmitterServer.removeContext("/verify");
        }
    }

    @Test
    public void testAdHocStreamCreationRequiresEventMappers() throws IOException {

        String receiverAlias = "no-mappers-transmitter";

        // no event types selected: the receiver is created without SSF event mappers
        var receiverRegistration = new IdentityProviderRepresentation();
        receiverRegistration.setAlias(receiverAlias);
        receiverRegistration.setProviderId("ssf-receiver");
        receiverRegistration.setEnabled(true);
        Map<String, String> config = new HashMap<>();
        config.put("issuer", "http://127.0.0.1:8500");
        config.put("transmitterToken", "dummy-transmitter-token");
        // linked to an identity provider that does not exist
        config.put("linkedIdentityProviderAlias", "does-not-exist");
        receiverRegistration.setConfig(config);

        realm.admin().identityProviders().create(receiverRegistration);

        try {
            Assertions.assertTrue(realm.admin().identityProviders().get(receiverAlias).getMappers().isEmpty(),
                    "a receiver created without selected event types should have no mappers");

            // the dangling link is reported, subjects cannot be resolved to users in that state
            String syncStatusUrl = keycloakUrls.getAdmin() + "/realms/" + realm.getName() + "/ssf/receivers/" + receiverAlias + "/stream/sync-status";
            try (SimpleHttpResponse response = http.doGet(syncStatusUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .asResponse()) {
                Assertions.assertEquals(200, response.getStatus());
                Map<?, ?> status = response.asJson(Map.class);
                Assertions.assertEquals("does-not-exist", status.get("linkedIdentityProviderAlias"));
                Assertions.assertEquals(Boolean.TRUE, status.get("linkedIdentityProviderMissing"));
            }

            // a stream that requests no events would silently do nothing, so it is rejected
            String streamUrl = keycloakUrls.getAdmin() + "/realms/" + realm.getName() + "/ssf/receivers/" + receiverAlias + "/stream";
            try (SimpleHttpResponse response = http.doPost(streamUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .entity(new StringEntity(""))
                    .asResponse()) {
                Assertions.assertEquals(400, response.getStatus(), "Stream creation without event mappers should be rejected");
                Map<?, ?> body = response.asJson(Map.class);
                Assertions.assertTrue(String.valueOf(body.get("description")).contains("mapper"),
                        "The failure should point to the missing event mappers: " + body);
            }

            Assertions.assertNull(realm.admin().identityProviders().get(receiverAlias).toRepresentation().getConfig().get("streamId"));
        } finally {
            realm.admin().identityProviders().get(receiverAlias).remove();
        }
    }

    @Test
    public void testAdHocStreamCreationAndDeletion() throws IOException {

        String adhocReceiverAlias = "adhoc-transmitter";

        // Track what the mock stream configuration endpoint receives
        AtomicReference<String> receivedCreateAuthHeader = new AtomicReference<>();
        AtomicReference<String> receivedCreateBody = new AtomicReference<>();
        AtomicReference<String> receivedDeleteQuery = new AtomicReference<>();

        String streamResponse = """
                {
                  "stream_id": "adhoc-stream-1",
                  "iss": "http://127.0.0.1:8500",
                  "aud": "https://adhoc-stream-audience",
                  "events_supported": ["https://schemas.openid.net/secevent/caep/event-type/session-revoked",
                                       "https://schemas.openid.net/secevent/caep/event-type/credential-change",
                                       "https://example.com/custom-event"],
                  "events_requested": ["https://schemas.openid.net/secevent/caep/event-type/session-revoked",
                                       "https://schemas.openid.net/secevent/caep/event-type/credential-change"],
                  "events_delivered": ["https://schemas.openid.net/secevent/caep/event-type/session-revoked"]
                }
                """;

        mockTransmitterServer.createContext("/stream-status", exchange -> {
            String statusResponse = "{\"stream_id\":\"adhoc-stream-1\",\"status\":\"enabled\"}";
            HttpServerUtil.sendResponse(exchange, 200,
                    Map.of("Content-Type", List.of("application/json")),
                    statusResponse);
        });

        mockTransmitterServer.createContext("/stream-config", exchange -> {
            try {
                if ("POST".equals(exchange.getRequestMethod())) {
                    receivedCreateAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    receivedCreateBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    HttpServerUtil.sendResponse(exchange, 201,
                            Map.of("Content-Type", List.of("application/json")),
                            streamResponse);
                } else if ("GET".equals(exchange.getRequestMethod())) {
                    // SSF 1.0 §7.1.1.2: GET with stream_id returns the stream, without it all
                    // streams of the caller
                    boolean byId = exchange.getRequestURI().getQuery() != null;
                    HttpServerUtil.sendResponse(exchange, 200,
                            Map.of("Content-Type", List.of("application/json")),
                            byId ? streamResponse : "[" + streamResponse + "]");
                } else if ("DELETE".equals(exchange.getRequestMethod())) {
                    receivedDeleteQuery.set(exchange.getRequestURI().getQuery());
                    HttpServerUtil.sendResponse(exchange, 204, Map.of());
                } else {
                    HttpServerUtil.sendResponse(exchange, 405, Map.of());
                }
            } catch (Exception e) {
                HttpServerUtil.sendResponse(exchange, 500, Map.of(), "Internal Error");
            }
        });

        // Create an SSF receiver WITHOUT a streamId and WITHOUT a push authorization header
        var adhocReceiverRegistration = new IdentityProviderRepresentation();
        adhocReceiverRegistration.setAlias(adhocReceiverAlias);
        adhocReceiverRegistration.setProviderId("ssf-receiver");
        adhocReceiverRegistration.setDisplayName("Ad-hoc SSF Receiver");
        adhocReceiverRegistration.setEnabled(true);
        Map<String, String> adhocConfig = new HashMap<>();
        adhocConfig.put("description", "Ad-hoc stream SSF Receiver");
        adhocConfig.put("issuer", "http://127.0.0.1:8500");
        adhocConfig.put("transmitterToken", "dummy-transmitter-token");
        // the selected event types become SSF event mappers, which define events_requested
        adhocConfig.put("initialEventTypes", "CaepSessionRevoked");
        adhocReceiverRegistration.setConfig(adhocConfig);

        realm.admin().identityProviders().create(adhocReceiverRegistration);

        try {
            // The available event aliases for the receiver configuration come from the event registry
            String availableEventsUrl = keycloakUrls.getAdmin() + "/realms/" + realm.getName() + "/ssf/receivers/available-events";
            try (SimpleHttpResponse response = http.doGet(availableEventsUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .asResponse()) {
                Assertions.assertEquals(200, response.getStatus(), "Available events listing should succeed");
                List<?> availableEvents = response.asJson(List.class);
                Assertions.assertTrue(availableEvents.contains("CaepSessionRevoked"),
                        "Available events should contain the CaepSessionRevoked alias: " + availableEvents);
            }

            // Create the stream ad-hoc via the admin API
            String streamUrl = keycloakUrls.getAdmin() + "/realms/" + realm.getName() + "/ssf/receivers/" + adhocReceiverAlias + "/stream";
            try (SimpleHttpResponse response = http.doPost(streamUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .entity(new StringEntity(""))
                    .asResponse()) {
                Assertions.assertEquals(201, response.getStatus(), "Stream creation should succeed with 201");
                Map<?, ?> stream = response.asJson(Map.class);
                Assertions.assertEquals("adhoc-stream-1", stream.get("stream_id"));
            }

            // The transmitter was called with the static token
            Assertions.assertEquals("Bearer dummy-transmitter-token", receivedCreateAuthHeader.get(),
                    "Stream creation should authenticate with the configured static token");

            // The create request registers this receiver's push endpoint and a generated push authorization header
            String createBody = receivedCreateBody.get();
            Assertions.assertNotNull(createBody, "Stream configuration endpoint should have been called");
            Assertions.assertTrue(createBody.contains("/broker/" + adhocReceiverAlias + "/endpoint/push"),
                    "delivery endpoint_url should point to the receiver's push endpoint: " + createBody);
            Assertions.assertTrue(createBody.contains("\"authorization_header\":\"Bearer "),
                    "delivery should carry a generated push authorization header: " + createBody);
            Assertions.assertTrue(createBody.contains("\"events_requested\""),
                    "stream creation should request event types: " + createBody);
            // The selected event alias is resolved to its full event type URI...
            Assertions.assertTrue(createBody.contains("https://schemas.openid.net/secevent/caep/event-type/session-revoked"),
                    "events_requested should contain the resolved selected event type: " + createBody);
            // ...and unlisted event types are not requested
            Assertions.assertFalse(createBody.contains("credential-change"),
                    "events_requested should only contain the selected event types: " + createBody);

            // The transmitter-assigned stream state is persisted in the receiver config
            Map<String, String> persistedConfig = realm.admin().identityProviders().get(adhocReceiverAlias)
                    .toRepresentation().getConfig();
            Assertions.assertEquals("adhoc-stream-1", persistedConfig.get("streamId"));
            Assertions.assertEquals("KEYCLOAK", persistedConfig.get("ssf.stream.managedBy"));
            Assertions.assertEquals("https://adhoc-stream-audience", persistedConfig.get("streamAudience"));
            String generatedPushAuthHeader = persistedConfig.get("pushAuthorizationHeader");
            Assertions.assertNotNull(generatedPushAuthHeader, "pushAuthorizationHeader should have been generated");
            Assertions.assertFalse(generatedPushAuthHeader.isBlank());
            Assertions.assertNotNull(persistedConfig.get("ssf.stream.eventsDelivered"));
            Assertions.assertNotNull(persistedConfig.get("ssf.stream.eventsRequested"));

            // Delete the Keycloak-managed stream again
            try (SimpleHttpResponse response = http.doDelete(streamUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .asResponse()) {
                Assertions.assertEquals(204, response.getStatus(), "Stream deletion should succeed with 204");
            }

            Assertions.assertEquals("stream_id=adhoc-stream-1", receivedDeleteQuery.get(),
                    "Stream deletion should target the created stream");

            persistedConfig = realm.admin().identityProviders().get(adhocReceiverAlias)
                    .toRepresentation().getConfig();
            Assertions.assertNull(persistedConfig.get("streamId"), "streamId should be cleared after stream deletion");
            Assertions.assertNull(persistedConfig.get("ssf.stream.managedBy"), "managedBy marker should be cleared");
            Assertions.assertNull(persistedConfig.get("ssf.stream.eventsDelivered"), "eventsDelivered should be cleared");
            Assertions.assertNull(persistedConfig.get("ssf.stream.eventsRequested"), "eventsRequested should be cleared");

            // Simulate an externally created stream: the operator configures the streamId manually
            var idpResource = realm.admin().identityProviders().get(adhocReceiverAlias);
            var idpRepresentation = idpResource.toRepresentation();
            idpRepresentation.getConfig().put("streamId", "adhoc-stream-1");
            idpResource.update(idpRepresentation);

            // Refreshing pulls the stream state from the transmitter and persists it
            try (SimpleHttpResponse response = http.doPost(streamUrl + "/refresh")
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .entity(new StringEntity(""))
                    .asResponse()) {
                Assertions.assertEquals(200, response.getStatus(), "Stream refresh should succeed with 200");
            }

            persistedConfig = realm.admin().identityProviders().get(adhocReceiverAlias)
                    .toRepresentation().getConfig();
            // Persisted snapshots use the registry event aliases, mirroring the transmitter config
            Assertions.assertEquals("CaepSessionRevoked,CaepCredentialChange",
                    persistedConfig.get("ssf.stream.eventsRequested"),
                    "eventsRequested should be persisted as event aliases on refresh");
            Assertions.assertEquals("CaepSessionRevoked",
                    persistedConfig.get("ssf.stream.eventsDelivered"),
                    "eventsDelivered should be persisted as event aliases on refresh");
            // Unknown event types are kept as full URIs
            Assertions.assertEquals("CaepSessionRevoked,CaepCredentialChange,https://example.com/custom-event",
                    persistedConfig.get("ssf.stream.eventsSupported"),
                    "eventsSupported should be persisted as event aliases with URI fallback on refresh");
            Assertions.assertEquals("enabled", persistedConfig.get("ssf.stream.status"),
                    "stream status should be computed from the transmitter's status endpoint on refresh");

            // Deleting works for externally managed streams too — only the configured stream is deleted
            receivedDeleteQuery.set("unset");
            try (SimpleHttpResponse response = http.doDelete(streamUrl)
                    .auth(adminClient.tokenManager().getAccessTokenString())
                    .asResponse()) {
                Assertions.assertEquals(204, response.getStatus(),
                        "Stream deletion of an externally managed stream should succeed with 204");
            }
            Assertions.assertEquals("stream_id=adhoc-stream-1", receivedDeleteQuery.get(),
                    "Stream deletion should target exactly the configured stream");

            persistedConfig = realm.admin().identityProviders().get(adhocReceiverAlias)
                    .toRepresentation().getConfig();
            Assertions.assertNull(persistedConfig.get("streamId"), "streamId should be cleared after stream deletion");
            Assertions.assertNull(persistedConfig.get("ssf.stream.status"), "stream status should be cleared after stream deletion");
            Assertions.assertNull(persistedConfig.get("ssf.stream.eventsSupported"), "eventsSupported should be cleared after stream deletion");
        } finally {
            realm.admin().identityProviders().get(adhocReceiverAlias).remove();
            mockTransmitterServer.removeContext("/stream-config");
            mockTransmitterServer.removeContext("/stream-status");
        }
    }

    protected void sendSsfSetViaPushDelivery(String encodedSetToken) {

        String ssfReceiverAlias = ssfReceiverProviderRegistration.getAlias();
        String pushAuthorizationHeader = "Bearer " + ssfReceiverProviderRegistration.getConfig().get("pushAuthorizationHeader");
        String ssfPushEndpoint = realm.getBaseUrl() + "/broker/" + ssfReceiverAlias + "/endpoint/push";

        try (SimpleHttpResponse response = http.doPost(ssfPushEndpoint)
                .header(HttpHeaders.CONTENT_TYPE, Ssf.APPLICATION_SECEVENT_JWT_TYPE)
                .header(HttpHeaders.AUTHORIZATION, pushAuthorizationHeader)
                .entity(new StringEntity(encodedSetToken))
                .asResponse()) {
            if (response.getStatus() != 202) {
                Map reponsePayload = response.asJson(Map.class);
                System.out.println(reponsePayload);
                throw new RuntimeException("Unexpected response status: " + response.getStatus() + " " + reponsePayload + "");
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static String encodeSecurityEventToken(Object tokenPayload, KeyWrapper key) {
        return new JWSBuilder()
                .type(Ssf.SECEVENT_JWT_TYPE)
                .jsonContent(tokenPayload)
                .sign(new ECDSASignatureSignerContext(key));
    }

    public static class SsfKeycloakServerConfig extends DefaultKeycloakServerConfig {
        @Override
        public KeycloakServerConfigBuilder configure(KeycloakServerConfigBuilder config) {
            var configure = super.configure(config);
            config.features(Profile.Feature.SSF);
            config.log().categoryLevel("org.keycloak.protocol.ssf", "DEBUG");

            return configure;
        }
    }

    public static class SsfReceiverRealm implements RealmConfig {

        @Override
        public RealmBuilder configure(RealmBuilder realm) {

            realm.name("ssf-receiver-test");

            realm.users(
                    UserBuilder.create("tester")
                            .email("tester@local.test")
                            .firstName("Theo")
                            .lastName("Tester")
                            .enabled(true)
                            .password("test")
            );

            return realm;
        }
    }
}
