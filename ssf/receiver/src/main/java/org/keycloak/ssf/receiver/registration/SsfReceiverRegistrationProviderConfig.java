package org.keycloak.ssf.receiver.registration;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.ws.rs.ForbiddenException;

import org.keycloak.crypto.Algorithm;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resources.admin.AdminAuth;
import org.keycloak.services.resources.admin.fgap.AdminPermissions;
import org.keycloak.utils.KeycloakSessionUtil;

/**
 * Holds the user configuration of an SSF Receiver.
 */
public class SsfReceiverRegistrationProviderConfig extends IdentityProviderModel {

    public static final String DESCRIPTION = "description";

    /**
     * URL of the transmitter's SSF configuration document ({@code .well-known/ssf-configuration}).
     * Optional — when unset, the URL is derived from the configured issuer.
     */
    public static final String SSF_CONFIGURATION_URL = "ssfConfigurationUrl";

    public static final String STREAM_ID = "streamId";

    public static final String STREAM_AUDIENCE = "streamAudience";

    /**
     * Server-owned marker set when the stream was created ad-hoc by Keycloak via the transmitter's
     * Stream Management API. Absent for externally managed streams. Runtime state — not meant to be
     * managed by IaC tooling.
     */
    public static final String STREAM_MANAGED_BY = "ssf.stream.managedBy";

    public static final String STREAM_MANAGED_BY_KEYCLOAK = "KEYCLOAK";

    /**
     * Server-owned informational copy of the {@code events_delivered} set returned by the transmitter
     * on stream creation or refresh. Runtime state — not meant to be managed by IaC tooling.
     */
    public static final String STREAM_EVENTS_DELIVERED = "ssf.stream.eventsDelivered";

    /**
     * Server-owned informational copy of the {@code events_requested} set of the stream, updated on
     * stream creation or refresh. Runtime state — not meant to be managed by IaC tooling.
     */
    public static final String STREAM_EVENTS_REQUESTED = "ssf.stream.eventsRequested";

    /**
     * Server-owned informational copy of the {@code events_supported} set advertised by the
     * transmitter for the stream, updated on stream creation or refresh. Runtime state — not meant
     * to be managed by IaC tooling.
     */
    public static final String STREAM_EVENTS_SUPPORTED = "ssf.stream.eventsSupported";

    /**
     * Server-owned stream status (e.g. {@code enabled}, {@code paused}, {@code disabled}) as
     * reported by the transmitter's status endpoint, computed on stream refresh. Runtime state —
     * not meant to be managed by IaC tooling.
     */
    public static final String STREAM_STATUS = "ssf.stream.status";

    /**
     * Server-owned timestamp (seconds since the epoch) of when the persisted stream state was last
     * read from the transmitter, on stream creation, refresh or sync. Runtime state — not meant to
     * be managed by IaC tooling.
     */
    public static final String STREAM_LAST_REFRESHED_AT = "ssf.stream.lastRefreshedAt";

    /**
     * Prefix of the config keys that hold server-owned stream state. IaC tooling should ignore
     * everything below it, see {@link #preserveServerManagedState(IdentityProviderModel)}.
     */
    public static final String SERVER_MANAGED_STREAM_PREFIX = "ssf.stream.";

    /**
     * Optional alias of the identity provider of this realm through which the users of the
     * transmitter sign in. When set, the subjects of received events are resolved through the
     * federated identities of that identity provider, instead of searching for an identity
     * provider whose issuer matches the subject.
     */
    public static final String LINKED_IDENTITY_PROVIDER_ALIAS = "linkedIdentityProviderAlias";

    /**
     * Whether events only apply to users that have a federated identity of the
     * {@link #LINKED_IDENTITY_PROVIDER_ALIAS linked identity provider}. Defaults to {@code true}:
     * a transmitter can only affect the users it authenticates. When disabled, subjects that
     * cannot be resolved through the linked identity provider fall back to the realm-wide lookup,
     * e.g. any local user with the email of an email subject.
     */
    public static final String RESTRICT_TO_LINKED_IDENTITY_PROVIDER = "restrictToLinkedIdentityProvider";

