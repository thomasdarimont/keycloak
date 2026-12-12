package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;

/**
 * The options shared by the mapper types that end sessions: which sessions of the user are ended,
 * and whether that includes offline sessions.
 */
public final class SsfSessionOptions {

    /**
     * Which sessions of the user are ended, {@link #SCOPE_ALL} or {@link #SCOPE_LINKED_IDP}. If
     * not set, {@link #SCOPE_LINKED_IDP} for receivers that are linked to an identity provider and
     * {@link #SCOPE_ALL} for the others.
     */
    public static final String SESSION_SCOPE = "ssf.sessionScope";

    /**
     * All sessions of the user.
     */
    public static final String SCOPE_ALL = "ALL";

    /**
     * Only the sessions the user established through the identity provider the receiver is linked
     * to. If the event names a session at the transmitter, only those that originate from it.
     */
    public static final String SCOPE_LINKED_IDP = "LINKED_IDP";

    /**
     * Whether the offline sessions of the user are ended as well.
     */
    public static final String INCLUDE_OFFLINE_SESSIONS = "ssf.includeOfflineSessions";

    /**
     * The session identifier a transmitter uses to say that an event refers to all sessions of
     * the user rather than to one of them. Defaults to {@value #DEFAULT_ALL_SESSIONS_MARKER},
     * which is what the Keycloak SSF Transmitter sends.
     */
    public static final String ALL_SESSIONS_MARKER = "ssf.allSessionsMarker";

    public static final String DEFAULT_ALL_SESSIONS_MARKER = "ALL";

    private SsfSessionOptions() {
    }

    public static List<ProviderConfigProperty> configProperties() {
        List<ProviderConfigProperty> properties = new ArrayList<>();

        properties.add(AbstractSsfEventMapper.listProperty(SESSION_SCOPE, "Sessions to end",
                "Which sessions of the user are ended. 'ALL' ends all sessions of the user. "
                        + "'LINKED_IDP' ends only the sessions the user established through the identity provider the receiver is linked to; "
                        + "sessions established in another way, e.g. with a local password, are kept. Requires a linked identity provider.",
                List.of(SCOPE_ALL, SCOPE_LINKED_IDP), SCOPE_ALL));

        ProviderConfigProperty includeOffline = new ProviderConfigProperty();
        includeOffline.setName(INCLUDE_OFFLINE_SESSIONS);
        includeOffline.setLabel("Include offline sessions");
        includeOffline.setHelpText("If enabled, the offline sessions of the user are ended as well, which invalidates its offline tokens. "
                + "Like a logout, ending sessions keeps offline sessions otherwise.");
        includeOffline.setType(ProviderConfigProperty.BOOLEAN_TYPE);
        includeOffline.setDefaultValue("false");
        properties.add(includeOffline);

        return properties;
    }

    public static ProviderConfigProperty allSessionsMarkerProperty() {
        ProviderConfigProperty marker = new ProviderConfigProperty();
        marker.setName(ALL_SESSIONS_MARKER);
        marker.setLabel("All sessions marker");
        marker.setHelpText("The session identifier the transmitter sends when an event refers to all sessions of the user instead of one of them. "
                + "Only relevant for 'LINKED_IDP', where an event that names a session ends just the sessions that originate from it. "
                + "Defaults to ALL, which is what the Keycloak SSF Transmitter sends.");
        marker.setType(ProviderConfigProperty.STRING_TYPE);
        marker.setDefaultValue(DEFAULT_ALL_SESSIONS_MARKER);
        return marker;
    }

    /**
     * The scope configured for the given mapper, or the default for the receiver if none is.
     */
    public static String getSessionScope(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        String scope = AbstractSsfEventMapper.trimToNull(mapper.getConfig().get(SESSION_SCOPE));
        if (scope != null) {
            return scope;
        }
        return context.getLinkedIdentityProviderAlias() != null ? SCOPE_LINKED_IDP : SCOPE_ALL;
    }

    /**
     * The session identifier that stands for all sessions of the user for the given mapper.
     */
    public static String getAllSessionsMarker(IdentityProviderMapperModel mapper) {
        String marker = AbstractSsfEventMapper.trimToNull(mapper.getConfig().get(ALL_SESSIONS_MARKER));
        return marker != null ? marker : DEFAULT_ALL_SESSIONS_MARKER;
    }

    /**
     * The actions that end the sessions of the user as configured for the given mapper.
     */
    public static List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        List<SsfEventAction> actions = new ArrayList<>();
        actions.add(SsfEventActions.get(SCOPE_LINKED_IDP.equals(getSessionScope(mapper, context))
                ? EndLinkedIdpSessionsSsfEventAction.ID : EndSessionsSsfEventAction.ID));
        if (Boolean.parseBoolean(mapper.getConfig().get(INCLUDE_OFFLINE_SESSIONS))) {
            actions.add(SsfEventActions.get(EndOfflineSessionsSsfEventAction.ID));
        }
        return actions;
    }
}
