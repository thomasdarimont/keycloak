package org.keycloak.ssf.receiver.event;

import java.util.Set;

import org.keycloak.Config;
import org.keycloak.common.Profile;
import org.keycloak.events.EventType;
import org.keycloak.events.EventTypeProviderFactory;
import org.keycloak.provider.EnvironmentDependentProviderFactory;

/**
 * The Keycloak event types contributed by the SSF Receiver.
 */
public class SsfReceiverEventTypes implements EventTypeProviderFactory, EnvironmentDependentProviderFactory {

    public static final String PROVIDER_ID = "ssf-receiver";

    /**
     * An SSF event was received and handled by an SSF event mapper that is configured to record it.
     */
    public static final EventType SSF_EVENT_RECEIVED = new SsfReceiverEventType("SSF_EVENT_RECEIVED");

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public Set<? extends EventType> getEventTypes() {
        return Set.of(SSF_EVENT_RECEIVED);
    }

    @Override
    public boolean isSupported(Config.Scope config) {
        return Profile.isFeatureEnabled(Profile.Feature.SSF);
    }

    private record SsfReceiverEventType(String name) implements EventType {

        @Override
        public boolean isSaveByDefault() {
            // recording is opted into per SSF event mapper already
            return true;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