    public static final String TRANSMITTER_TOKEN = "transmitterToken";

    public static final String TRANSMITTER_TOKEN_TYPE = "transmitterTokenType";

    public static final String TRANSMITTER_AUTH_METHOD = "transmitterAuthMethod";

    public static final String CLIENT_ID = "clientId";

    public static final String CLIENT_SECRET = "clientSecret";

    public static final String CLIENT_AUTH_METHOD = "clientAuthMethod";

    public static final String TOKEN_URL = "tokenUrl";

    public static final String SCOPE = "scope";

    public static final String DELIVERY_METHOD = "deliveryMethod";

    /**
     * Create-time only: comma-separated list of the SSF event types the receiver should handle,
     * as registry aliases (e.g. {@code CaepSessionRevoked}) or full event type URIs for custom
     * events. When the receiver is created, an SSF event mapper is created for each of them and
     * the value is removed from the config again: afterwards the mappers alone define which
     * events are handled and requested from the transmitter.
     */
    public static final String INITIAL_EVENT_TYPES = "initialEventTypes";

    public static final String PUSH_AUTHORIZATION_HEADER = "pushAuthorizationHeader";

    public static final String EXPECTED_SIGNATURE_ALGORITHMS = "expectedSignatureAlgorithms";

    /**
     * JWS signature algorithms this receiver is willing to accept on inbound
     * Security Event Tokens when
     * {@link #EXPECTED_SIGNATURE_ALGORITHMS} is unset. Defaults to the single
     * algorithm mandated by the CAEP interoperability profile 1.0 §2.6.
     *
     * @see <a href="https://openid.github.io/sharedsignals/openid-caep-interoperability-profile-1_0.html#section-2.6">CAEP Interoperability Profile §2.6</a>
     */
    public static final Set<String> DEFAULT_EXPECTED_SIGNATURE_ALGORITHMS = Set.of(Algorithm.RS256);

    /**
     * Known JWS asymmetric signing algorithm names accepted as entries of
     * {@link #EXPECTED_SIGNATURE_ALGORITHMS}. Excludes symmetric HMAC
     * families (HS*) because SET verification on the receiver uses the
     * transmitter's public keys loaded via JWKS.
     */
    private static final Set<String> SUPPORTED_JWS_ALGORITHMS = Set.of(
            Algorithm.RS256, Algorithm.RS384, Algorithm.RS512,
            Algorithm.PS256, Algorithm.PS384, Algorithm.PS512,
            Algorithm.ES256, Algorithm.ES384, Algorithm.ES512,
            Algorithm.EdDSA);

    public SsfReceiverRegistrationProviderConfig() {
    }

    public SsfReceiverRegistrationProviderConfig(IdentityProviderModel model) {
        super(model);
    }

    public String getIssuer() {
        return getConfig().get(ISSUER);
    }

    public void setIssuer(String issuer) {
        getConfig().put(ISSUER, issuer);
    }

    public String getDescription() {
        return getConfig().get(DESCRIPTION);
    }

    public void setDescription(String description) {
        getConfig().put(DESCRIPTION, description);
    }

    public String getTransmitterToken() {
        return getConfig().get(TRANSMITTER_TOKEN);
    }

    public void setTransmitterToken(String transmitterToken) {
        getConfig().put(TRANSMITTER_TOKEN, transmitterToken);
    }

    public TransmitterTokenType getTransmitterTokenType() {
        String value = getConfig().get(TRANSMITTER_TOKEN_TYPE);
        if (value == null) {
            return TransmitterTokenType.ACCESS_TOKEN;
        }
        return TransmitterTokenType.valueOf(value);
    }

    public void setTransmitterTokenType(TransmitterTokenType transmitterTokenType) {
        getConfig().put(TRANSMITTER_TOKEN_TYPE, transmitterTokenType.name());
    }

    public String getPushAuthorizationHeader() {
        return getConfig().get(PUSH_AUTHORIZATION_HEADER);
    }

    public void setPushAuthorizationHeader(String pushAuthorizationHeader) {
        getConfig().put(PUSH_AUTHORIZATION_HEADER, pushAuthorizationHeader);
    }

