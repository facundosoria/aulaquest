package com.utn.socialnotifications.chat.retention.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** The anonymization flag is on only while the anonymizing work runs, on its own thread. */
class AnonymizationContextTest {

    @Test
    void isOffOutsideAnAnonymization() {
        assertThat(AnonymizationContext.isAnonymizationInProgress()).isFalse();
    }

    @Test
    void isOnWhileTheActionRunsAndOffAfterwards() {
        final AtomicBoolean seen = new AtomicBoolean();

        AnonymizationContext.runWithAnonymization(() -> seen.set(AnonymizationContext.isAnonymizationInProgress()));

        assertThat(seen).isTrue();
        assertThat(AnonymizationContext.isAnonymizationInProgress()).isFalse();
    }

    @Test
    void suppliesAValueWhileOn() {
        assertThat(AnonymizationContext.supplyWithAnonymization(AnonymizationContext::isAnonymizationInProgress))
                .isTrue();
        assertThat(AnonymizationContext.isAnonymizationInProgress()).isFalse();
    }

    @Test
    void aFailingActionStillTurnsItOff() {
        assertThrows(IllegalStateException.class, () -> AnonymizationContext.runWithAnonymization(() -> {
            throw new IllegalStateException("boom");
        }));
        assertThrows(IllegalStateException.class, () -> AnonymizationContext.supplyWithAnonymization(() -> {
            throw new IllegalStateException("boom");
        }));

        assertThat(AnonymizationContext.isAnonymizationInProgress()).isFalse();
    }

    @Test
    void anotherThreadDoesNotSeeIt() throws InterruptedException {
        final AtomicBoolean other = new AtomicBoolean(true);

        AnonymizationContext.runWithAnonymization(() -> {
            final Thread thread = new Thread(() -> other.set(AnonymizationContext.isAnonymizationInProgress()));
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(other).isFalse();
    }
}
