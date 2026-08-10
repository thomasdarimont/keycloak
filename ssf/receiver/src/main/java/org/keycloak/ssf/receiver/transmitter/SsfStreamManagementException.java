package org.keycloak.ssf.receiver.transmitter;

import org.keycloak.ssf.SsfException;

/**
 * Signals a failed Stream Management API call to a remote SSF Transmitter, carrying the HTTP status
 * returned by the transmitter, or {@code -1} for transport-level failures.
 */
public class SsfStreamManagementException extends SsfException {

    private final int statusCode;

    public SsfStreamManagementException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public SsfStreamManagementException(String message, Throwable cause) {
        super(message, cause);
        this.statusCode = -1;
    }

    public int getStatusCode() {
        return statusCode;
    }
}
