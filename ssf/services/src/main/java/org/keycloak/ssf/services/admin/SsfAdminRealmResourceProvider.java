package org.keycloak.ssf.services.admin;

import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resources.admin.AdminEventBuilder;
import org.keycloak.services.resources.admin.ext.AdminRealmResourceProvider;
import org.keycloak.services.resources.admin.fgap.AdminPermissionEvaluator;
import org.keycloak.ssf.Ssf;
import org.keycloak.ssf.transmitter.SsfTransmitter;

/**
 * Exposes the {@link SsfAdminResource}.
 */
public class SsfAdminRealmResourceProvider implements AdminRealmResourceProvider {

    @Override
    public Object getResource(KeycloakSession session, RealmModel realm, AdminPermissionEvaluator auth, AdminEventBuilder adminEvent) {
        if (Ssf.isTransmitterEnabled(realm)) {
            return new SsfAdminResource(session, realm, auth, adminEvent, SsfTransmitter.of(session));
        }
        // receiver-only realm: expose just the receiver admin endpoints
        return new SsfReceiverOnlyAdminResource(session, auth);
    }

    @Override
    public void close() {
        // NOOP
    }
}
