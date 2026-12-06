package ar.edu.utn.frc.tup.p4.sql.engine;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Settings and collaborators for tests: the defaults of {@code app.sql} with the feature on.
 */
public final class SqlTestProperties {

    private SqlTestProperties() {
    }

    /**
     * The defaults, enabled.
     * @return the settings
     */
    public static SqlProperties enabled() {
        return withTimeout(3000);
    }

    /**
     * The defaults, enabled, with their own execution timeout.
     * @param timeoutMs the timeout in milliseconds
     * @return the settings
     */
    public static SqlProperties withTimeout(long timeoutMs) {
        return new SqlProperties(true, 4, 16, 5000, timeoutMs, 10_000, 300, 512, 200, 1000, 20_000, 1000, 30, 8,
                2);
    }

    /**
     * A provider that hands out a fresh in-memory meter registry.
     * @return the provider
     */
    @SuppressWarnings("unchecked")
    public static ObjectProvider<MeterRegistry> noRegistry() {
        ObjectProvider<MeterRegistry> provider = Mockito.mock(ObjectProvider.class);
        Mockito.when(provider.getIfAvailable(ArgumentMatchers.any())).thenAnswer(call -> new SimpleMeterRegistry());
        return provider;
    }
}
