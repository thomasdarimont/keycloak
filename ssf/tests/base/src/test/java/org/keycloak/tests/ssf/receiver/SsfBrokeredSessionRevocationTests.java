package org.keycloak.tests.ssf.receiver;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.ws.rs.core.Response;

import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.ClientResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.broker.oidc.OIDCIdentityProviderFactory;
import org.keycloak.common.Profile;
import org.keycloak.events.Details;
import org.keycloak.events.EventType;
import org.keycloak.http.simple.SimpleHttp;
import org.keycloak.http.simple.SimpleHttpResponse;
import org.keycloak.models.Constants;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.models.workflow.DisableUserStepProviderFactory;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ClientScopeRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.EventRepresentation;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;
import org.keycloak.representations.idm.IdentityProviderMapperRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.RealmEventsConfigRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.keycloak.representations.idm.UserSessionRepresentation;
import org.keycloak.representations.workflows.WorkflowRepresentation;
import org.keycloak.representations.workflows.WorkflowStepRepresentation;
import org.keycloak.ssf.Ssf;
import org.keycloak.ssf.event.caep.CaepCredentialChange;
import org.keycloak.ssf.event.caep.CaepSessionRevoked;
import org.keycloak.ssf.event.risc.RiscAccountDisabled;
import org.keycloak.ssf.event.risc.RiscAccountEnabled;
import org.keycloak.ssf.event.risc.RiscAccountPurged;
import org.keycloak.ssf.receiver.event.SsfReceiverEventTypes;
import org.keycloak.ssf.receiver.event.mapper.EnableUserSsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.EndLinkedIdpSessionsSsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.IgnoreSsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.PurgeLinkedUserSsfEventAction;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountDisabledMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountEnabledMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfAccountPurgedMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfCredentialChangeMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfCustomEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfEventMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfSessionOptions;
import org.keycloak.ssf.receiver.event.mapper.SsfSessionRevokedMapper;
import org.keycloak.ssf.receiver.event.mapper.SsfWorkflowTriggerMapper;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderConfig;
import org.keycloak.ssf.receiver.registration.SsfReceiverRegistrationProviderFactory;
import org.keycloak.ssf.transmitter.DefaultSsfTransmitterProviderFactory;
import org.keycloak.ssf.transmitter.SsfScopes;
import org.keycloak.ssf.transmitter.SsfTransmitterConfig;
import org.keycloak.ssf.transmitter.stream.storage.client.ClientStreamStore;
import org.keycloak.testframework.annotations.InjectAdminClient;
import org.keycloak.testframework.annotations.InjectKeycloakUrls;
import org.keycloak.testframework.annotations.InjectRealm;
import org.keycloak.testframework.annotations.InjectSimpleHttp;
import org.keycloak.testframework.annotations.KeycloakIntegrationTest;
import org.keycloak.testframework.injection.LifeCycle;
import org.keycloak.testframework.oauth.OAuthClient;
import org.keycloak.testframework.oauth.annotations.InjectOAuthClient;
import org.keycloak.testframework.realm.ClientBuilder;
import org.keycloak.testframework.realm.ManagedRealm;
import org.keycloak.testframework.realm.RealmBuilder;
import org.keycloak.testframework.realm.RealmConfig;
import org.keycloak.testframework.realm.UserBuilder;
import org.keycloak.testframework.server.DefaultKeycloakServerConfig;
import org.keycloak.testframework.server.KeycloakServerConfigBuilder;
import org.keycloak.testframework.server.KeycloakUrls;
import org.keycloak.testframework.ui.annotations.InjectPage;
import org.keycloak.testframework.ui.annotations.InjectWebDriver;
import org.keycloak.testframework.ui.page.LoginPage;
import org.keycloak.testframework.ui.webdriver.ManagedWebDriver;
import org.keycloak.testframework.util.ApiUtil;

