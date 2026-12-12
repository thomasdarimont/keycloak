package org.keycloak.ssf.receiver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Describes how the SSF event mappers of a receiver relate to its stream at the transmitter:
 * whether the events the mappers handle are requested by the stream, and whether the
 * transmitter delivers them.
 *
 * <p>This is computed from the stream state persisted in the receiver configuration at the last
 * stream creation, refresh or sync, without calling the transmitter.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SsfReceiverStreamSyncStatus {

    /**
     * State of a mapper, or of one of the event types it handles, with regard to the stream.
     * Ordered from best to worst, so that the state of a mapper is the worst state of its event types.
     */
    public enum State {
        /** The stream requests the event and the transmitter delivers it. */
        DELIVERED,
        /** A stream is configured, but its event sets are not known. Refresh the stream. */
        UNKNOWN,
        /** The stream does not request the event yet. Sync the stream. */
        PENDING_SYNC,
        /** The stream requests the event, but the transmitter does not deliver it. */
        NOT_DELIVERED,
        /** The receiver has no stream. */
        NO_STREAM
    }

    public static class MapperStatus {

        private String name;

        private int priority;

        private State state;

        private Map<String, State> eventTypes = new LinkedHashMap<>();

        private List<String> eventAliases = new ArrayList<>();

        private List<String> actions = new ArrayList<>();

        /**
         * The handled event types in the order of {@link #getEventTypes()}, as alias where the event
         * type has one (e.g. {@code CaepSessionRevoked}) and as full event type URI otherwise.
         */
        public List<String> getEventAliases() {
            return eventAliases;
        }

        public void setEventAliases(List<String> eventAliases) {
            this.eventAliases = eventAliases;
        }

        /**
         * The ids of the actions the mapper executes for an event it handles, in execution order.
         */
        public List<String> getActions() {
            return actions;
        }

        public void setActions(List<String> actions) {
            this.actions = actions;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        /**
         * The priority of the mapper. Mappers are applied to an event by ascending priority.
         */
        public int getPriority() {
            return priority;
        }

        public void setPriority(int priority) {
            this.priority = priority;
        }

        public State getState() {
            return state;
        }

        public void setState(State state) {
            this.state = state;
        }

        /**
         * The state per handled event type, keyed by full event type URI.
         */
        public Map<String, State> getEventTypes() {
            return eventTypes;
        }

        public void setEventTypes(Map<String, State> eventTypes) {
            this.eventTypes = eventTypes;
        }
    }

    private String linkedIdentityProviderAlias;

    private boolean linkedIdentityProviderMissing;

    private String streamId;

    private boolean keycloakManaged;

    private Long lastRefreshedAt;

    private boolean inSync;

    private Set<String> notRequested = new LinkedHashSet<>();

    private Set<String> notDelivered = new LinkedHashSet<>();

    private Set<String> requestedWithoutMapper = new LinkedHashSet<>();

    private Map<String, MapperStatus> mappers = new LinkedHashMap<>();

    /**
     * The alias of the identity provider the receiver is linked to, if any.
     */
    public String getLinkedIdentityProviderAlias() {
        return linkedIdentityProviderAlias;
    }

    public void setLinkedIdentityProviderAlias(String linkedIdentityProviderAlias) {
        this.linkedIdentityProviderAlias = linkedIdentityProviderAlias;
    }

    /**
     * Whether the receiver is linked to an identity provider that does not exist (anymore). In
     * that state the subjects of received events cannot be resolved to users.
     */
    public boolean isLinkedIdentityProviderMissing() {
        return linkedIdentityProviderMissing;
    }

    public void setLinkedIdentityProviderMissing(boolean linkedIdentityProviderMissing) {
        this.linkedIdentityProviderMissing = linkedIdentityProviderMissing;
    }

    public String getStreamId() {
        return streamId;
    }

    public void setStreamId(String streamId) {
        this.streamId = streamId;
    }

    /**
     * Whether the stream was created by Keycloak and can therefore be synced by it.
     */
    public boolean isKeycloakManaged() {
        return keycloakManaged;
    }

    public void setKeycloakManaged(boolean keycloakManaged) {
        this.keycloakManaged = keycloakManaged;
    }

    /**
     * When the persisted stream state was last read from the transmitter, in seconds since the epoch.
     */
    public Long getLastRefreshedAt() {
        return lastRefreshedAt;
    }

    public void setLastRefreshedAt(Long lastRefreshedAt) {
        this.lastRefreshedAt = lastRefreshedAt;
    }

    /**
     * Whether the stream requests exactly the event types handled by the mappers.
     */
    public boolean isInSync() {
        return inSync;
    }

    public void setInSync(boolean inSync) {
        this.inSync = inSync;
    }

    /**
     * Event types handled by a mapper that the stream does not request. Fixed by syncing the stream.
     */
    public Set<String> getNotRequested() {
        return notRequested;
    }

    public void setNotRequested(Set<String> notRequested) {
        this.notRequested = notRequested;
    }

    /**
     * Event types handled by a mapper and requested by the stream that the transmitter does not deliver.
     */
    public Set<String> getNotDelivered() {
        return notDelivered;
    }

    public void setNotDelivered(Set<String> notDelivered) {
        this.notDelivered = notDelivered;
    }

    /**
     * Event types the stream requests although no mapper handles them. Fixed by syncing the stream.
     */
    public Set<String> getRequestedWithoutMapper() {
        return requestedWithoutMapper;
    }

    public void setRequestedWithoutMapper(Set<String> requestedWithoutMapper) {
        this.requestedWithoutMapper = requestedWithoutMapper;
    }

    /**
     * The status per SSF event mapper, keyed by mapper id, in the order in which the mappers are
     * applied to an event.
     */
    public Map<String, MapperStatus> getMappers() {
        return mappers;
    }

    public void setMappers(Map<String, MapperStatus> mappers) {
        this.mappers = mappers;
    }
}
