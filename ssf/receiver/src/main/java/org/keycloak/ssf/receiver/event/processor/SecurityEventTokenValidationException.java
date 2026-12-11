package org.keycloak.ssf.receiver.event.processor;

import org.keycloak.ssf.SsfException;

/**
 * Signals that the claims of a parsed Security Event Token failed validation against the receiver
 * configuration, e.g. an unexpected issuer or audience.
 * <p>
 * Deliberately transport-agnostic: delivery endpoints translate this into their protocol-specific
 * failure shape, e.g. an RFC 8935 §2.3 failure response for push delivery, or per-SET error acks
 * for a future RFC 8936 poll delivery.
 */
public class SecurityEventTokenValidationException extends SsfException {

    public static final String ERROR_INVALID_ISSUER = "invalid_issuer";

    public static final String ERROR_INVALID_AUDIENCE = "invalid_audience";

    private final String errorCode;

    public SecurityEventTokenValidationException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public SecurityEventTokenValidationException(String errorCode, String message) {
        this(errorCode, message, null);
    }

    public String getErrorCode() {
        return errorCode;
    }
}
