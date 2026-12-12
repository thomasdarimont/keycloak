package org.keycloak.ssf.receiver.transmitter;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

import jakarta.ws.rs.core.HttpHeaders;

import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpRequest;
import org.keycloak.models.IdentityProviderModel;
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
            case CLIENT_CREDENTIALS -> authenticateWithClientCredentials(httpRequest, config.getTokenUrl(),
                    config.getClientId(), config.getClientSecret(), config.getClientAuthMethod(), config.getScope());
            case LINKED_IDENTITY_PROVIDER -> authenticateWithLinkedIdentityProviderCredentials(httpRequest, config);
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

    /**
     * Client credentials grant with the client of the identity provider the receiver is linked
     * to. Only the scope is taken from the receiver configuration, since the scopes needed for the
     * stream management differ from those requested for logins.
     */
    protected void authenticateWithLinkedIdentityProviderCredentials(SimpleHttpRequest httpRequest, SsfReceiverRegistrationProviderConfig config) {

        String linkedAlias = config.getLinkedIdentityProviderAlias();
        IdentityProviderModel linked = linkedAlias != null ? session.identityProviders().getByAlias(linkedAlias) : null;
        if (linked == null) {
            throw new SsfException("The linked identity provider of the SSF receiver does not exist: " + linkedAlias);
        }

        Map<String, String> linkedConfig = linked.getConfig();
        String tokenUrl = linkedConfig.get("tokenUrl");
        String clientId = linkedConfig.get("clientId");
        String clientSecret = linkedConfig.get("clientSecret");
        if (isBlank(tokenUrl) || isBlank(clientId) || isBlank(clientSecret)) {
            throw new SsfException("The linked identity provider has no token URL, client id and client secret to authenticate with: " + linkedAlias);
        }

        // The access token obtained for the client of the linked identity provider is sent to the
        // transmitter endpoints advertised under the issuer of the receiver. Requiring the issuer to
        // be served from the same origin as the token endpoint keeps an administrator of the
        // receiver from redirecting such a token to an arbitrary host by changing the issuer.
        if (!sameOrigin(config.getIssuer(), tokenUrl)) {
            throw new SsfException("The issuer of the SSF receiver and the token URL of the linked identity provider must have the same origin"
                    + " to authenticate with the client of the linked identity provider. Configure client credentials for the receiver instead.");
        }

        String clientAuthMethod = linkedConfig.getOrDefault("clientAuthMethod", "client_secret_post");
        if (!"client_secret_post".equals(clientAuthMethod) && !"client_secret_basic".equals(clientAuthMethod)) {
            throw new SsfException("The client authentication method of the linked identity provider is not supported for the SSF receiver: " + clientAuthMethod);
        }

        authenticateWithClientCredentials(httpRequest, tokenUrl, clientId, clientSecret, clientAuthMethod, config.getScope());
    }

    protected void authenticateWithClientCredentials(SimpleHttpRequest httpRequest, String tokenUrl, String clientId,
                                                     String configuredClientSecret, String clientAuthMethod, String scope) {

        try (VaultStringSecret vaultStringSecret = session.vault().getStringSecret(configuredClientSecret)) {
            String clientSecret = vaultStringSecret.get().orElse(configuredClientSecret);

            SimpleHttpRequest tokenRequest = createHttpClient().doPost(tokenUrl)
                    .param("grant_type", "client_credentials");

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

    /**
     * Whether both URLs have the same scheme, host and port.
     */
    protected static boolean sameOrigin(String url, String otherUrl) {
        try {
            URI uri = URI.create(url);
            URI other = URI.create(otherUrl);
            return uri.getScheme() != null && uri.getHost() != null
                    && uri.getScheme().equalsIgnoreCase(other.getScheme())
                    && uri.getHost().equalsIgnoreCase(other.getHost())
                    && effectivePort(uri) == effectivePort(other);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    protected SimpleHttp createHttpClient() {
        return SimpleHttp.create(session);
    }
}
