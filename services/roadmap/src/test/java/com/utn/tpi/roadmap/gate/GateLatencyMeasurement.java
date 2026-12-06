package com.utn.tpi.roadmap.gate;

import com.utn.tpi.roadmap.support.ConcurrentLoad;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Profile;
import com.utn.tpi.roadmap.support.LatencyStats;
import com.utn.tpi.roadmap.support.SqlStatementRecorder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Latencia del gate en proceso sobre el roadmap de 150 nodos (T-20.4): con la base H2 en memoria, varios
 * hilos que consultan seis alumnos por los 150 nodos, calentamiento previo y el P95 impreso. Lleva
 * {@code perf} porque depende del reloj: no corre en {@code verify}, sí con {@code -Pperf}.
 */
@Tag("perf")
abstract class GateLatencyMeasurement extends GateRoadmapTest {

    private static final int THREADS = 8;

    private static final int WARMUP_CALLS = 3_000;

    private static final int MEASURED_CALLS = 20_000;

    /** Cota del criterio de HT-20: el P95 del gate no supera 200 ms. */
    private static final double P95_LIMIT_MILLIS = 200.0;

    @Test
    void measuresTheGateP95() {
        List<UUID> nodes = roadmap.allNodeIds();
        Profile[] students = Profile.values();
        int combinations = nodes.size() * students.length;
        ConcurrentLoad.run(THREADS, WARMUP_CALLS, call -> query(call % combinations, nodes, students));

        long started = System.nanoTime();
        long[] nanos = ConcurrentLoad.run(THREADS, MEASURED_CALLS, call -> query(call % combinations, nodes, students));
        double seconds = (System.nanoTime() - started) / 1e9;

        LatencyStats.Summary summary = LatencyStats.summarize(nanos);
        System.out.printf("[T-20.4] cache=ON motor=H2 hilos=%d nodos=%d %s (%.0f consultas/s)%n",
                THREADS, nodes.size(), summary.line(), MEASURED_CALLS / seconds);
        List<String> statements = SqlStatementRecorder.capture(() -> {
            for (int combination = 0; combination < combinations; combination++) {
                query(combination, nodes, students);
            }
        });
        System.out.printf("[T-20.4] cache=ON sentencias por consulta=%.1f (de reglas: %.1f)%n",
                statements.size() / (double) combinations,
                statements.stream().filter(SqlStatementRecorder::readsRules).count() / (double) combinations);
        assertThat(summary.p95()).isLessThan(P95_LIMIT_MILLIS);
    }

    private void query(int combination, List<UUID> nodes, Profile[] students) {
        gate(students[combination % students.length], nodes.get(combination / students.length));
    }
}
