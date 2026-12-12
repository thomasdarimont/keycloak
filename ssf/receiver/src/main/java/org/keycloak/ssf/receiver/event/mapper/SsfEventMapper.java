package org.keycloak.ssf.receiver.event.mapper;

import java.util.List;
import java.util.Set;

import org.keycloak.broker.provider.IdentityProviderMapper;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.ssf.event.SsfEvent;
import org.keycloak.ssf.event.SsfEventRegistry;

/**
 * A mapper type that defines what an SSF Receiver does with a received SSF event. SSF event
 * mappers build on the identity provider mapper infrastructure, so they are managed like any
 * other mapper of the {@code ssf-receiver} identity provider.
 *
 * <p>A mapper type decides which events it {@link #matches handles} and which
 * {@link #getActions actions} are executed for them. There is one mapper type per well-known
 * event, each with the options that make sense for that event, and {@link SsfCustomEventMapper}
 * for everything else. New mapper types usually extend {@link AbstractSsfEventMapper}.
 */
public interface SsfEventMapper extends IdentityProviderMapper {

    /**
     * Optional priority of the mapper as integer. When several mappers match an event, their
     * actions are executed by ascending priority. Defaults to {@value #DEFAULT_PRIORITY}.
     */
    String PRIORITY = "ssf.priority";

    int DEFAULT_PRIORITY = 0;

    /**
     * Whether a {@code SSF_EVENT_RECEIVED} Keycloak event is recorded when the mapper handled an event.
     */
    String RECORD_EVENT = "ssf.recordEvent";

    /**
     * For mapper types that let the event be chosen: the SSF event type the mapper applies to, as
     * registry alias (e.g. {@code CaepSessionRevoked}) or full event type URI. Mapper types for a
     * fixed event do not have this setting.
     */
    String EVENT_TYPE = "ssf.eventType";

    /**
     * For mapper types that offer a choice of what to do: the selected action. The possible values
     * depend on the mapper type, e.g. the id of an {@link SsfEventAction} for
     * {@link SsfCustomEventMapper}.
     */
    String ACTION = "ssf.action";

    /**
     * For mapper types that support a condition: optional name of a top-level claim of the event
     * payload the mapper is restricted by.
     */
    String CONDITION_CLAIM = "ssf.conditionClaim";

    /**
     * Regular expression the value of the {@link #CONDITION_CLAIM} must match entirely.
     */
    String CONDITION_PATTERN = "ssf.conditionPattern";

    /**
     * Checks whether the given mapper applies to the given event.
     */
    boolean matches(IdentityProviderMapperModel mapper, SsfEvent event, SsfEventRegistry registry);

    /**
     * The SSF event types the given mapper handles, as full event type URIs. The receiver requests
     * the union of the event types of all its mappers when it creates its stream.
     */
    Set<String> getHandledEventTypes(IdentityProviderMapperModel mapper, SsfEventRegistry registry);

    /**
     * The actions to execute for an event the given mapper matches, in execution order.
     *
     * @return the actions, empty if the configuration of the mapper does not lead to any
     */
    List<SsfEventAction> getActions(IdentityProviderMapperModel mapper, SsfEventActionContext context);

    /**
     * The priority of the given mapper, see {@link #PRIORITY}.
     */
    int getPriority(IdentityProviderMapperModel mapper);

    /**
     * Whether a Keycloak event should be recorded when the given mapper handled an event.
     */
    boolean isRecordEvent(IdentityProviderMapperModel mapper);
}