import com.fasterxml.jackson.databind.JsonNode;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * End-to-end test for the "IdP signals the relying party" scenario with both SSF sides
 * hosted by Keycloak in a single server:
 *
 * <ul>
 *     <li>{@link #IDP_REALM_NAME} is the SSF Transmitter and the OIDC identity provider that
 *         holds the users. A single client represents the app realm there: it is used for the
 *         brokered OIDC logins and, via its service account, as the SSF receiver client.</li>
 *     <li>{@link #APP_REALM_NAME} brokers logins to the IdP realm via an {@code oidc} identity
 *         provider and receives its security events via an {@code ssf-receiver} identity
 *         provider. The stream is created ad-hoc by the receiver through the transmitter's
 *         Stream Management API, with PUSH delivery straight into the receiver's push endpoint.</li>
 * </ul>
 *
 * <p>Each test signs a user in to the app realm through the broker and then changes the
 * user's state in the IdP realm. The transmitter emits the corresponding SET with an
 * {@code iss_sub} subject, which the receiver resolves to the brokered user via the
 * federated identities of the {@code oidc} identity provider it is linked to.
 * What the receiver does with the event is selected by its SSF event mappers, which are created
 * from the event types selected when the receiver is created.
 */
@KeycloakIntegrationTest(config = SsfBrokeredSessionRevocationTests.BrokeredSessionRevocationServerConfig.class)
public class SsfBrokeredSessionRevocationTests {

    static final String IDP_REALM_NAME = "ssf-broker-idp";
    static final String APP_REALM_NAME = "ssf-broker-app";

    static final String IDP_REALM_ISSUER = "http://localhost:8080/realms/" + IDP_REALM_NAME;
    static final String APP_REALM_ISSUER = "http://localhost:8080/realms/" + APP_REALM_NAME;

    /**
     * Client in the IdP realm representing the app realm, used for brokered logins and as SSF receiver client.
     */
    static final String APP_CLIENT_ID = "ssf-app";
    static final String APP_CLIENT_SECRET = "ssf-app-secret";

    static final String OIDC_IDP_ALIAS = "ssf-idp";
    static final String SSF_RECEIVER_ALIAS = "ssf-idp-events";

    static final String USER_LOGOUT = "alice";
    static final String USER_PASSWORD_CHANGE = "bob";
    static final String USER_DISABLED = "carol";
    static final String USER_DELETED = "dave";
    static final String USER_CONDITION = "erin";
    static final String USER_DISABLED_LOCALLY = "frank";
    static final String USER_WORKFLOW = "grace";
    static final String USER_IGNORED = "heidi";
    static final String USER_NOT_BROKERED = "ivan";
    static final String USER_TWO_SESSIONS = "judy";
    static final String USER_PURGED = "kate";
    static final String USER_UNLINKED = "leo";
    static final String USER_NOT_BROKERED_PURGED = "mona";
    static final String USER_RECORDED_ONCE = "nina";
    static final String USER_REENABLED = "olga";
    static final String USER_DISABLED_BY_ADMIN = "paul";
    static final String USER_TWO_IDP_SESSIONS = "quinn";
    static final String USER_OFFLINE = "rita";
    static final String USER_PASSWORD = "test";

    /**
     * The mapper types of the events that have a mapper type of their own, by event type.
     */
    static final Map<String, String> TYPED_EVENT_MAPPERS = Map.of(
            CaepSessionRevoked.TYPE, SsfSessionRevokedMapper.PROVIDER_ID,
            CaepCredentialChange.TYPE, SsfCredentialChangeMapper.PROVIDER_ID,
            RiscAccountDisabled.TYPE, SsfAccountDisabledMapper.PROVIDER_ID,
            RiscAccountPurged.TYPE, SsfAccountPurgedMapper.PROVIDER_ID,
            RiscAccountEnabled.TYPE, SsfAccountEnabledMapper.PROVIDER_ID);

    static final Duration REVOCATION_TIMEOUT = Duration.ofSeconds(10);

    @InjectRealm(ref = "idp", config = IdpRealm.class, lifecycle = LifeCycle.CLASS)
    ManagedRealm idpRealm;

    @InjectRealm(ref = "app", config = AppRealm.class, lifecycle = LifeCycle.CLASS)
    ManagedRealm appRealm;

    @InjectOAuthClient(realmRef = "app")
    OAuthClient oauth;

    @InjectWebDriver
    ManagedWebDriver driver;

    @InjectPage
    LoginPage loginPage;

    @InjectSimpleHttp
    SimpleHttp http;

    @InjectAdminClient
    Keycloak adminClient;

    @InjectKeycloakUrls
    KeycloakUrls keycloakUrls;

    @BeforeEach
    public void setup() throws IOException {
        // The SSF scopes are created by RealmPostCreateEvent after client import, so they
        // cannot be declared on the realm config and are assigned here instead.
        assignOptionalClientScopes(idpRealm, APP_CLIENT_ID, SsfScopes.SCOPE_SSF_READ, SsfScopes.SCOPE_SSF_MANAGE);
        ensureStreamCreated();
    }

    @AfterEach
    public void cleanup() {
        // Every test signs in a different user, so drop the SSO cookies of both realms. Cookies can
        // only be deleted for the site the browser is currently on, which after a login is the
        // callback of the test OAuth client and not Keycloak.
        for (ManagedRealm realm : List.of(idpRealm, appRealm)) {
            driver.open(realm.getBaseUrl() + "/.well-known/openid-configuration");
            driver.cookies().deleteAll();
        }
    }

    @Test
    public void testLogoutAtIdpRevokesBrokeredSession() {

        // USER_SESSION_DELETED is not saved by default
        RealmEventsConfigRepresentation eventsConfig = appRealm.admin().getRealmEventsConfig();
        if (!eventsConfig.getEnabledEventTypes().contains(EventType.USER_SESSION_DELETED.name())) {
            eventsConfig.getEnabledEventTypes().add(EventType.USER_SESSION_DELETED.name());
            appRealm.admin().updateRealmEventsConfig(eventsConfig);
        }

        loginViaBroker(USER_LOGOUT);
        Assertions.assertEquals(1, appSessionCount(USER_LOGOUT), "brokered login should create a session in the app realm");
        String appUserId = userByUsername(appRealm, USER_LOGOUT).toRepresentation().getId();

        // admin "sign out" of all sessions of the user in the IdP realm -> CAEP session-revoked
        idpUser(USER_LOGOUT).logout();

        awaitNoAppSessions(USER_LOGOUT);

        // the removed session is audited with the same details as the other changes made for SSF events
        assertUserChangeRecorded(EventType.USER_SESSION_DELETED, appUserId, eventMapper(CaepSessionRevoked.TYPE), null);
    }

    @Test
    public void testPasswordChangeAtIdpRevokesBrokeredSession() {

        loginViaBroker(USER_PASSWORD_CHANGE);
        Assertions.assertEquals(1, appSessionCount(USER_PASSWORD_CHANGE), "brokered login should create a session in the app realm");

        // admin password reset in the IdP realm -> CAEP credential-change
        resetIdpPassword(USER_PASSWORD_CHANGE, "changed-" + USER_PASSWORD);

        awaitNoAppSessions(USER_PASSWORD_CHANGE);
    }

    @Test
    public void testDisablingUserAtIdpRevokesBrokeredSession() {

        loginViaBroker(USER_DISABLED);
        Assertions.assertEquals(1, appSessionCount(USER_DISABLED), "brokered login should create a session in the app realm");

        // admin disables the user in the IdP realm -> RISC account-disabled
        UserResource user = idpUser(USER_DISABLED);
        UserRepresentation representation = user.toRepresentation();
        representation.setEnabled(false);
        user.update(representation);

        awaitNoAppSessions(USER_DISABLED);
    }

    @Test
    public void testDeletingUserAtIdpRevokesBrokeredSession() {

        loginViaBroker(USER_DELETED);
        Assertions.assertEquals(1, appSessionCount(USER_DELETED), "brokered login should create a session in the app realm");

        // admin deletes the user in the IdP realm -> RISC account-purged
        idpUser(USER_DELETED).remove();

        awaitNoAppSessions(USER_DELETED);

        // only the sessions are ended, the brokered user itself is kept in the app realm
        Assertions.assertEquals(1, appRealm.admin().users().searchByUsername(USER_DELETED, true).size(),
                "the brokered user should still exist in the app realm");
    }

    @Test
    public void testReceiverIsCreatedWithMappersForSelectedEvents() {

        var receiver = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS);
        List<IdentityProviderMapperRepresentation> mappers = receiver.getMappers();

        // one mapper per selected event, of the mapper type of that event, named after the event
        Map<String, String> mapperTypeByName = mappers.stream().collect(Collectors.toMap(
                IdentityProviderMapperRepresentation::getName, IdentityProviderMapperRepresentation::getIdentityProviderMapper));
        Assertions.assertEquals(Map.of(
                "session-revoked", SsfSessionRevokedMapper.PROVIDER_ID,
                "credential-change", SsfCredentialChangeMapper.PROVIDER_ID,
                "account-disabled", SsfAccountDisabledMapper.PROVIDER_ID,
                "account-purged", SsfAccountPurgedMapper.PROVIDER_ID,
                "account-enabled", SsfAccountEnabledMapper.PROVIDER_ID), mapperTypeByName);

        // configured with explicit defaults: sessions are ended, and only those of the linked identity provider
        Map<String, String> disabledConfig = eventMapper(RiscAccountDisabled.TYPE).getConfig();
        Assertions.assertEquals(SsfAccountDisabledMapper.ACTION_END_SESSIONS, disabledConfig.get(SsfEventMapper.ACTION));
        Assertions.assertEquals(SsfSessionOptions.SCOPE_LINKED_IDP, disabledConfig.get(SsfSessionOptions.SESSION_SCOPE));
        Assertions.assertEquals("false", disabledConfig.get(SsfSessionOptions.INCLUDE_OFFLINE_SESSIONS));
        Assertions.assertEquals(SsfAccountPurgedMapper.ACTION_END_SESSIONS,
                eventMapper(RiscAccountPurged.TYPE).getConfig().get(SsfEventMapper.ACTION));
        Assertions.assertEquals(SsfSessionOptions.DEFAULT_ALL_SESSIONS_MARKER,
                eventMapper(CaepSessionRevoked.TYPE).getConfig().get(SsfSessionOptions.ALL_SESSIONS_MARKER));
        Assertions.assertEquals("false", eventMapper(CaepSessionRevoked.TYPE).getConfig().get(SsfEventMapper.RECORD_EVENT));

        // the selection is a create-time input only, afterwards the mappers are the source of truth
        Assertions.assertNull(receiver.toRepresentation().getConfig().get(SsfReceiverRegistrationProviderConfig.INITIAL_EVENT_TYPES));
    }

    @Test
    public void testCredentialChangeMapperCanBeLimitedToCredentialTypes() {

        IdentityProviderMapperRepresentation mapper = eventMapper(CaepCredentialChange.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            loginViaBroker(USER_CONDITION);
            Assertions.assertEquals(1, appSessionCount(USER_CONDITION), "brokered login should create a session in the app realm");

            // the mapper only applies to changes of an otp credential -> a password change must not end the session
            mapper.getConfig().put(SsfCredentialChangeMapper.CREDENTIAL_TYPES, "otp");
            updateEventMapper(mapper);

            resetIdpPassword(USER_CONDITION, "first-" + USER_PASSWORD);
            Awaitility.await("session of '" + USER_CONDITION + "' to survive a change of a credential type the mapper is not limited to")
                    .during(Duration.ofSeconds(3))
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(250))
                    .until(() -> appSessionCount(USER_CONDITION) == 1);

            // now the mapper also handles password changes
            mapper.getConfig().put(SsfCredentialChangeMapper.CREDENTIAL_TYPES, "password" + Constants.CFG_DELIMITER + "otp");
            updateEventMapper(mapper);

            resetIdpPassword(USER_CONDITION, "second-" + USER_PASSWORD);
            awaitNoAppSessions(USER_CONDITION);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testAccountDisabledMapperCanDisableBrokeredUser() {

        IdentityProviderMapperRepresentation mapper = eventMapper(RiscAccountDisabled.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfEventMapper.ACTION, SsfAccountDisabledMapper.ACTION_DISABLE_USER);
            updateEventMapper(mapper);

            loginViaBroker(USER_DISABLED_LOCALLY);
            Assertions.assertTrue(userByUsername(appRealm, USER_DISABLED_LOCALLY).toRepresentation().isEnabled());

            UserResource user = idpUser(USER_DISABLED_LOCALLY);
            UserRepresentation representation = user.toRepresentation();
            representation.setEnabled(false);
            user.update(representation);

            Awaitility.await("brokered user '" + USER_DISABLED_LOCALLY + "' to be disabled in the app realm by the SSF receiver")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertFalse(
                            userByUsername(appRealm, USER_DISABLED_LOCALLY).toRepresentation().isEnabled()));

            // the change is audited
            assertUserChangeRecorded(EventType.USER_DISABLED,
                    userByUsername(appRealm, USER_DISABLED_LOCALLY).toRepresentation().getId(), mapper, null);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testWorkflowTriggerMapperActivatesWorkflowForBrokeredUser() {

        // a workflow in the app realm that disables the user it is activated for
        String workflowName = "ssf-disable-user";
        WorkflowRepresentation workflow = WorkflowRepresentation.withName(workflowName)
                .withSteps(WorkflowStepRepresentation.create().of(DisableUserStepProviderFactory.ID).build())
                .build();
        String workflowId;
        try (Response response = appRealm.admin().workflows().create(workflow)) {
            Assertions.assertEquals(201, response.getStatus(), "workflow should be created in the app realm");
            workflowId = ApiUtil.getCreatedId(response);
        }

        // a workflow trigger mapper next to the initial mapper of the event, the workflow is referenced by name
        IdentityProviderMapperRepresentation mapper = new IdentityProviderMapperRepresentation();
        mapper.setName("account-disabled-workflow");
        mapper.setIdentityProviderAlias(SSF_RECEIVER_ALIAS);
        mapper.setIdentityProviderMapper(SsfWorkflowTriggerMapper.PROVIDER_ID);
        mapper.setConfig(new HashMap<>(Map.of(
                SsfEventMapper.EVENT_TYPE, "RiscAccountDisabled",
                SsfWorkflowTriggerMapper.WORKFLOW, workflowName)));
        String mapperId;
        try (Response response = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).addMapper(mapper)) {
            Assertions.assertEquals(201, response.getStatus());
            mapperId = ApiUtil.getCreatedId(response);
        }
        try {
            loginViaBroker(USER_WORKFLOW);
            Assertions.assertTrue(userByUsername(appRealm, USER_WORKFLOW).toRepresentation().isEnabled());

            UserResource user = idpUser(USER_WORKFLOW);
            UserRepresentation representation = user.toRepresentation();
            representation.setEnabled(false);
            user.update(representation);

            Awaitility.await("brokered user '" + USER_WORKFLOW + "' to be disabled in the app realm by the triggered workflow")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertFalse(
                            userByUsername(appRealm, USER_WORKFLOW).toRepresentation().isEnabled()));
        } finally {
            appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).delete(mapperId);
            appRealm.admin().workflows().workflow(workflowId).delete().close();
        }
    }

    @Test
    public void testStreamRequestsEventTypesHandledByMappers() throws IOException {

        String streamUrl = keycloakUrls.getAdmin() + "/realms/" + appRealm.getName()
                + "/ssf/receivers/" + SSF_RECEIVER_ALIAS + "/stream";
        try (SimpleHttpResponse response = http.doGet(streamUrl)
                .auth(adminClient.tokenManager().getAccessTokenString())
                .acceptJson()
                .asResponse()) {
            Assertions.assertEquals(200, response.getStatus());

            Set<String> eventsRequested = new HashSet<>();
            response.asJson().get("events_requested").forEach(eventType -> eventsRequested.add(eventType.asText()));

            // exactly the event types of the mappers
            Assertions.assertEquals(Set.of(CaepSessionRevoked.TYPE, CaepCredentialChange.TYPE,
                    RiscAccountDisabled.TYPE, RiscAccountPurged.TYPE, RiscAccountEnabled.TYPE), eventsRequested);
        }
    }

    @Test
    public void testEventWithoutEffectIsRecordedWhenMapperRecordsEvents() {

        IdentityProviderMapperRepresentation mapper = eventMapper(RiscAccountEnabled.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
            updateEventMapper(mapper);

            loginViaBroker(USER_IGNORED);
            String appUserId = userByUsername(appRealm, USER_IGNORED).toRepresentation().getId();

            // the user was never disabled by the receiver, so the account-enabled event changes nothing
            setIdpUserEnabled(USER_IGNORED, false);
            setIdpUserEnabled(USER_IGNORED, true);

            List<String> recordedType = List.of(SsfReceiverEventTypes.SSF_EVENT_RECEIVED.name());
            Awaitility.await("account-enabled event of '" + USER_IGNORED + "' to be recorded in the app realm")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> {
                        List<EventRepresentation> events = appRealm.admin().getEvents(
                                recordedType, null, appUserId, null, null, null, null, null);
                        Assertions.assertEquals(1, events.size());
                        Map<String, String> details = events.get(0).getDetails();
                        Assertions.assertEquals(RiscAccountEnabled.TYPE, details.get("ssf_set_event_type"));
                        Assertions.assertEquals("RiscAccountEnabled", details.get("ssf_set_event_alias"));
                        Assertions.assertEquals(EnableUserSsfEventAction.ID, details.get("ssf_actions"));
                        Assertions.assertEquals(SSF_RECEIVER_ALIAS, details.get("ssf_receiver_alias"));
                        Assertions.assertEquals(mapper.getName(), details.get("ssf_event_mappers"));
                    });

            // the event was only recorded
            Assertions.assertTrue(appRealm.admin().getEvents(List.of(EventType.USER_ENABLED.name()), null,
                    appUserId, null, null, null, null, null).isEmpty());
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testEventHandledByMultipleRecordingMappersIsRecordedOnce() {

        IdentityProviderMapperRepresentation endSessions = eventMapper(RiscAccountDisabled.TYPE);
        Map<String, String> originalConfig = new HashMap<>(endSessions.getConfig());
        List<String> addedMapperIds = new ArrayList<>();
        try {
            endSessions.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
            updateEventMapper(endSessions);

            // two more mappers for the same event, running after the initial one: only one of them records the event
            addedMapperIds.add(addIgnoringEventMapper("account-disabled-audit", "RiscAccountDisabled", 5, true));
            addedMapperIds.add(addIgnoringEventMapper("account-disabled-silent", "RiscAccountDisabled", 6, false));

            loginViaBroker(USER_RECORDED_ONCE);
            String appUserId = userByUsername(appRealm, USER_RECORDED_ONCE).toRepresentation().getId();

            UserResource user = idpUser(USER_RECORDED_ONCE);
            UserRepresentation representation = user.toRepresentation();
            representation.setEnabled(false);
            user.update(representation);

            awaitNoAppSessions(USER_RECORDED_ONCE);

            // a single event lists the recording mappers and their actions in execution order
            List<EventRepresentation> events = appRealm.admin().getEvents(
                    List.of(SsfReceiverEventTypes.SSF_EVENT_RECEIVED.name()), null, appUserId, null, null, null, null, null);
            Assertions.assertEquals(1, events.size());
            Map<String, String> details = events.get(0).getDetails();
            Assertions.assertEquals(endSessions.getName() + ",account-disabled-audit", details.get("ssf_event_mappers"));
            Assertions.assertEquals(EndLinkedIdpSessionsSsfEventAction.ID + "," + IgnoreSsfEventAction.ID, details.get("ssf_actions"));
        } finally {
            addedMapperIds.forEach(mapperId -> appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).delete(mapperId));
            endSessions.setConfig(originalConfig);
            updateEventMapper(endSessions);
        }
    }

    @Test
    public void testAccountEnabledMapperOnlyEnablesUsersDisabledByReceiver() {

        IdentityProviderMapperRepresentation disableMapper = eventMapper(RiscAccountDisabled.TYPE);
        IdentityProviderMapperRepresentation enableMapper = eventMapper(RiscAccountEnabled.TYPE);
        Map<String, String> disableConfig = new HashMap<>(disableMapper.getConfig());
        Map<String, String> enableConfig = new HashMap<>(enableMapper.getConfig());
        try {
            disableMapper.getConfig().put(SsfEventMapper.ACTION, SsfAccountDisabledMapper.ACTION_DISABLE_USER);
            updateEventMapper(disableMapper);
            enableMapper.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
            updateEventMapper(enableMapper);

            // a user disabled by the receiver is enabled again once it is enabled at the IdP
            loginViaBroker(USER_REENABLED);
            String reenabledId = userByUsername(appRealm, USER_REENABLED).toRepresentation().getId();
            setIdpUserEnabled(USER_REENABLED, false);
            awaitAppUserEnabled(USER_REENABLED, false);

            setIdpUserEnabled(USER_REENABLED, true);
            awaitAppUserEnabled(USER_REENABLED, true);
            assertUserChangeRecorded(EventType.USER_ENABLED, reenabledId, enableMapper, null);

            // a user disabled by an admin of the app realm stays disabled
            cleanup(); // sign out the first user in the browser
            loginViaBroker(USER_DISABLED_BY_ADMIN);
            UserResource appUser = userByUsername(appRealm, USER_DISABLED_BY_ADMIN);
            UserRepresentation appRepresentation = appUser.toRepresentation();
            appRepresentation.setEnabled(false);
            appUser.update(appRepresentation);

            setIdpUserEnabled(USER_DISABLED_BY_ADMIN, false);
            setIdpUserEnabled(USER_DISABLED_BY_ADMIN, true);

            // the account-enabled event was handled by the mapper ...
            Awaitility.await("account-enabled event of '" + USER_DISABLED_BY_ADMIN + "' to be handled in the app realm")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertEquals(1, appRealm.admin().getEvents(
                            List.of(SsfReceiverEventTypes.SSF_EVENT_RECEIVED.name()), null, appRepresentation.getId(),
                            null, null, null, null, null).size()));
            // ... without enabling the user
            Assertions.assertFalse(appUser.toRepresentation().isEnabled());
            Assertions.assertTrue(appRealm.admin().getEvents(List.of(EventType.USER_ENABLED.name()), null,
                    appRepresentation.getId(), null, null, null, null, null).isEmpty());
        } finally {
            disableMapper.setConfig(disableConfig);
            updateEventMapper(disableMapper);
            enableMapper.setConfig(enableConfig);
            updateEventMapper(enableMapper);
        }
    }

    @Test
    public void testEndLinkedIdpSessionsEndsOnlySessionsOfRevokedIdpSession() {

        IdentityProviderMapperRepresentation mapper = eventMapper(CaepSessionRevoked.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfSessionOptions.SESSION_SCOPE, SsfSessionOptions.SCOPE_LINKED_IDP);
            updateEventMapper(mapper);

            // two sign-ins from different browsers: two sessions at the IdP, each with a session in the app realm
            loginViaBroker(USER_TWO_IDP_SESSIONS);
            cleanup();
            loginViaBroker(USER_TWO_IDP_SESSIONS);
            List<UserSessionRepresentation> idpSessions = idpUser(USER_TWO_IDP_SESSIONS).getUserSessions();
            Assertions.assertEquals(2, idpSessions.size());
            Assertions.assertEquals(2, appSessionCount(USER_TWO_IDP_SESSIONS));

            // admin ends one of the sessions at the IdP -> CAEP session-revoked naming that session
            idpRealm.admin().deleteSession(idpSessions.get(0).getId(), false);

            Awaitility.await("app session of the revoked IdP session of '" + USER_TWO_IDP_SESSIONS + "' to be removed")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertEquals(1, appSessionCount(USER_TWO_IDP_SESSIONS)));
            Awaitility.await("app session of the other IdP session of '" + USER_TWO_IDP_SESSIONS + "' to be kept")
                    .during(Duration.ofSeconds(2))
                    .atMost(Duration.ofSeconds(4))
                    .pollInterval(Duration.ofMillis(250))
                    .until(() -> appSessionCount(USER_TWO_IDP_SESSIONS) == 1);

            idpRealm.admin().deleteSession(idpSessions.get(1).getId(), false);
            awaitNoAppSessions(USER_TWO_IDP_SESSIONS);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testIncludeOfflineSessionsRemovesOfflineSessions() {

        IdentityProviderMapperRepresentation mapper = eventMapper(CaepCredentialChange.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfSessionOptions.INCLUDE_OFFLINE_SESSIONS, "true");
            updateEventMapper(mapper);

            loginViaBroker(USER_OFFLINE);
            UserResource appUser = userByUsername(appRealm, USER_OFFLINE);

            // an offline session of the brokered user in the app realm, obtained with a local password
            CredentialRepresentation localPassword = new CredentialRepresentation();
            localPassword.setType(CredentialRepresentation.PASSWORD);
            localPassword.setValue("local-" + USER_PASSWORD);
            localPassword.setTemporary(false);
            appUser.resetPassword(localPassword);
            oauth.scope(OAuth2Constants.OFFLINE_ACCESS);
            Assertions.assertNotNull(oauth.passwordGrantRequest(USER_OFFLINE, "local-" + USER_PASSWORD).send().getRefreshToken());
            String clientUuid = appRealm.admin().clients().findByClientId(oauth.getClientId()).get(0).getId();
            Assertions.assertEquals(1, appUser.getOfflineSessions(clientUuid).size());

            resetIdpPassword(USER_OFFLINE, "changed-" + USER_PASSWORD);

            Awaitility.await("offline session of '" + USER_OFFLINE + "' to be removed by the SSF receiver")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertTrue(appUser.getOfflineSessions(clientUuid).isEmpty()));
        } finally {
            oauth.scope(null);
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testStreamSyncStatusAndSync() throws IOException {

        JsonNode status = streamSyncStatus();
        Assertions.assertTrue(status.get("inSync").asBoolean(), "a freshly created stream should be in sync: " + status);
        Assertions.assertTrue(status.get("keycloakManaged").asBoolean());
        Assertions.assertTrue(status.get("lastRefreshedAt").asLong() > 0);
        status.get("mappers").forEach(mapper ->
                Assertions.assertEquals("DELIVERED", mapper.get("state").asText(), "the events of all initial mappers should be delivered: " + mapper));

        // a mapper for an event type the transmitter does not know
        String unsupportedEventType = "https://events.example.org/ssf/event-type/unsupported";
        IdentityProviderMapperRepresentation mapper = new IdentityProviderMapperRepresentation();
        mapper.setName("unsupported");
        mapper.setIdentityProviderAlias(SSF_RECEIVER_ALIAS);
        mapper.setIdentityProviderMapper(SsfCustomEventMapper.PROVIDER_ID);
        mapper.setConfig(new HashMap<>(Map.of(
                SsfEventMapper.EVENT_TYPE, unsupportedEventType,
                SsfEventMapper.ACTION, IgnoreSsfEventAction.ID)));
        String mapperId;
        try (Response response = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).addMapper(mapper)) {
            Assertions.assertEquals(201, response.getStatus());
            mapperId = ApiUtil.getCreatedId(response);
        }

        boolean mapperRemoved = false;
        try {
            // the stream does not request the event type yet
            status = streamSyncStatus();
            Assertions.assertFalse(status.get("inSync").asBoolean(), "a new mapper should put the stream out of sync: " + status);
            Assertions.assertEquals("PENDING_SYNC", status.get("mappers").get(mapperId).get("state").asText());
            Assertions.assertEquals(List.of(unsupportedEventType), textValues(status.get("notRequested")));

            // after the sync it is requested, but the transmitter does not deliver it
            status = syncStream();
            Assertions.assertTrue(status.get("inSync").asBoolean(), "the stream should be in sync after a sync: " + status);
            Assertions.assertEquals("NOT_DELIVERED", status.get("mappers").get(mapperId).get("state").asText());
            Assertions.assertEquals(List.of(unsupportedEventType), textValues(status.get("notDelivered")));
            Assertions.assertEquals("DELIVERED", status.get("mappers").get(eventMapper(CaepSessionRevoked.TYPE).getId()).get("state").asText());

            // without the mapper the stream requests an event type nobody handles
            appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).delete(mapperId);
            mapperRemoved = true;
            status = streamSyncStatus();
            Assertions.assertFalse(status.get("inSync").asBoolean(), "a removed mapper should put the stream out of sync: " + status);
            Assertions.assertEquals(List.of(unsupportedEventType), textValues(status.get("requestedWithoutMapper")));

            status = syncStream();
            Assertions.assertTrue(status.get("inSync").asBoolean(), "the stream should be in sync again: " + status);
            Assertions.assertTrue(textValues(status.get("requestedWithoutMapper")).isEmpty());
        } finally {
            if (!mapperRemoved) {
                appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).delete(mapperId);
                syncStream();
            }
        }
    }

    @Test
    public void testReceiverUpdatePreservesServerManagedStreamState() {

        var receiverResource = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS);
        IdentityProviderRepresentation receiver = receiverResource.toRepresentation();
        Map<String, String> before = new HashMap<>(receiver.getConfig());
        Assertions.assertNotNull(before.get(SsfReceiverRegistrationProviderConfig.STREAM_ID));
        Assertions.assertNotNull(before.get(SsfReceiverRegistrationProviderConfig.STREAM_LAST_REFRESHED_AT));

        // an update as sent by tooling that only knows the operator settings, e.g. Terraform:
        // none of the state the server wrote for the Keycloak-managed stream is part of it
        receiver.getConfig().keySet().removeIf(key -> key.startsWith(SsfReceiverRegistrationProviderConfig.SERVER_MANAGED_STREAM_PREFIX));
        receiver.getConfig().remove(SsfReceiverRegistrationProviderConfig.STREAM_ID);
        receiver.getConfig().remove(SsfReceiverRegistrationProviderConfig.PUSH_AUTHORIZATION_HEADER);
        receiver.getConfig().put(SsfReceiverRegistrationProviderConfig.DESCRIPTION, "updated description");
        receiverResource.update(receiver);

        Map<String, String> after = receiverResource.toRepresentation().getConfig();
        Assertions.assertEquals("updated description", after.get(SsfReceiverRegistrationProviderConfig.DESCRIPTION));
        for (String key : before.keySet()) {
            if (key.startsWith(SsfReceiverRegistrationProviderConfig.SERVER_MANAGED_STREAM_PREFIX)
                    || key.equals(SsfReceiverRegistrationProviderConfig.STREAM_ID)
                    || key.equals(SsfReceiverRegistrationProviderConfig.PUSH_AUTHORIZATION_HEADER)) {
                Assertions.assertEquals(before.get(key), after.get(key), "server-managed stream state should survive the update: " + key);
            }
        }
    }

    @Test
    public void testEventsOnlyApplyToUsersOfLinkedIdentityProvider() {

        // A local user of the app realm that happens to have the email of a user of the IdP realm,
        // but never signed in through the linked identity provider.
        String localUsername = USER_NOT_BROKERED + "-local";
        UserRepresentation localUser = new UserRepresentation();
        localUser.setUsername(localUsername);
        localUser.setEmail(USER_NOT_BROKERED + "@local.test");
        localUser.setEmailVerified(true);
        localUser.setFirstName("Ivan");
        localUser.setLastName("Local");
        localUser.setEnabled(true);
        CredentialRepresentation localPassword = new CredentialRepresentation();
        localPassword.setType(CredentialRepresentation.PASSWORD);
        localPassword.setValue(USER_PASSWORD);
        localPassword.setTemporary(false);
        localUser.setCredentials(List.of(localPassword));
        String localUserId;
        try (Response response = appRealm.admin().users().create(localUser)) {
            Assertions.assertEquals(201, response.getStatus());
            localUserId = ApiUtil.getCreatedId(response);
        }

        // let the transmitter identify users by email instead of iss_sub
        ClientResource receiverClient = idpRealm.admin().clients().get(
                idpRealm.admin().clients().findByClientId(APP_CLIENT_ID).get(0).getId());
        setClientAttribute(receiverClient, ClientStreamStore.SSF_STREAM_USER_SUBJECT_FORMAT_KEY, "email");

        var receiverResource = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS);
        IdentityProviderMapperRepresentation mapper = eventMapper(CaepCredentialChange.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            // end all sessions of the user the event resolves to, so that only the resolution decides
            mapper.getConfig().put(SsfSessionOptions.SESSION_SCOPE, SsfSessionOptions.SCOPE_ALL);
            updateEventMapper(mapper);

            Assertions.assertNotNull(oauth.passwordGrantRequest(localUsername, USER_PASSWORD).send().getAccessToken(),
                    "the local user should be able to sign in to the app realm");
            Assertions.assertEquals(1, appSessionCount(localUsername));

            // the email subject resolves to the local user, who is not a user of the linked identity provider
            resetIdpPassword(USER_NOT_BROKERED, "first-" + USER_PASSWORD);
            Awaitility.await("session of the local user to survive an event of a transmitter that does not authenticate them")
                    .during(Duration.ofSeconds(3))
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(250))
                    .until(() -> appSessionCount(localUsername) == 1);

            // without the restriction the realm-wide lookup by email applies
            IdentityProviderRepresentation receiver = receiverResource.toRepresentation();
            receiver.getConfig().put(SsfReceiverRegistrationProviderConfig.RESTRICT_TO_LINKED_IDENTITY_PROVIDER, "false");
            receiverResource.update(receiver);

            resetIdpPassword(USER_NOT_BROKERED, "second-" + USER_PASSWORD);
            awaitNoAppSessions(localUsername);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
            IdentityProviderRepresentation receiver = receiverResource.toRepresentation();
            receiver.getConfig().remove(SsfReceiverRegistrationProviderConfig.RESTRICT_TO_LINKED_IDENTITY_PROVIDER);
            receiverResource.update(receiver);
            setClientAttribute(receiverClient, ClientStreamStore.SSF_STREAM_USER_SUBJECT_FORMAT_KEY, null);
            appRealm.admin().users().get(localUserId).remove();
        }
    }

    @Test
    public void testEndLinkedIdpSessionsKeepsSessionsEstablishedOtherwise() {

        IdentityProviderMapperRepresentation mapper = eventMapper(CaepSessionRevoked.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfSessionOptions.SESSION_SCOPE, SsfSessionOptions.SCOPE_LINKED_IDP);
            updateEventMapper(mapper);

            // first session: through the linked identity provider
            loginViaBroker(USER_TWO_SESSIONS);

            // second session: with a local password of the brokered user in the app realm
            CredentialRepresentation localPassword = new CredentialRepresentation();
            localPassword.setType(CredentialRepresentation.PASSWORD);
            localPassword.setValue("local-" + USER_PASSWORD);
            localPassword.setTemporary(false);
            userByUsername(appRealm, USER_TWO_SESSIONS).resetPassword(localPassword);
            Assertions.assertNotNull(oauth.passwordGrantRequest(USER_TWO_SESSIONS, "local-" + USER_PASSWORD).send().getAccessToken(),
                    "the brokered user should be able to sign in to the app realm with the local password");
            Assertions.assertEquals(2, appSessionCount(USER_TWO_SESSIONS));

            idpUser(USER_TWO_SESSIONS).logout();

            // only the session established through the linked identity provider is removed
            Awaitility.await("brokered session of '" + USER_TWO_SESSIONS + "' to be removed by the SSF receiver")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertEquals(1, appSessionCount(USER_TWO_SESSIONS)));
            Awaitility.await("local session of '" + USER_TWO_SESSIONS + "' to be kept")
                    .during(Duration.ofSeconds(2))
                    .atMost(Duration.ofSeconds(4))
                    .pollInterval(Duration.ofMillis(250))
                    .until(() -> appSessionCount(USER_TWO_SESSIONS) == 1);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testMappersAreOrderedByPriority() throws IOException {

        // without priorities the mappers are ordered by name
        Assertions.assertEquals(
                List.of("account-disabled", "account-enabled", "account-purged", "credential-change", "session-revoked"),
                mapperNamesInExecutionOrder());

        IdentityProviderMapperRepresentation last = eventMapper(RiscAccountDisabled.TYPE);
        IdentityProviderMapperRepresentation first = eventMapper(CaepSessionRevoked.TYPE);
        Map<String, String> lastConfig = new HashMap<>(last.getConfig());
        Map<String, String> firstConfig = new HashMap<>(first.getConfig());
        try {
            last.getConfig().put(SsfEventMapper.PRIORITY, "10");
            updateEventMapper(last);
            first.getConfig().put(SsfEventMapper.PRIORITY, "-1");
            updateEventMapper(first);

            Assertions.assertEquals(
                    List.of("session-revoked", "account-enabled", "account-purged", "credential-change", "account-disabled"),
                    mapperNamesInExecutionOrder());
        } finally {
            last.setConfig(lastConfig);
            updateEventMapper(last);
            first.setConfig(firstConfig);
            updateEventMapper(first);
        }
    }

    @Test
    public void testSelectableEventTypesCarryAliasUriAndTransmitterSupport() throws IOException {

        String url = keycloakUrls.getAdmin() + "/realms/" + appRealm.getName()
                + "/ssf/receivers/" + SSF_RECEIVER_ALIAS + "/event-types";
        try (SimpleHttpResponse response = http.doGet(url)
                .auth(adminClient.tokenManager().getAccessTokenString())
                .acceptJson()
                .asResponse()) {
            Assertions.assertEquals(200, response.getStatus());

            Map<String, JsonNode> byEventType = new HashMap<>();
            response.asJson().forEach(entry -> byEventType.put(entry.get("eventType").asText(), entry));

            JsonNode sessionRevoked = byEventType.get(CaepSessionRevoked.TYPE);
            Assertions.assertNotNull(sessionRevoked, "known event types should be selectable: " + byEventType.keySet());
            Assertions.assertEquals("CaepSessionRevoked", sessionRevoked.get("alias").asText());
            // the receiver has a stream, so it is known what the transmitter supports
            Assertions.assertTrue(sessionRevoked.get("supportedByTransmitter").asBoolean());
        }
    }

    @Test
    public void testPurgeLinkedUserActionDeletesBrokeredUser() {

        IdentityProviderMapperRepresentation mapper = eventMapper(RiscAccountPurged.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfEventMapper.ACTION, SsfAccountPurgedMapper.ACTION_DELETE_LINKED_USER);
            mapper.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
            updateEventMapper(mapper);

            loginViaBroker(USER_PURGED);
            String appUserId = userByUsername(appRealm, USER_PURGED).toRepresentation().getId();

            // admin deletes the user in the IdP realm -> RISC account-purged
            idpUser(USER_PURGED).remove();

            Awaitility.await("brokered user '" + USER_PURGED + "' to be deleted in the app realm by the SSF receiver")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertTrue(
                            appRealm.admin().users().searchByUsername(USER_PURGED, true).isEmpty()));

            // the recorded event still refers to the deleted user
            List<EventRepresentation> events = appRealm.admin().getEvents(
                    List.of(SsfReceiverEventTypes.SSF_EVENT_RECEIVED.name()), null, appUserId, null, null, null, null, null);
            Assertions.assertEquals(1, events.size());
            Assertions.assertEquals(PurgeLinkedUserSsfEventAction.ID, events.get(0).getDetails().get("ssf_actions"));

            // the deletion is audited, independent of the mapper recording events
            assertUserChangeRecorded(EventType.USER_DELETED, appUserId, mapper, OIDC_IDP_ALIAS);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testUnlinkUserActionRemovesLinkToIdentityProvider() {

        IdentityProviderMapperRepresentation mapper = eventMapper(RiscAccountPurged.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfEventMapper.ACTION, SsfAccountPurgedMapper.ACTION_UNLINK_USER);
            updateEventMapper(mapper);

            loginViaBroker(USER_UNLINKED);
            UserResource appUser = userByUsername(appRealm, USER_UNLINKED);
            Assertions.assertEquals(List.of(OIDC_IDP_ALIAS),
                    appUser.getFederatedIdentity().stream().map(FederatedIdentityRepresentation::getIdentityProvider).toList());

            // admin deletes the user in the IdP realm -> RISC account-purged
            idpUser(USER_UNLINKED).remove();

            Awaitility.await("brokered user '" + USER_UNLINKED + "' to be unlinked from the identity provider by the SSF receiver")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertTrue(appUser.getFederatedIdentity().isEmpty()));

            assertUserChangeRecorded(EventType.REMOVE_FEDERATED_IDENTITY,
                    appUser.toRepresentation().getId(), mapper, OIDC_IDP_ALIAS);

            // the user itself is kept, the session established through the identity provider is ended
            Assertions.assertEquals(1, appRealm.admin().users().searchByUsername(USER_UNLINKED, true).size());
            awaitNoAppSessions(USER_UNLINKED);
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
        }
    }

    @Test
    public void testPurgeLinkedUserActionNeverDeletesUsersNotLinkedToIdentityProvider() {

        // A local user of the app realm that has the email of a user of the IdP realm, but never
        // signed in through the linked identity provider.
        String localUsername = USER_NOT_BROKERED_PURGED + "-local";
        UserRepresentation localUser = new UserRepresentation();
        localUser.setUsername(localUsername);
        localUser.setEmail(USER_NOT_BROKERED_PURGED + "@local.test");
        localUser.setEmailVerified(true);
        localUser.setFirstName("Mona");
        localUser.setLastName("Local");
        localUser.setEnabled(true);
        String localUserId;
        try (Response response = appRealm.admin().users().create(localUser)) {
            Assertions.assertEquals(201, response.getStatus());
            localUserId = ApiUtil.getCreatedId(response);
        }

        // let the transmitter identify users by email, and the receiver resolve any user of the realm
        ClientResource receiverClient = idpRealm.admin().clients().get(
                idpRealm.admin().clients().findByClientId(APP_CLIENT_ID).get(0).getId());
        setClientAttribute(receiverClient, ClientStreamStore.SSF_STREAM_USER_SUBJECT_FORMAT_KEY, "email");
        var receiverResource = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS);
        IdentityProviderRepresentation receiver = receiverResource.toRepresentation();
        receiver.getConfig().put(SsfReceiverRegistrationProviderConfig.RESTRICT_TO_LINKED_IDENTITY_PROVIDER, "false");
        receiverResource.update(receiver);

        IdentityProviderMapperRepresentation mapper = eventMapper(RiscAccountPurged.TYPE);
        Map<String, String> originalConfig = new HashMap<>(mapper.getConfig());
        try {
            mapper.getConfig().put(SsfEventMapper.ACTION, SsfAccountPurgedMapper.ACTION_DELETE_LINKED_USER);
            mapper.getConfig().put(SsfEventMapper.RECORD_EVENT, "true");
            updateEventMapper(mapper);

            // admin deletes the user in the IdP realm -> RISC account-purged with an email subject
            idpUser(USER_NOT_BROKERED_PURGED).remove();

            // the event was handled for the local user the email resolves to ...
            List<String> recordedType = List.of(SsfReceiverEventTypes.SSF_EVENT_RECEIVED.name());
            Awaitility.await("account-purged event to be handled for the local user")
                    .atMost(REVOCATION_TIMEOUT)
                    .pollInterval(Duration.ofMillis(250))
                    .untilAsserted(() -> Assertions.assertEquals(1, appRealm.admin().getEvents(
                            recordedType, null, localUserId, null, null, null, null, null).size()));

            // ... but that user is not linked to the identity provider and must not be deleted
            Assertions.assertEquals(1, appRealm.admin().users().searchByUsername(localUsername, true).size());
        } finally {
            mapper.setConfig(originalConfig);
            updateEventMapper(mapper);
            receiver = receiverResource.toRepresentation();
            receiver.getConfig().remove(SsfReceiverRegistrationProviderConfig.RESTRICT_TO_LINKED_IDENTITY_PROVIDER);
            receiverResource.update(receiver);
            setClientAttribute(receiverClient, ClientStreamStore.SSF_STREAM_USER_SUBJECT_FORMAT_KEY, null);
            appRealm.admin().users().searchByUsername(localUsername, true)
                    .forEach(user -> appRealm.admin().users().get(user.getId()).remove());
        }
    }

    // --- helpers ---------------------------------------------------------

    protected JsonNode streamSyncStatus() throws IOException {
        String url = keycloakUrls.getAdmin() + "/realms/" + appRealm.getName()
                + "/ssf/receivers/" + SSF_RECEIVER_ALIAS + "/stream/sync-status";
        try (SimpleHttpResponse response = http.doGet(url)
                .auth(adminClient.tokenManager().getAccessTokenString())
                .acceptJson()
                .asResponse()) {
            Assertions.assertEquals(200, response.getStatus());
            return response.asJson();
        }
    }

    /**
     * The names of the SSF event mappers in the order in which the receiver applies them to an event.
     */
    protected List<String> mapperNamesInExecutionOrder() throws IOException {
        List<String> names = new ArrayList<>();
        streamSyncStatus().get("mappers").forEach(mapper -> names.add(mapper.get("name").asText()));
        return names;
    }

    protected JsonNode syncStream() throws IOException {
        String url = keycloakUrls.getAdmin() + "/realms/" + appRealm.getName()
                + "/ssf/receivers/" + SSF_RECEIVER_ALIAS + "/stream/sync";
        try (SimpleHttpResponse response = http.doPost(url)
                .auth(adminClient.tokenManager().getAccessTokenString())
                .json(Map.of())
                .acceptJson()
                .asResponse()) {
            Assertions.assertEquals(200, response.getStatus(), () -> "stream sync should succeed: " + readBody(response));
            return response.asJson();
        }
    }

    protected List<String> textValues(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    protected void setClientAttribute(ClientResource client, String name, String value) {
        ClientRepresentation representation = client.toRepresentation();
        if (value == null) {
            representation.getAttributes().remove(name);
        } else {
            representation.getAttributes().put(name, value);
        }
        client.update(representation);
    }

    protected IdentityProviderMapperRepresentation eventMapper(String eventType) {
        // the initial mapper of an event is of the mapper type of that event
        String mapperType = TYPED_EVENT_MAPPERS.get(eventType);
        return appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).getMappers().stream()
                .filter(mapper -> mapperType.equals(mapper.getIdentityProviderMapper()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("expected an SSF event mapper for " + eventType));
    }

    protected String addIgnoringEventMapper(String name, String eventType, int priority, boolean recordEvent) {
        IdentityProviderMapperRepresentation mapper = new IdentityProviderMapperRepresentation();
        mapper.setName(name);
        mapper.setIdentityProviderAlias(SSF_RECEIVER_ALIAS);
        mapper.setIdentityProviderMapper(SsfCustomEventMapper.PROVIDER_ID);
        mapper.setConfig(new HashMap<>(Map.of(
                SsfEventMapper.EVENT_TYPE, eventType,
                SsfEventMapper.ACTION, IgnoreSsfEventAction.ID,
                SsfEventMapper.PRIORITY, String.valueOf(priority),
                SsfEventMapper.RECORD_EVENT, String.valueOf(recordEvent))));
        try (Response response = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).addMapper(mapper)) {
            Assertions.assertEquals(201, response.getStatus());
            return ApiUtil.getCreatedId(response);
        }
    }

    /**
     * Asserts that a change an SSF event action made to a user was recorded once as an event of the given type.
     */
    protected void assertUserChangeRecorded(EventType eventType, String appUserId,
                                            IdentityProviderMapperRepresentation mapper, String identityProvider) {
        List<EventRepresentation> events = appRealm.admin().getEvents(
                List.of(eventType.name()), null, appUserId, null, null, null, null, null);
        Assertions.assertEquals(1, events.size(), "expected one " + eventType.name() + " event");
        Map<String, String> details = events.get(0).getDetails();
        // the generic event type says what happened, the reason what caused it
        Assertions.assertEquals("ssf_event", details.get(Details.REASON));
        Assertions.assertEquals(mapper.getName(), details.get("ssf_event_mapper"));
        Assertions.assertEquals(SSF_RECEIVER_ALIAS, details.get("ssf_receiver_alias"));
        Assertions.assertNotNull(details.get("ssf_set_jti"));
        Assertions.assertNotNull(details.get("ssf_set_event"));
        Assertions.assertEquals(identityProvider, details.get(Details.IDENTITY_PROVIDER));
    }

    protected void setIdpUserEnabled(String username, boolean enabled) {
        UserResource user = idpUser(username);
        UserRepresentation representation = user.toRepresentation();
        representation.setEnabled(enabled);
        user.update(representation);
    }

    protected void awaitAppUserEnabled(String username, boolean enabled) {
        Awaitility.await("brokered user '" + username + "' to be " + (enabled ? "enabled" : "disabled") + " in the app realm by the SSF receiver")
                .atMost(REVOCATION_TIMEOUT)
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> Assertions.assertEquals(enabled,
                        userByUsername(appRealm, username).toRepresentation().isEnabled()));
    }

    protected void updateEventMapper(IdentityProviderMapperRepresentation mapper) {
        appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).update(mapper.getId(), mapper);
    }

    protected void resetIdpPassword(String username, String password) {
        CredentialRepresentation newPassword = new CredentialRepresentation();
        newPassword.setType(CredentialRepresentation.PASSWORD);
        newPassword.setValue(password);
        newPassword.setTemporary(false);
        idpUser(username).resetPassword(newPassword);
    }

    protected void loginViaBroker(String username) {
        oauth.openLoginForm();
        loginPage.clickSocial(OIDC_IDP_ALIAS);
        Assertions.assertTrue(driver.getCurrentUrl().contains("/realms/" + IDP_REALM_NAME + "/"),
                "expected a redirect to the IdP realm login page but was at: " + driver.getCurrentUrl());
        loginPage.fillLogin(username, USER_PASSWORD);
        loginPage.submit();
        Assertions.assertNotNull(oauth.parseLoginResponse().getCode(),
                "brokered login should complete with an authorization code, but ended at: " + driver.getCurrentUrl());
    }

    protected UserResource idpUser(String username) {
        return userByUsername(idpRealm, username);
    }

    protected UserResource userByUsername(ManagedRealm realm, String username) {
        List<UserRepresentation> users = realm.admin().users().searchByUsername(username, true);
        Assertions.assertEquals(1, users.size(), () -> "expected user '" + username + "' in realm " + realm.getName());
        return realm.admin().users().get(users.get(0).getId());
    }

    protected int appSessionCount(String username) {
        return userByUsername(appRealm, username).getUserSessions().size();
    }

    protected void awaitNoAppSessions(String username) {
        Awaitility.await("sessions of '" + username + "' in the app realm to be removed by the SSF receiver")
                .atMost(REVOCATION_TIMEOUT)
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> Assertions.assertEquals(0, appSessionCount(username)));
    }

    /**
     * Lets the receiver of the app realm create its stream at the transmitter of the IdP realm,
     * unless an earlier test already did.
     */
    protected void ensureStreamCreated() throws IOException {

        IdentityProviderRepresentation receiver = appRealm.admin().identityProviders().get(SSF_RECEIVER_ALIAS).toRepresentation();
        String streamId = receiver.getConfig().get(SsfReceiverRegistrationProviderConfig.STREAM_ID);
        if (streamId != null && !streamId.isBlank()) {
            return;
        }

        String createStreamUrl = keycloakUrls.getAdmin() + "/realms/" + appRealm.getName()
                + "/ssf/receivers/" + SSF_RECEIVER_ALIAS + "/stream";
        try (SimpleHttpResponse response = http.doPost(createStreamUrl)
                .auth(adminClient.tokenManager().getAccessTokenString())
                .json(Map.of())
                .acceptJson()
                .asResponse()) {
            Assertions.assertEquals(201, response.getStatus(),
                    () -> "receiver should be able to create its stream at the transmitter: " + readBody(response));
        }
    }

    protected String readBody(SimpleHttpResponse response) {
        try {
            return response.asString();
        } catch (IOException e) {
            return "<unreadable response body>";
        }
    }

    protected void assignOptionalClientScopes(ManagedRealm realm, String clientId, String... scopeNames) {
        List<ClientRepresentation> matching = realm.admin().clients().findByClientId(clientId);
        Assertions.assertFalse(matching.isEmpty(), () -> "expected client '" + clientId + "' to exist");
        ClientResource clientResource = realm.admin().clients().get(matching.get(0).getId());

        Set<String> alreadyAssigned = clientResource.getOptionalClientScopes().stream()
                .map(ClientScopeRepresentation::getName)
                .collect(Collectors.toSet());

        List<ClientScopeRepresentation> allScopes = realm.admin().clientScopes().findAll();
        for (String scopeName : scopeNames) {
            if (alreadyAssigned.contains(scopeName)) {
                continue;
            }
            ClientScopeRepresentation scope = allScopes.stream()
                    .filter(s -> scopeName.equals(s.getName()))
                    .findFirst()
                    .orElse(null);
            Assertions.assertNotNull(scope, () -> "expected realm scope '" + scopeName + "' to exist");
            clientResource.addOptionalClientScope(scope.getId());
        }
    }

    public static class BrokeredSessionRevocationServerConfig extends DefaultKeycloakServerConfig {
        @Override
        public KeycloakServerConfigBuilder configure(KeycloakServerConfigBuilder config) {
            KeycloakServerConfigBuilder configured = super.configure(config);
            config.features(Profile.Feature.SSF);
            // Async pushes flow through the outbox — the drainer needs to tick well
            // inside REVOCATION_TIMEOUT.
            config.spiOption("ssf-transmitter", "default",
                    DefaultSsfTransmitterProviderFactory.CONFIG_OUTBOX_DRAINER_INTERVAL, "500ms");
            // The receiver's push endpoint is plain http on localhost
            config.spiOption("ssf-transmitter", "default",
                    SsfTransmitterConfig.CONFIG_ALLOW_INSECURE_PUSH_TARGETS, "true");
            return configured;
        }
    }

    public static class IdpRealm implements RealmConfig {

        @Override
        public RealmBuilder configure(RealmBuilder realm) {
            realm.name(IDP_REALM_NAME);
            realm.attribute(Ssf.SSF_TRANSMITTER_ENABLED_KEY, "true");

            realm.eventsEnabled(true);
            realm.adminEventsEnabled(true);
            realm.eventsListeners("jboss-logging", "ssf-events");

            realm.users(
                    user(USER_LOGOUT, "Alice", "Adams"),
                    user(USER_PASSWORD_CHANGE, "Bob", "Brown"),
                    user(USER_DISABLED, "Carol", "Clark"),
                    user(USER_DELETED, "Dave", "Davis"),
                    user(USER_CONDITION, "Erin", "Evans"),
                    user(USER_DISABLED_LOCALLY, "Frank", "Fisher"),
                    user(USER_WORKFLOW, "Grace", "Green"),
                    user(USER_IGNORED, "Heidi", "Hill"),
                    user(USER_NOT_BROKERED, "Ivan", "Ingram"),
                    user(USER_TWO_SESSIONS, "Judy", "Jones"),
                    user(USER_PURGED, "Kate", "King"),
                    user(USER_UNLINKED, "Leo", "Lane"),
                    user(USER_NOT_BROKERED_PURGED, "Mona", "Miller"),
                    user(USER_RECORDED_ONCE, "Nina", "Nolan"),
                    user(USER_REENABLED, "Olga", "Owens"),
                    user(USER_DISABLED_BY_ADMIN, "Paul", "Parker"),
                    user(USER_TWO_IDP_SESSIONS, "Quinn", "Quill"),
                    user(USER_OFFLINE, "Rita", "Reyes")
            );

            realm.clients(
                    ClientBuilder.create(APP_CLIENT_ID)
                            .secret(APP_CLIENT_SECRET)
                            .publicClient(false)
                            // brokered OIDC logins of the app realm
                            .redirectUris(APP_REALM_ISSUER + "/broker/" + OIDC_IDP_ALIAS + "/endpoint")
                            .directAccessGrantsEnabled(false)
                            // SSF receiver client of the app realm
                            .serviceAccountsEnabled(true)
                            .attribute(ClientStreamStore.SSF_ENABLED_KEY, "true")
                            .attribute(ClientStreamStore.SSF_VALID_PUSH_URLS_KEY,
                                    APP_REALM_ISSUER + "/broker/" + SSF_RECEIVER_ALIAS + "/endpoint/*")
                            .attribute(ClientStreamStore.SSF_DEFAULT_SUBJECTS_KEY, "ALL")
                            .attribute(ClientStreamStore.SSF_STREAM_AUDIENCE_KEY, APP_REALM_ISSUER)
            );

            return realm;
        }

        static UserBuilder user(String username, String firstName, String lastName) {
            // complete profile so the first broker login needs no profile review
            return UserBuilder.create(username)
                    .email(username + "@local.test")
                    .emailVerified(true)
                    .firstName(firstName)
                    .lastName(lastName)
                    .enabled(true)
                    .password(USER_PASSWORD);
        }
    }

    public static class AppRealm implements RealmConfig {

        @Override
        public RealmBuilder configure(RealmBuilder realm) {
            realm.name(APP_REALM_NAME);

            // SSF event mappers can record the events they handled as Keycloak events
            realm.eventsEnabled(true);

            String idpOidcBase = IDP_REALM_ISSUER + "/protocol/openid-connect";

            // Brokered login. Deliberately without an issuer in the config: the receiver does not
            // search for an identity provider with a matching issuer, it is linked to this one.
            IdentityProviderRepresentation oidc = new IdentityProviderRepresentation();
            oidc.setAlias(OIDC_IDP_ALIAS);
            oidc.setProviderId(OIDCIdentityProviderFactory.PROVIDER_ID);
            oidc.setEnabled(true);
            oidc.setTrustEmail(true);
            Map<String, String> oidcConfig = new HashMap<>();
            oidcConfig.put("clientId", APP_CLIENT_ID);
            oidcConfig.put("clientSecret", APP_CLIENT_SECRET);
            oidcConfig.put("authorizationUrl", idpOidcBase + "/auth");
            oidcConfig.put("tokenUrl", idpOidcBase + "/token");
            oidcConfig.put("userInfoUrl", idpOidcBase + "/userinfo");
            oidcConfig.put("jwksUrl", idpOidcBase + "/certs");
            oidcConfig.put("useJwksUrl", "true");
            oidcConfig.put("defaultScope", "openid email profile");
            oidcConfig.put(IdentityProviderModel.SYNC_MODE, "IMPORT");
            oidc.setConfig(oidcConfig);

            // SSF receiver for the events of the IdP realm, authenticating at the transmitter
            // with the service account of the same client that is used for the brokered logins.
            // No streamId: the stream is created ad-hoc by the receiver, see ensureStreamCreated().
            IdentityProviderRepresentation ssfReceiver = new IdentityProviderRepresentation();
            ssfReceiver.setAlias(SSF_RECEIVER_ALIAS);
            ssfReceiver.setProviderId(SsfReceiverRegistrationProviderFactory.PROVIDER_ID);
            ssfReceiver.setEnabled(true);
            ssfReceiver.setHideOnLogin(true);
            Map<String, String> ssfConfig = new HashMap<>();
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.DESCRIPTION, "Inbound SSF stream from the IdP realm");
            ssfConfig.put(IdentityProviderModel.ISSUER, IDP_REALM_ISSUER);
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.STREAM_AUDIENCE, APP_REALM_ISSUER);
            // one client at the IdP does both jobs: the receiver authenticates at the transmitter
            // with the token URL, client id and client secret of the linked identity provider
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.TRANSMITTER_AUTH_METHOD,
                    SsfReceiverRegistrationProviderConfig.TransmitterAuthMethod.LINKED_IDENTITY_PROVIDER.name());
            // subjects are resolved through the federated identities of the login identity provider
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.LINKED_IDENTITY_PROVIDER_ALIAS, OIDC_IDP_ALIAS);
            // the events to handle, as aliases or full event type URIs: an SSF event mapper is created for each
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.INITIAL_EVENT_TYPES, String.join(",",
                    "CaepSessionRevoked", "CaepCredentialChange", RiscAccountDisabled.TYPE, RiscAccountPurged.TYPE,
                    RiscAccountEnabled.TYPE));
            ssfConfig.put(SsfReceiverRegistrationProviderConfig.SCOPE,
                    SsfScopes.SCOPE_SSF_READ + " " + SsfScopes.SCOPE_SSF_MANAGE);
            ssfReceiver.setConfig(ssfConfig);

            realm.identityProviders(oidc, ssfReceiver);

            return realm;
        }
    }
}
