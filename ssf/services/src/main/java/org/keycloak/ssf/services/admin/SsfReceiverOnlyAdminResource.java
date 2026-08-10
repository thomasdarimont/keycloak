package org.keycloak.ssf.services.admin;

import jakarta.ws.rs.Path;

import org.keycloak.models.KeycloakSession;
import org.keycloak.services.resources.admin.fgap.AdminPermissionEvaluator;
import org.keycloak.ssf.receiver.resources.SsfReceiverAdminResource;

/**
 * Minimal SSF admin surface for realms that only act as SSF Receiver, i.e. with the SSF Transmitter disabled.
 * Exposes only the receiver related admin endpoints, the transmitter endpoints stay unavailable (404).
 */
public class SsfReceiverOnlyAdminResource {

    protected final KeycloakSession session;

    protected final AdminPermissionEvaluator auth;

    public SsfReceiverOnlyAdminResource(KeycloakSession session, AdminPermissionEvaluator auth) {
        this.session = session;
        this.auth = auth;
    }

    /**
     * SSF Receiver admin operations, e.g. triggering stream verification for a receiver.
     *
     * The endpoints are available via {@code $KC_ADMIN_URL/admin/realms/{realm}/ssf/receivers}
     */
    @Path("receivers")
    public SsfReceiverAdminResource receivers() {
        return new SsfReceiverAdminResource(session, auth);
    }
}
