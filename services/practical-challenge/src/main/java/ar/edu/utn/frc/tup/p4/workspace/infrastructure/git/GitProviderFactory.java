package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves the {@link GitProviderPort} adapter registered for a provider type.
 * Every adapter bean is indexed by its own type at construction time, so
 * adding a provider only requires one new annotated bean and nothing else
 * changes (open/closed).
 */
@Component
public class GitProviderFactory {

    /**
     * Adapters indexed by the provider type they implement.
     */
    private final Map<GitProviderType, GitProviderPort> providers;

    /**
     * Creates the factory from every provider adapter available in the context.
     * @param providerAdapters the provider adapters available in the context
     */
    public GitProviderFactory(List<GitProviderPort> providerAdapters) {
        Map<GitProviderType, GitProviderPort> index = new EnumMap<>(GitProviderType.class);
        for (GitProviderPort provider : providerAdapters) {
            index.put(provider.getProviderType(), provider);
        }
        this.providers = index;
    }

    /**
     * Returns the adapter registered for the given provider type.
     * @param providerType the provider type to resolve
     * @return the registered adapter
     * @throws UnsupportedProviderException when no adapter is registered for that type
     */
    public GitProviderPort getProvider(GitProviderType providerType) {
        GitProviderPort provider = providers.get(providerType);
        if (provider == null) {
            throw new UnsupportedProviderException(
                    "No Git provider adapter is registered for type " + providerType);
        }
        return provider;
    }
}
