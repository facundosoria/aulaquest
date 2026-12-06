package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionDisabledReason;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@Tag("unit")
class IngestionSourceCatalogTest {

    private static IngestionSourceCatalog catalog(MockEnvironment environment) {
        PracticeChallengeIngestor practice = new PracticeChallengeIngestor(mock(RawEnvelopeIngestor.class),
                false, Set.of(), new SimpleMeterRegistry());
        return new IngestionSourceCatalog(practice, environment);
    }

    private static IngestionSource sourceOf(IngestionSourceCatalog catalog, String team) {
        return catalog.sources().stream().filter(source -> source.sourceTeam().equals(team)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Without properties the catalog lists the six sources: T02 and T03 on, the rest off by flag")
    void sources_defaults_listEverySourceWithItsFlag() {
        // WHEN
        IngestionSourceCatalog catalog = catalog(new MockEnvironment());

        // THEN
        List<String> teams = catalog.sources().stream().map(IngestionSource::sourceTeam).toList();
        assertEquals(List.of("T02", "T03", "T05", "T07", "T08", "T10"), teams);
        assertTrue(sourceOf(catalog, "T02").enabled());
        assertTrue(sourceOf(catalog, "T03").enabled());
        assertEquals(IngestionDisabledReason.FLAG_OFF, sourceOf(catalog, "T05").disabledReason());
        assertEquals(IngestionDisabledReason.FLAG_OFF, sourceOf(catalog, "T07").disabledReason());
        assertEquals(IngestionDisabledReason.FLAG_OFF, sourceOf(catalog, "T08").disabledReason());
        assertEquals(IngestionDisabledReason.FLAG_OFF, sourceOf(catalog, "T10").disabledReason());
        assertEquals("courses.events", sourceOf(catalog, "T02").topic());
        assertEquals("llm-events-consumer", sourceOf(catalog, "T07").consumer());
    }

    @Test
    @DisplayName("A flag turned on enables its source, and the topic follows its property")
    void sources_flagOn_enablesTheSource() {
        // GIVEN
        MockEnvironment environment = new MockEnvironment()
                .withProperty("ingestion.sources.t07.enabled", "true")
                .withProperty("ingestion.sources.t10.enabled", "true")
                .withProperty("ingestion.topics.roadmap-events", "roadmap.events.v2");

        // WHEN
        IngestionSourceCatalog catalog = catalog(environment);

        // THEN
        assertTrue(sourceOf(catalog, "T07").enabled());
        assertNull(sourceOf(catalog, "T07").disabledReason());
        assertEquals("roadmap.events.v2", sourceOf(catalog, "T10").topic());
        assertFalse(sourceOf(catalog, "T08").enabled());
    }

    @Test
    @DisplayName("T05 with its flag on but no agreed type is still disabled, as its ingestor stores nothing")
    void sources_t05WithoutAgreedTypes_isDisabled() {
        // GIVEN
        MockEnvironment environment = new MockEnvironment()
                .withProperty("ingestion.sources.t05.enabled", "true")
                .withProperty("ingestion.sources.t05.event-types", " , ");

        // WHEN
        IngestionSourceCatalog catalog = catalog(environment);

        // THEN
        assertEquals(IngestionDisabledReason.NO_AGREED_EVENT_TYPES, sourceOf(catalog, "T05").disabledReason());
    }

    @Test
    @DisplayName("T05 with its flag on and an agreed type is enabled")
    void sources_t05WithAgreedTypes_isEnabled() {
        // GIVEN
        MockEnvironment environment = new MockEnvironment()
                .withProperty("ingestion.sources.t05.enabled", "true")
                .withProperty("ingestion.sources.t05.event-types", "PRACTICE_GRADED");

        // WHEN / THEN
        assertTrue(sourceOf(catalog(environment), "T05").enabled());
    }

    @Test
    @DisplayName("challenges.events belongs to T05 for a practice producer and to T03 otherwise")
    void sourceOf_challengesTopic_isDecidedByProducer() {
        // GIVEN
        IngestionSourceCatalog catalog = catalog(new MockEnvironment());

        // WHEN / THEN
        assertEquals("T05", catalog.sourceOf("challenges.events", "tema-05-practicos").orElseThrow().sourceTeam());
        assertEquals("T03", catalog.sourceOf("challenges.events", "tema-03-desafios").orElseThrow().sourceTeam());
        assertEquals("T03", catalog.sourceOf("challenges.events", null).orElseThrow().sourceTeam());
        assertEquals("T02", catalog.sourceOf("courses.events", null).orElseThrow().sourceTeam());
    }

    @Test
    @DisplayName("A topic no reporting consumer reads has no source")
    void sourceOf_unknownTopic_isEmpty() {
        // WHEN / THEN
        assertTrue(catalog(new MockEnvironment()).sourceOf("administration.events", null).isEmpty());
    }
}
