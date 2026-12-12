package org.keycloak.ssf.receiver.event.mapper;

import java.util.Comparator;
import java.util.List;

import org.keycloak.broker.provider.IdentityProviderMapper;
import org.keycloak.models.IdentityProviderMapperModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.provider.ProviderFactory;

/**
 * Access to the SSF event mappers of a receiver.
 */
public final class SsfEventMappers {

    private SsfEventMappers() {
    }

    /**
     * @return the {@link SsfEventMapper} implementation of the given mapper, or {@code null} if it is not an SSF event mapper
     */
    public static SsfEventMapper getEventMapper(KeycloakSession session, IdentityProviderMapperModel mapper) {
        ProviderFactory<?> factory = session.getKeycloakSessionFactory()
                .getProviderFactory(IdentityProviderMapper.class, mapper.getIdentityProviderMapper());
        return factory instanceof SsfEventMapper eventMapper ? eventMapper : null;
    }

    /**
     * The SSF event mappers of the given receiver in the order in which they are applied to an
     * event: by ascending {@link SsfEventMapper#getPriority priority}, mappers with the same
     * priority by name.
     */
    public static List<IdentityProviderMapperModel> getInExecutionOrder(KeycloakSession session, String receiverAlias) {
        return session.identityProviders().getMappersByAliasStream(receiverAlias)
                .filter(mapper -> getEventMapper(session, mapper) != null)
                .sorted(Comparator
                        .comparingInt((IdentityProviderMapperModel mapper) -> getEventMapper(session, mapper).getPriority(mapper))
                        .thenComparing(IdentityProviderMapperModel::getName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }
}
