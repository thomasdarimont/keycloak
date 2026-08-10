package org.keycloak.ssf.receiver.transmitter;

import java.io.IOException;

import jakarta.ws.rs.core.HttpHeaders;

import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpRequest;
import org.keycloak.models.KeycloakSession;
import org.keycloak.ssf.SsfException;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig.TransmitterAuthMethod;
import org.keycloak.util.BasicAuthHelper;
import org.keycloak.vault.VaultStringSecret;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Authenticates outbound HTTP requests to a remote SSF Transmitter based on the
 * {@link SsfReceiverRegistrationProviderConfig#getTransmitterAuthMethod() configured auth method}
 * of an SSF Receiver. Shared by the verification and stream management clients.
 */
public class TransmitterClientAuthenticator {

    protected final KeycloakSession session;

    public TransmitterClientAuthenticator(KeycloakSession session) {
        this.session = session;
    }

    public void authenticate(SimpleHttpRequest httpRequest, SsfReceiverRegistrationProviderConfig config) {
        TransmitterAuthMethod authMethod = config.getTransmitterAuthMethod();
        switch (authMethod) {
            case STATIC_TOKEN -> authenticateWithStaticToken(httpRequest, config);
            case CLIENT_CREDENTIALS -> authenticateWithClientCredentials(httpRequest, config);
            default -> throw new SsfException("Unsupported transmitter auth method: " + authMethod);
        }
    }

    protected void authenticateWithStaticToken(SimpleHttpRequest httpRequest, SsfReceiverRegistrationProviderConfig config) {
        String token = config.getTransmitterToken();
        switch (config.getTransmitterTokenType()) {
            case ACCESS_TOKEN -> httpRequest.auth(token);
            default -> throw new SsfException("Unsupported transmitter token type: " + config.getTransmitterTokenType());
        }
    }

    protected void authenticateWithClientCredentials(SimpleHttpRequest httpRequest, SsfReceiverRegistrationProviderConfig config) {
        String tokenUrl = config.getTokenUrl();
        String clientId = config.getClientId();
        String clientAuthMethod = config.getClientAuthMethod();

        try (VaultStringSecret vaultStringSecret = session.vault().getStringSecret(config.getClientSecret())) {
            String clientSecret = vaultStringSecret.get().orElse(config.getClientSecret());

            SimpleHttpRequest tokenRequest = createHttpClient().doPost(tokenUrl)
                    .param("grant_type", "client_credentials");

            String scope = config.getScope();
            if (scope != null && !scope.isBlank()) {
                tokenRequest.param("scope", scope);
            }

            if ("client_secret_basic".equals(clientAuthMethod)) {
                String header = BasicAuthHelper.RFC6749.createHeader(clientId, clientSecret);
                tokenRequest.header(HttpHeaders.AUTHORIZATION, header);
            } else {
                // client_secret_post (default)
                tokenRequest.param("client_id", clientId);
                tokenRequest.param("client_secret", clientSecret);
            }

            try (var tokenResponse = tokenRequest.asResponse()) {
                if (tokenResponse.getStatus() != 200) {
                    throw new SsfException(
                            "Failed to obtain access token via client_credentials grant. Status: " + tokenResponse.getStatus());
                }

                JsonNode responseJson = tokenResponse.asJson();
                if (!responseJson.has("access_token")) {
                    throw new SsfException(
                            "Failed to obtain access token via client_credentials grant. Missing 'access_token' field in response.");
                }
                String accessToken = responseJson.get("access_token").asText();
                httpRequest.auth(accessToken);
            }
        } catch (SsfException e) {
            throw e;
        } catch (IOException e) {
            throw new SsfException("Failed to obtain access token via client_credentials grant", e);
        }
    }

    protected SimpleHttp createHttpClient() {
        return SimpleHttp.create(session);
    }
}