    public String getStreamId() {
        return getConfig().get(STREAM_ID);
    }

    public void setStreamId(String streamId) {
        getConfig().put(STREAM_ID, streamId);
    }

    public String getSsfConfigurationUrl() {
        return getConfig().get(SSF_CONFIGURATION_URL);
    }

    public void setSsfConfigurationUrl(String ssfConfigurationUrl) {
        getConfig().put(SSF_CONFIGURATION_URL, ssfConfigurationUrl);
    }

    public boolean isKeycloakManagedStream() {
        return STREAM_MANAGED_BY_KEYCLOAK.equals(getConfig().get(STREAM_MANAGED_BY));
    }

    public void setStreamManagedByKeycloak(boolean managedByKeycloak) {
        if (managedByKeycloak) {
            getConfig().put(STREAM_MANAGED_BY, STREAM_MANAGED_BY_KEYCLOAK);
        } else {
            getConfig().remove(STREAM_MANAGED_BY);
        }
    }

    public String getStreamEventsDelivered() {
        return getConfig().get(STREAM_EVENTS_DELIVERED);
    }

    public void setStreamEventsDelivered(String streamEventsDelivered) {
        if (streamEventsDelivered == null || streamEventsDelivered.isBlank()) {
            getConfig().remove(STREAM_EVENTS_DELIVERED);
        } else {
            getConfig().put(STREAM_EVENTS_DELIVERED, streamEventsDelivered);
        }
    }

    public String getStreamEventsRequested() {
        return getConfig().get(STREAM_EVENTS_REQUESTED);
    }

    public void setStreamEventsRequested(String streamEventsRequested) {
        if (streamEventsRequested == null || streamEventsRequested.isBlank()) {
            getConfig().remove(STREAM_EVENTS_REQUESTED);
        } else {
            getConfig().put(STREAM_EVENTS_REQUESTED, streamEventsRequested);
        }
    }

    public String getStreamEventsSupported() {
        return getConfig().get(STREAM_EVENTS_SUPPORTED);
    }

    public void setStreamEventsSupported(String streamEventsSupported) {
        if (streamEventsSupported == null || streamEventsSupported.isBlank()) {
            getConfig().remove(STREAM_EVENTS_SUPPORTED);
        } else {
            getConfig().put(STREAM_EVENTS_SUPPORTED, streamEventsSupported);
        }
    }

    public String getStreamStatus() {
        return getConfig().get(STREAM_STATUS);
    }

    public void setStreamStatus(String streamStatus) {
        if (streamStatus == null || streamStatus.isBlank()) {
            getConfig().remove(STREAM_STATUS);
        } else {
            getConfig().put(STREAM_STATUS, streamStatus);
        }
    }

    /**
     * @return the alias of the linked identity provider or {@code null} if none is configured
     */
    public String getLinkedIdentityProviderAlias() {
        String alias = getConfig().get(LINKED_IDENTITY_PROVIDER_ALIAS);
        return alias == null || alias.isBlank() ? null : alias.trim();
    }

    public void setLinkedIdentityProviderAlias(String alias) {
        if (alias == null || alias.isBlank()) {
            getConfig().remove(LINKED_IDENTITY_PROVIDER_ALIAS);
        } else {
            getConfig().put(LINKED_IDENTITY_PROVIDER_ALIAS, alias);
        }
    }

    public boolean isRestrictToLinkedIdentityProvider() {
        return !"false".equalsIgnoreCase(getConfig().get(RESTRICT_TO_LINKED_IDENTITY_PROVIDER));
    }

    public void setRestrictToLinkedIdentityProvider(boolean restrict) {
        getConfig().put(RESTRICT_TO_LINKED_IDENTITY_PROVIDER, String.valueOf(restrict));
    }

