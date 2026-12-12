package org.keycloak.ssf.receiver.event.mapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.keycloak.models.Constants;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;
import org.keycloak.ssf.event.caep.CaepCredentialChange;
import org.keycloak.util.JsonSerialization;

/**
 * Ends sessions of the user when the transmitter reports with a CAEP credential-change event that a credential of the user changed.
 */
public class SsfCredentialChangeMapper extends AbstractSingleEventSsfEventMapper {

    public static final String PROVIDER_ID = "ssf-credential-change-mapper";

    /**
     * Optional list of credential types the mapper is limited to, separated by {@value Constants#CFG_DELIMITER}.
     */
    public static final String CREDENTIAL_TYPES = "ssf.credentialTypes";

    protected static final List<ProviderConfigProperty> CONFIG_PROPERTIES = new ArrayList<>();

    static {
        ProviderConfigProperty credentialTypes = new ProviderConfigProperty();
        credentialTypes.setName(CREDENTIAL_TYPES);
        credentialTypes.setLabel("Credential types");
        credentialTypes.setHelpText("Optional. Limits the mapper to changes of these credential types, as sent in the credential_type claim of the event, "
                + "e.g. password or fido2-roaming. Changes of all credential types are handled if empty.");
        credentialTypes.setType(ProviderConfigProperty.MULTIVALUED_STRING_TYPE);
        CONFIG_PROPERTIES.add(credentialTypes);
        CONFIG_PROPERTIES.addAll(SsfSessionOptions.configProperties());
        CONFIG_PROPERTIES.add(priorityProperty());
        CONFIG_PROPERTIES.add(recordEventProperty());
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getEventType() {
        return CaepCredentialChange.TYPE;
    }

    @Override
    public String getDisplayType() {
        return "Credential Change";
    }

    @Override
    public String getHelpText() {
        return "Ends sessions of the user when the transmitter reports with a CAEP credential-change event that a credential of the user changed.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return CONFIG_PROPERTIES;
    }

    @Override
    public boolean matches(IdentityProviderMapperModel mapper, SsfEvent event, SsfEventRegistry registry) {
        if (!super.matches(mapper, event, registry)) {
            return false;
        }

        Set<String> credentialTypes = getCredentialTypes(mapper);
        if (credentialTypes.isEmpty()) {
            return true;
        }

        Object credentialType = JsonSerialization.mapper.convertValue(event, Map.class).get("credential_type");
        return credentialType instanceof String value && credentialTypes.contains(value);
    }

    protected Set<String> getCredentialTypes(IdentityProviderMapperModel mapper) {
        String configured = trimToNull(mapper.getConfig().get(CREDENTIAL_TYPES));
        if (configured == null) {
            return Set.of();
        }
        return Arrays.stream(Constants.CFG_DELIMITER_PATTERN.split(configured))
                .map(AbstractSsfEventMapper::trimToNull)
                .filter(value -> value != null)
                .collect(Collectors.toSet());
    }

    @Override
    public List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context) {
        return SsfSessionOptions.getActions(mapper, context);
    }
}
