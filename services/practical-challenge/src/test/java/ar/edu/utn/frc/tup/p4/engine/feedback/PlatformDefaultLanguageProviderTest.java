package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PlatformDefaultLanguageProviderTest {

    private static final Duration TTL = Duration.ofMinutes(5);
    private static final Duration RETRY = Duration.ofSeconds(30);
    private static final String KEY = "SYS-01";

    private final UUID orgId = UUID.randomUUID();
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final List<Runnable> queued = new ArrayList<>();
    private final OrganizationParameterReader reader = mock(OrganizationParameterReader.class);

    private static ObjectProvider<OrganizationParameterReader> providerOf(OrganizationParameterReader reader) {
        var factory = new DefaultListableBeanFactory();
        if (reader != null) {
            factory.registerSingleton("reader", reader);
        }
        return factory.getBeanProvider(OrganizationParameterReader.class);
    }

    private PlatformDefaultLanguageProvider queuedProvider(OrganizationParameterReader parameters) {
        return new PlatformDefaultLanguageProvider(providerOf(parameters), queued::add, now::get, TTL, RETRY,
                Duration.ofSeconds(1));
    }

    private void runQueued() {
        List<Runnable> pending = new ArrayList<>(queued);
        queued.clear();
        pending.forEach(Runnable::run);
    }

    @Test
    void aColdCacheAnswersSpanishWithoutCallingBackofficeAndFillsInTheBackground() {
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("en-US"));
        var languages = queuedProvider(reader);

        assertThat(languages.languageFor(orgId)).isEqualTo("es");
        verifyNoInteractions(reader);

        runQueued();

        assertThat(languages.languageFor(orgId)).isEqualTo("en");
        assertThat(queued).isEmpty();
        verify(reader, times(1)).getOptionalString(orgId, KEY);
    }

    @Test
    void onlyOneRefreshRunsAtATimeAndAFreshValueIsReusedUntilItsTtlPasses() {
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("pt-BR"));
        var languages = queuedProvider(reader);

        languages.languageFor(orgId);
        languages.languageFor(orgId);
        assertThat(queued).hasSize(1);
        runQueued();

        now.set(now.get().plus(TTL).minusSeconds(1));
        assertThat(languages.languageFor(orgId)).isEqualTo("pt");
        assertThat(queued).isEmpty();

        now.set(now.get().plusSeconds(2));
        assertThat(languages.languageFor(orgId)).isEqualTo("pt");
        assertThat(queued).hasSize(1);
    }

    @Test
    void aFailedOrEmptyReadKeepsTheLastKnownValueAndIsRetriedAfterTheShortPause() {
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("en"));
        var languages = queuedProvider(reader);
        languages.languageFor(orgId);
        runQueued();

        now.set(now.get().plus(TTL).plusSeconds(1));
        when(reader.getOptionalString(orgId, KEY)).thenThrow(new IllegalStateException("backoffice down"));
        assertThat(languages.languageFor(orgId)).isEqualTo("en");
        runQueued();

        now.set(now.get().plus(RETRY).minusSeconds(1));
        assertThat(languages.languageFor(orgId)).isEqualTo("en");
        assertThat(queued).isEmpty();

        doReturn(Optional.of("pt")).when(reader).getOptionalString(orgId, KEY);
        now.set(now.get().plusSeconds(2));
        assertThat(languages.languageFor(orgId)).isEqualTo("en");
        runQueued();
        assertThat(languages.languageFor(orgId)).isEqualTo("pt");
    }

    @Test
    void anUnreadableOrUnsupportedPlatformValueFallsBackToSpanish() {
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("fr"));
        var languages = queuedProvider(reader);

        languages.languageFor(orgId);
        runQueued();

        assertThat(languages.languageFor(orgId)).isEqualTo("es");
    }

    @Test
    void withoutABackofficeClientThePlatformDefaultIsSpanish() {
        var languages = queuedProvider(null);

        languages.languageFor(null);
        runQueued();

        assertThat(languages.languageFor(null)).isEqualTo("es");
        assertThat(queued).isEmpty();
    }

    @Test
    void anOrganizationlessReadHasItsOwnEntry() {
        when(reader.getOptionalString(null, KEY)).thenReturn(Optional.of("en"));
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("pt"));
        var languages = queuedProvider(reader);

        languages.languageFor(null);
        languages.languageFor(orgId);
        runQueued();

        assertThat(languages.languageFor(null)).isEqualTo("en");
        assertThat(languages.languageFor(orgId)).isEqualTo("pt");
    }

    @Test
    void warmFillsTheCacheOutsideTheCallerAndNeverThrows() {
        when(reader.getOptionalString(orgId, KEY)).thenReturn(Optional.of("en"));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            var languages = new PlatformDefaultLanguageProvider(providerOf(reader), executor, now::get, TTL, RETRY,
                    Duration.ofSeconds(5));

            languages.warm(orgId);

            assertThat(languages.languageFor(orgId)).isEqualTo("en");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void warmGivesUpAfterItsShortTimeoutWhenBackofficeHangs() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        when(reader.getOptionalString(orgId, KEY)).thenAnswer(invocation -> {
            release.await(10, TimeUnit.SECONDS);
            return Optional.of("en");
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            var languages = new PlatformDefaultLanguageProvider(providerOf(reader), executor, now::get, TTL, RETRY,
                    Duration.ofMillis(100));

            assertTimeoutPreemptively(Duration.ofSeconds(3), () -> languages.warm(orgId));
            assertThat(languages.languageFor(orgId)).isEqualTo("es");
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void nonPositiveDurationsAreRejectedNamingTheProperty() {
        assertThatThrownBy(() -> new PlatformDefaultLanguageProvider(providerOf(reader), queued::add, now::get,
                Duration.ZERO, RETRY, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("platform-language-ttl");
        assertThatThrownBy(() -> new PlatformDefaultLanguageProvider(providerOf(reader), queued::add, now::get,
                TTL, RETRY, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("platform-language-timeout");
    }
}
