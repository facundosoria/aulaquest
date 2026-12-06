package com.utn.tpi.roadmap.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConcurrentLoadTest {

    @Test
    @DisplayName("cada llamada numerada corre exactamente una vez, aunque haya más hilos que llamadas")
    void everyNumberedCallRunsExactlyOnce() {
        AtomicInteger executions = new AtomicInteger();
        Set<Integer> seen = ConcurrentHashMap.newKeySet();

        long[] nanos = ConcurrentLoad.run(8, 1000, call -> {
            executions.incrementAndGet();
            seen.add(call);
        });
        long[] fewer = ConcurrentLoad.run(8, 3, call -> { });

        assertThat(nanos).hasSize(1000);
        assertThat(executions).hasValue(1000);
        assertThat(seen).containsExactlyInAnyOrderElementsOf(IntStream.range(0, 1000).boxed().toList());
        assertThat(fewer).hasSize(3);
    }

    @Test
    @DisplayName("mide cada llamada: una que duerme 20 ms no mide menos de eso")
    void measuresEachCallWithItsOwnDuration() {
        long[] nanos = ConcurrentLoad.run(2, 4, call -> {
            if (call == 0) {
                sleep(20);
            }
        });

        assertThat(nanos[0]).isGreaterThanOrEqualTo(20_000_000L);
        assertThat(Arrays.stream(nanos).min().orElseThrow()).isNotNegative();
    }

    @Test
    @DisplayName("una llamada que falla corta la corrida con su causa")
    void aFailingCallStopsTheRunWithItsCause() {
        assertThatThrownBy(() -> ConcurrentLoad.run(4, 100, call -> {
            if (call == 50) {
                throw new IllegalArgumentException("falló la 50");
            }
        })).isInstanceOf(IllegalStateException.class).hasRootCauseMessage("falló la 50");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
