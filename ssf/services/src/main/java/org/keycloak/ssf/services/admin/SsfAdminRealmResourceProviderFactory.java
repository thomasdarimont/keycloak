package org.keycloak.ssf.services.admin;

import org.keycloak.Config;
import org.keycloak.common.Profile;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.provider.EnvironmentDependentProviderFactory;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProvider;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProviderFactory;

/**
 * Exposes the {@link SsfAdminResource}
 */
public class SsfAdminRealmResourceProviderFactory implements AdminRealmResourceProviderFactory, EnvironmentDependentProviderFactory {

    /**
     * The SSF endpoints are available under {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf}.
     *
     * @return
     */
    @Override
    public String getId() {
        return "ssf";
    }

    @Override
    public AdminRealmResourceProvider create(KeycloakSession session) {
        // Deliberately no per-realm gating here: probing realm state on every admin request
        // would be too costly. SsfAdminRealmResourceProvider#getResource exposes the full SSF
        // admin surface only for transmitter-enabled realms and falls back to the receiver-only
        // surface otherwise, where unknown receiver aliases yield a 404.
        return new SsfAdminRealmResourceProvider();
    }

    @Override
    public void init(Config.Scope config) {
        // NOOP
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // NOOP
    }

    @Override
    public void close() {
        // NOOP
    }

    public boolean isSupported(Config.Scope config) {
        return Profile.isFeatureEnabled(Profile.Feature.SSF);
    }
}
