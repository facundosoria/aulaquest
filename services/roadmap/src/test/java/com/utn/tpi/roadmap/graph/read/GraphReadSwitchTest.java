package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.resilience.GraphResilienceProperties;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks.PendingMark;
import com.utn.tpi.roadmap.graph.sync.Neo4jGraphCounter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * T-18.6: un roadmap se lee de Neo4j sin copia pendiente, con Neo4j disponible
 * y presente en el grafo; ante cualquier falla se lee de Postgres.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GraphReadSwitch")
class GraphReadSwitchTest {

    @Mock
    private GraphSyncMarks marks;

    @Mock
    private Neo4jGraphCounter counter;

    @Mock
    private GraphAvailability availability;

    private final UUID roadmapId = UUID.randomUUID();

    private GraphReadSwitch readSwitch() {
        return readSwitch(Duration.ofSeconds(1));
    }

    private GraphReadSwitch readSwitch(Duration timeout) {
        return new GraphReadSwitch(marks, counter, availability,
                new GraphResilienceProperties(3, Duration.ofSeconds(30), 1, timeout));
    }

    private GraphReadSwitch turnedOn() {
        when(availability.allowRequest()).thenReturn(true);
        return readSwitch();
    }

    @Nested
    @DisplayName("cuándo se lee de Postgres")
    class FromPostgres {

        @Test
        void withTheCircuitOpenAndWithoutAskingAnything() {
            @SuppressWarnings("unchecked")
            Supplier<String> read = mock(Supplier.class);
            when(availability.allowRequest()).thenReturn(false);

            assertThat(readSwitch().fromNeo4j(roadmapId, read)).isEmpty();

            verifyNoInteractions(counter, read);
        }

        @Test
        void whileTheRoadmapHasACopyPending() {
            when(marks.of(roadmapId)).thenReturn(Optional.of(new PendingMark(roadmapId, Instant.now(), 0, 1)));

            assertThat(readSwitch().fromNeo4j(roadmapId, () -> "neo4j")).isEmpty();

            verifyNoInteractions(counter, availability);
        }

        @Test
        void whenAnEditCommitsWhileTheRoadmapIsBeingRead() {
            @SuppressWarnings("unchecked")
            Supplier<String> read = mock(Supplier.class);
            when(read.get()).thenReturn("neo4j");
            when(marks.of(roadmapId))
                    .thenReturn(Optional.empty())
                    .thenReturn(Optional.of(new PendingMark(roadmapId, Instant.now(), 0, 1)));
            when(counter.isActive(roadmapId)).thenReturn(true);

            assertThat(turnedOn().fromNeo4j(roadmapId, read)).isEmpty();

            InOrder inOrder = inOrder(marks, counter, read);
            inOrder.verify(marks).of(roadmapId);
            inOrder.verify(counter).isActive(roadmapId);
            inOrder.verify(read).get();
            inOrder.verify(marks).of(roadmapId);
            verify(availability).recordSuccess();
        }

        @Test
        void whenTheRoadmapIsNotInNeo4j() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());
            when(counter.isActive(roadmapId)).thenReturn(false);
            @SuppressWarnings("unchecked")
            Supplier<String> read = mock(Supplier.class);

            assertThat(turnedOn().fromNeo4j(roadmapId, read)).isEmpty();

            verify(read, never()).get();
            verify(availability).recordSuccess();
        }

        @Test
        void whenTheReadDoesNotAnswerWithinTheTimeout() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());
            when(counter.isActive(roadmapId)).thenReturn(true);
            when(availability.allowRequest()).thenReturn(true);

            assertThat(readSwitch(Duration.ofMillis(50)).<String>fromNeo4j(roadmapId, () -> {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return "neo4j";
            })).isEmpty();

            verify(availability).recordFailure(any(java.util.concurrent.TimeoutException.class));
        }

        @Test
        void whenTheReadFailsWithoutPassingTheErrorOn() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());
            when(counter.isActive(roadmapId)).thenReturn(true);

            assertThat(turnedOn().<String>fromNeo4j(roadmapId, () -> {
                throw new IllegalStateException("Neo4j no responde");
            })).isEmpty();

            verify(availability).recordFailure(any(IllegalStateException.class));
        }

        @Test
        void whenNeo4jIsDownBeforeReading() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());
            when(counter.isActive(roadmapId)).thenThrow(new IllegalStateException("bolt://neo4j:7687"));

            assertThat(turnedOn().fromNeo4j(roadmapId, () -> "neo4j")).isEmpty();

            verify(availability).recordFailure(any(IllegalStateException.class));
        }
    }

    @Nested
    @DisplayName("cuándo se lee de Neo4j")
    class FromNeo4j {

        @Test
        void withoutCopyPendingAndTheRoadmapInNeo4j() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());
            when(counter.isActive(roadmapId)).thenReturn(true);

            assertThat(turnedOn().fromNeo4j(roadmapId, () -> "neo4j")).contains("neo4j");

            verify(availability).recordSuccess();
        }
    }
}
