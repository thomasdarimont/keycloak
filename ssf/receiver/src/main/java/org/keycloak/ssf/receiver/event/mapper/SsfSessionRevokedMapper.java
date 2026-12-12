package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.List;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.caep.CaepSessionRevoked;

/**
 * Ends sessions of the user when the transmitter reports with a CAEP session-revoked event that a session of the user was revoked.
 */
public class SsfSessionRevokedMapper extends AbstractSingleEventSsfEventMapper {

    public static final String PROVIDER_ID = "ssf-session-revoked-mapper";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        CONFIG_PROPERTIES.addAll(SsfSessionOptions.configProperties());
        CONFIG_PROPERTIES.add(SsfSessionOptions.allSessionsMarkerProperty());
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getEventType() {
        return CaepSessionRevoked.TYPE;
    }

    @Override
    public String getDisplayType() {
        return "Session Revoked";
    }

    @Override
    public String getHelpText() {
        return "Ends sessions of the user when the transmitter reports with a CAEP session-revoked event that a session of the user was revoked.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        return SsfSessionOptions.getActions(mapper, context);
    }
}