    public Long getStreamLastRefreshedAt() {
        String value = getConfig().get(STREAM_LAST_REFRESHED_AT);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void setStreamLastRefreshedAt(Long lastRefreshedAt) {
        if (lastRefreshedAt == null) {
            getConfig().remove(STREAM_LAST_REFRESHED_AT);
        } else {
            getConfig().put(STREAM_LAST_REFRESHED_AT, String.valueOf(lastRefreshedAt));
        }
    }

    public String getStreamAudience() {
        return getConfig().get(STREAM_AUDIENCE);
    }

    public void setStreamAudience(String streamAudience) {
        getConfig().put(STREAM_AUDIENCE, streamAudience);
    }

    public Set<String> streamAudience() {
        String streamAudience = getStreamAudience();
        if (streamAudience == null || streamAudience.isBlank()) {
            return null;
        }
        return Arrays.stream(streamAudience.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public TransmitterAuthMethod getTransmitterAuthMethod() {
        String value = getConfig().get(TRANSMITTER_AUTH_METHOD);
        if (value == null) {
            return TransmitterAuthMethod.STATIC_TOKEN;
        }
        return TransmitterAuthMethod.valueOf(value);
    }

    public void setTransmitterAuthMethod(TransmitterAuthMethod transmitterAuthMethod) {
        getConfig().put(TRANSMITTER_AUTH_METHOD, transmitterAuthMethod.name());
    }

    public String getClientId() {
        return getConfig().get(CLIENT_ID);
    }

    public void setClientId(String clientId) {
        getConfig().put(CLIENT_ID, clientId);
    }

    public String getClientSecret() {
        return getConfig().get(CLIENT_SECRET);
    }

    public void setClientSecret(String clientSecret) {
        getConfig().put(CLIENT_SECRET, clientSecret);
    }

    public String getClientAuthMethod() {
        String value = getConfig().get(CLIENT_AUTH_METHOD);
        if (value == null) {
            return "client_secret_post";
        }
        return value;
    }

    public void setClientAuthMethod(String clientAuthMethod) {
        getConfig().put(CLIENT_AUTH_METHOD, clientAuthMethod);
    }

    public String getTokenUrl() {
        return getConfig().get(TOKEN_URL);
    }

    public void setTokenUrl(String tokenUrl) {
        getConfig().put(TOKEN_URL, tokenUrl);
    }

    public String getScope() {
        return getConfig().get(SCOPE);
    }

    public void setScope(String scope) {
        getConfig().put(SCOPE, scope);
    }

    public String getInitialEventTypes() {
        return getConfig().get(INITIAL_EVENT_TYPES);
    }

    public void setInitialEventTypes(String initialEventTypes) {
        if (initialEventTypes == null || initialEventTypes.isBlank()) {
            getConfig().remove(INITIAL_EVENT_TYPES);
        } else {
            getConfig().put(INITIAL_EVENT_TYPES, initialEventTypes);
        }
    }

    /**
     * The {@link #INITIAL_EVENT_TYPES initial event types} as an ordered set of aliases and/or full
     * event type URIs, or an empty set when unset.
     */
    public Set<String> initialEventTypes() {
        String raw = getInitialEventTypes();
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    public DeliveryMethod getDeliveryMethod() {
        String value = getConfig().get(DELIVERY_METHOD);
        if (value == null) {
            return DeliveryMethod.PUSH;
        }
        return DeliveryMethod.valueOf(value);
    }

    public void setDeliveryMethod(DeliveryMethod deliveryMethod) {
        getConfig().put(DELIVERY_METHOD, deliveryMethod.name());
    }

    /**
     * Returns the allow-list of JWS signature algorithms this receiver will
     * accept on inbound Security Event Tokens. The decoder rejects any SET
     * whose JWS header {@code alg} is not in this set before any key lookup
     * or signer construction, closing the classic JWS alg-confusion surface.
     *
     * <p>When the config value is unset or blank, returns
     * {@link #DEFAULT_EXPECTED_SIGNATURE_ALGORITHMS} — {@code {RS256}} per
     * CAEP interoperability profile 1.0 §2.6. The set form is deliberate:
     * operators may widen it during a transmitter-side key/algorithm
     * rotation window.
     */
    public Set<String> getExpectedSignatureAlgorithms() {
        String raw = getConfig().get(EXPECTED_SIGNATURE_ALGORITHMS);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_EXPECTED_SIGNATURE_ALGORITHMS;
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public void setExpectedSignatureAlgorithms(Set<String> expectedSignatureAlgorithms) {
        if (expectedSignatureAlgorithms == null || expectedSignatureAlgorithms.isEmpty()) {
            getConfig().remove(EXPECTED_SIGNATURE_ALGORITHMS);
            return;
        }
        getConfig().put(EXPECTED_SIGNATURE_ALGORITHMS, String.join(",", expectedSignatureAlgorithms));
    }

    /**
     * Carries server-owned stream state over from the stored configuration when an update does
     * not contain it.
     *
     * <p>An identity provider update replaces the whole config map. Stream state is written by
     * the server at runtime and unknown to tooling that only declares the operator settings, e.g.
     * Terraform — without this an apply from such a tool would silently detach the receiver from
     * its stream. Preserved are:
     * <ul>
     *     <li>everything below {@link #SERVER_MANAGED_STREAM_PREFIX},</li>
     *     <li>for a Keycloak-managed stream also the stream id, the generated push authorization
     *     header and the audience adopted from the transmitter.</li>
     * </ul>
     * Values that are present in the update always win. To deliberately drop a Keycloak-managed
     * stream, delete the stream instead of clearing its id.
     */
    public void preserveServerManagedState(IdentityProviderModel stored) {

        if (stored == null || stored.getConfig() == null) {
            return;
        }

        Map<String, String> storedConfig = stored.getConfig();
        storedConfig.forEach((key, value) -> {
            if (key.startsWith(SERVER_MANAGED_STREAM_PREFIX)) {
                getConfig().putIfAbsent(key, value);
            }
        });

        if (STREAM_MANAGED_BY_KEYCLOAK.equals(storedConfig.get(STREAM_MANAGED_BY))) {
            for (String key : List.of(STREAM_ID, PUSH_AUTHORIZATION_HEADER, STREAM_AUDIENCE)) {
                String storedValue = storedConfig.get(key);
                String value = getConfig().get(key);
                if (storedValue != null && (value == null || value.isBlank())) {
                    getConfig().put(key, storedValue);
                }
            }
        }
    }

    /**
     * Looks up the stored configuration of this receiver, if it already exists, and
     * {@link #preserveServerManagedState(IdentityProviderModel) preserves} its server-owned state.
     *
     * <p>{@link #validate(RealmModel)} is the only hook that sees the submitted configuration of
     * an identity provider update before it is persisted, but it is not handed the session, hence
     * the lookup via {@link KeycloakSessionUtil}.
     */
    protected void preserveServerManagedState(RealmModel realm) {

        KeycloakSession session = KeycloakSessionUtil.getKeycloakSession();
        if (session == null || realm == null || getAlias() == null) {
            return;
        }

        RealmModel contextRealm = session.getContext().getRealm();
        if (contextRealm == null || !contextRealm.getId().equals(realm.getId())) {
            return;
        }

        IdentityProviderModel stored = session.identityProviders().getByAlias(getAlias());
        if (stored != null && getProviderId() != null && getProviderId().equals(stored.getProviderId())) {
            preserveServerManagedState(stored);
        }

        requireViewPermissionForLinkedIdentityProvider(session, realm, stored);
    }

    /**
     * Linking the receiver to an identity provider makes the receiver act on the users of that
     * identity provider and, with {@link TransmitterAuthMethod#LINKED_IDENTITY_PROVIDER}, use its
     * client credentials. Setting or changing the link therefore requires that the administrator
     * is allowed to view identity providers.
     *
     * <p>Only applies to requests of an authenticated administrator: there is none e.g. for a
     * realm import at startup.
     */
    protected void requireViewPermissionForLinkedIdentityProvider(KeycloakSession session, RealmModel realm, IdentityProviderModel stored) {

        String linkedAlias = getLinkedIdentityProviderAlias();
        if (linkedAlias == null) {
            return;
        }

        String storedLinkedAlias = stored != null && stored.getConfig() != null
                ? stored.getConfig().get(LINKED_IDENTITY_PROVIDER_ALIAS) : null;
        if (linkedAlias.equals(storedLinkedAlias)) {
            // unchanged
            return;
        }

        AdminAuth adminAuth = AdminAuth.getRealmAdminAuth(session).orElse(null);
        if (adminAuth == null) {
            return;
        }

        if (!AdminPermissions.evaluator(session, realm, adminAuth).realm().canViewIdentityProviders()) {
            throw new ForbiddenException("Not allowed to link the SSF receiver to an identity provider");
        }
    }

    @Override
    public void validate(RealmModel realm) {
        super.validate(realm);

        preserveServerManagedState(realm);

        TransmitterAuthMethod authMethod = getTransmitterAuthMethod();
        if (authMethod == TransmitterAuthMethod.LINKED_IDENTITY_PROVIDER) {
            if (getLinkedIdentityProviderAlias() == null) {
                throw new IllegalArgumentException("linkedIdentityProviderAlias is required when using LINKED_IDENTITY_PROVIDER authentication");
            }
        } else if (authMethod == TransmitterAuthMethod.CLIENT_CREDENTIALS) {
            if (isBlank(getTokenUrl())) {
                throw new IllegalArgumentException("tokenUrl is required when using CLIENT_CREDENTIALS authentication");
            }
            if (isBlank(getClientId())) {
                throw new IllegalArgumentException("clientId is required when using CLIENT_CREDENTIALS authentication");
            }
            if (isBlank(getClientSecret())) {
                throw new IllegalArgumentException("clientSecret is required when using CLIENT_CREDENTIALS authentication");
            }
        } else {
            if (isBlank(getTransmitterToken())) {
                throw new IllegalArgumentException("transmitterToken is required when using STATIC_TOKEN authentication");
            }
        }

        validateExpectedSignatureAlgorithms();

        if (getAlias() != null && getAlias().equals(getLinkedIdentityProviderAlias())) {
            throw new IllegalArgumentException("linkedIdentityProviderAlias must refer to another identity provider");
        }
    }

    /**
     * Fails fast at receiver registration time when the
     * {@link #EXPECTED_SIGNATURE_ALGORITHMS} allow-list is empty or contains
     * an unrecognized JWS algorithm name. The "does the realm actually have
     * a verifier for this alg" check is deferred to the decoder, because
     * {@link #validate(RealmModel)} has no {@code KeycloakSession} handle
     * and looking up providers via a thread-local here would add
     * session-binding to a config-only code path.
     */
    protected void validateExpectedSignatureAlgorithms() {
        String raw = getConfig().get(EXPECTED_SIGNATURE_ALGORITHMS);
        if (raw == null || raw.isBlank()) {
            // Unset falls back to DEFAULT_EXPECTED_SIGNATURE_ALGORITHMS at
            // read time; nothing to validate.
            return;
        }
        Set<String> expected = getExpectedSignatureAlgorithms();
        if (expected.isEmpty()) {
            throw new IllegalArgumentException(
                    "expectedSignatureAlgorithms must not be empty — defaults to " + DEFAULT_EXPECTED_SIGNATURE_ALGORITHMS
                            + " when unset.");
        }
        for (String alg : expected) {
            if (!SUPPORTED_JWS_ALGORITHMS.contains(alg)) {
                throw new IllegalArgumentException(
                        "expectedSignatureAlgorithms entry " + alg + " is not a recognized JWS asymmetric signing algorithm"
                                + " (supported: " + SUPPORTED_JWS_ALGORITHMS + ")");
            }
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public static enum TransmitterAuthMethod {
        STATIC_TOKEN,
        CLIENT_CREDENTIALS,
        /**
         * Client credentials grant with the token endpoint, client id, client secret and client
         * authentication method of the {@link #LINKED_IDENTITY_PROVIDER_ALIAS linked identity provider},
         * for transmitters where one client is used for both the logins and the stream management.
         */
        LINKED_IDENTITY_PROVIDER,
    }

    public static enum TransmitterTokenType {
        ACCESS_TOKEN,
        // TODO add support for refresh token
        // REFRESH_TOKEN
    }

    public static enum DeliveryMethod {
        PUSH,
        // we might support polling in the future
        // POLL,
    }
}
