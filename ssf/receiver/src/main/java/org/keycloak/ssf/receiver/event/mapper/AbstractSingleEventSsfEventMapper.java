package org.keycloak.ssf.receiver.event.mapper;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;

/**
 * Base class of the mapper types that handle exactly one well-known SSF event. The event is given
 * by the mapper type, so there is nothing to select and nothing to get wrong.
 */
public abstract class AbstractSingleEventSsfEventMapper extends AbstractSsfEventMapper {

    /**
     * The URI of the SSF event type this mapper type handles.
     */
    public abstract String getEventType();

    @Override
    public boolean matches(IdentityProviderMapperModel mapper, SsfEvent event, SsfEventRegistry registry) {
        return getEventType().equals(event.getEventType());
    }

    @Override
    public Set<String> getHandledEventTypes(IdentityProviderMapperModel mapper, SsfEventRegistry registry) {
        return Set.of(getEventType());
    }

    /**
     * Creates the model of a mapper of this type for the given receiver, configured with the
     * defaults of the mapper type.
     *
     * @param linkedToIdentityProvider whether the receiver is linked to an identity provider, in
     *                                 which case sessions are ended for that identity provider only
     */
    public IdentityProviderMapperModel createModel(String receiverAlias, String name, boolean linkedToIdentityProvider) {
        IdentityProviderMapperModel model = new IdentityProviderMapperModel();
        model.setName(name);
        model.setIdentityProviderAlias(receiverAlias);
        model.setIdentityProviderMapper(getId());

        Map<String, String> config = new HashMap<>();
        for (ProviderConfigProperty property : getConfigProperties()) {
            if (property.getDefaultValue() != null) {
                config.put(property.getName(), String.valueOf(property.getDefaultValue()));
            }
        }
        if (linkedToIdentityProvider && config.containsKey(SsfSessionOptions.SESSION_SCOPE)) {
            config.put(SsfSessionOptions.SESSION_SCOPE, SsfSessionOptions.SCOPE_LINKED_IDP);
        }
        model.setConfig(config);
        return model;
    }
}
