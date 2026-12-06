package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialHash;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialObject;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialOwnership;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialSectionContent;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the Kafka contract of the material events: envelope, key and snake_case wire. */
class CourseMaterialDispatcherTest {

    private static final UUID MATERIAL = UUID.randomUUID();

    private static final UUID COHORT = UUID.randomUUID();

    private OutboxEventPublisher publisher;

    private KafkaEventWire wire;

    private CourseMaterialDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        publisher = mock(OutboxEventPublisher.class);
        wire = new KafkaEventWire();
        dispatcher = new CourseMaterialDispatcher(publisher);
    }

    @Test
    void publishesTheMaterialKeyedByCohortWithTheContractEnvelope() {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.published(published());

        EventEnvelope<?> event = sentTo(COHORT.toString());
        assertThat(event.eventType()).isEqualTo("COURSE_MATERIAL_PUBLISHED");
        assertThat(event.eventVersion()).isEqualTo(1);
        assertThat(event.producer()).isEqualTo("tema-02-cursos-matricula");
        assertThat(event.eventId()).isNotNull();
    }

    @Test
    void thePublishedPayloadTravelsInSnakeCase() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.published(published());

        JsonNode json = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString())));

        assertThat(json.has("event_type")).isTrue();
        assertThat(json.has("event_version")).isTrue();
        JsonNode payload = json.get("payload");
        assertThat(payload.get("material_id").asText()).isEqualTo(MATERIAL.toString());
        assertThat(payload.get("source_type").asText()).isEqualTo("FILE");
        assertThat(payload.get("object").get("bucket").asText()).isEqualTo("course-materials");
        assertThat(payload.get("object").get("uri").asText()).isEqualTo("https://read");
        assertThat(payload.get("content_hash").get("algorithm").asText()).isEqualTo("SHA-256");
        assertThat(payload.get("content_hash").get("value").asText()).isEqualTo("b".repeat(64));
        assertThat(payload.get("size_bytes").asLong()).isEqualTo(10);
        assertThat(payload.get("media_type").asText()).isEqualTo("application/pdf");
        assertThat(payload.get("file_name").asText()).isEqualTo("apunte.pdf");
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(COHORT.toString());
        assertThat(payload.get("ownership").get("owner_service").asText()).isEqualTo("courses-service");
        assertThat(payload.get("ownership").has("uploaded_by")).isTrue();
        assertThat(payload.has("published_at")).isTrue();
        assertThat(payload.has("materialId")).isFalse();
        assertThat(payload.has("transcript_url")).isFalse();
    }

    @Test
    void aLinkTravelsWithItsUrlAndWithoutTheFileFields() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.published(new CourseMaterialPublished(MATERIAL, 1, "LINK", null, null, null, null, null,
                "https://example.com/guia", null, COHORT, null, null, "Guia", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Guia", null,
                null, null, null, null, null));

        JsonNode payload = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString()))).get("payload");

        assertThat(payload.get("source_type").asText()).isEqualTo("LINK");
        assertThat(payload.get("url").asText()).isEqualTo("https://example.com/guia");
        assertThat(payload.has("object")).isFalse();
        assertThat(payload.has("content_hash")).isFalse();
        assertThat(payload.has("size_bytes")).isFalse();
        assertThat(payload.has("unit")).isFalse();
        assertThat(payload.has("transcript_url")).isFalse();
    }

    @Test
    void aVideoTravelsWithItsUrlAndTranscriptUrl() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.published(new CourseMaterialPublished(MATERIAL, 1, "VIDEO", null, null, null, null, null,
                "https://youtu.be/video123", "https://example.com/transcript.vtt", COHORT, null, null, "Video", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Video", null,
                null, null, null, null, null));

        JsonNode payload = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString()))).get("payload");

        assertThat(payload.get("source_type").asText()).isEqualTo("VIDEO");
        assertThat(payload.get("url").asText()).isEqualTo("https://youtu.be/video123");
        assertThat(payload.get("transcript_url").asText()).isEqualTo("https://example.com/transcript.vtt");
        assertThat(payload.has("object")).isFalse();
        assertThat(payload.has("content_hash")).isFalse();
        assertThat(payload.has("size_bytes")).isFalse();
    }

    @Test
    void aSectionTravelsWithSectionContentAndHierarchy() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        UUID parentSectionId = UUID.randomUUID();
        dispatcher.published(new CourseMaterialPublished(
                MATERIAL, 2, "SECTION", null, null, null, null, null, null, null,
                COHORT, MATERIAL, "Unidad 1: Arquitectura", "Unidad 1: Arquitectura", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Seccion 1", null,
                parentSectionId, 1, new MaterialSectionContent("HTML", "<p>Teoria</p>"), null, null));

        JsonNode payload = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString()))).get("payload");

        assertThat(payload.get("material_id").asText()).isEqualTo(MATERIAL.toString());
        assertThat(payload.get("source_type").asText()).isEqualTo("SECTION");
        assertThat(payload.get("version").asInt()).isEqualTo(2);
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(COHORT.toString());
        assertThat(payload.get("course_section_id").asText()).isEqualTo(MATERIAL.toString());
        assertThat(payload.get("parent_section_id").asText()).isEqualTo(parentSectionId.toString());
        assertThat(payload.get("unit").asText()).isEqualTo("Unidad 1: Arquitectura");
        assertThat(payload.get("unit_order").asInt()).isEqualTo(1);
        assertThat(payload.get("title").asText()).isEqualTo("Seccion 1");
        assertThat(payload.get("section_content").get("format").asText()).isEqualTo("HTML");
        assertThat(payload.get("section_content").get("text").asText()).isEqualTo("<p>Teoria</p>");
        assertThat(payload.has("object")).isFalse();
        assertThat(payload.has("content_hash")).isFalse();
        assertThat(payload.has("size_bytes")).isFalse();
        assertThat(payload.has("url")).isFalse();
    }

    @Test
    void aVideoWithoutTranscriptUrlOmitsTheField() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.published(new CourseMaterialPublished(MATERIAL, 1, "VIDEO", null, null, null, null, null,
                "https://youtu.be/video123", null, COHORT, null, null, "Video", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Video", null,
                null, null, null, null, null));

        JsonNode payload = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString()))).get("payload");

        assertThat(payload.get("source_type").asText()).isEqualTo("VIDEO");
        assertThat(payload.get("url").asText()).isEqualTo("https://youtu.be/video123");
        assertThat(payload.has("transcript_url")).isFalse();
    }

    @Test
    void aRepositoryUsesTheRepositoryDescriptorAndOmitsFileFields() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.published(new CourseMaterialPublished(MATERIAL, 2, "REPOSITORY", null, null, null, null, null,
                "https://github.com/utn/tp/tree/0123456789abcdef0123456789abcdef01234567", null, COHORT, null,
                null, "Repositorio", "es", new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(),
                "Repositorio", new ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialRepository("GITHUB", "utn",
                "tp", "main", "0123456789abcdef0123456789abcdef01234567", null, null,
                new ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialSelection(
                        List.of("src"), List.of("docs"))),
                null, null, null, null, null));

        JsonNode payload = new ObjectMapper().readTree(wire.serialize(sentTo(COHORT.toString()))).get("payload");

        assertThat(payload.get("source_type").asText()).isEqualTo("REPOSITORY");
        assertThat(payload.get("title").asText()).isEqualTo("Repositorio");
        assertThat(payload.get("repository").get("commit_sha").asText())
                .isEqualTo("0123456789abcdef0123456789abcdef01234567");
        assertThat(payload.get("repository").get("selection").get("includes").get(0).asText())
                .isEqualTo("src");
        assertThat(payload.get("repository").get("selection").get("excludes").get(0).asText())
                .isEqualTo("docs");
        assertThat(payload.has("object")).isFalse();
        assertThat(payload.has("content_hash")).isFalse();
        assertThat(payload.has("file_name")).isFalse();
    }

    @Test
    void publishesTheRetirementKeyedByCohort() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        UUID actor = UUID.randomUUID();

        dispatcher.retired(new CourseMaterialRetired(MATERIAL, 1, COHORT, actor, Instant.now()));

        EventEnvelope<?> event = sentTo(COHORT.toString());
        assertThat(event.eventType()).isEqualTo("COURSE_MATERIAL_RETIRED");
        JsonNode payload = new ObjectMapper().readTree(wire.serialize(event)).get("payload");
        assertThat(payload.get("material_id").asText()).isEqualTo(MATERIAL.toString());
        assertThat(payload.get("version").asInt()).isEqualTo(1);
        assertThat(payload.get("retired_by").asText()).isEqualTo(actor.toString());
        assertThat(payload.has("retired_at")).isTrue();
    }

    @Test
    void aBrokerThatKeepsFailingNeverBreaksTheCaller() {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));

        dispatcher.published(published());

        verify(publisher, times(1))
                .publish(eq(COHORT.toString()), any(EventEnvelope.class));
    }

    @Test
    void aReplacementSendsTheRetirementBeforeTheNewVersion() {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.replaced(new CourseMaterialReplacement(retired(), replacement()));

        ArgumentCaptor<EventEnvelope> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(publisher, times(2)).publish(eq(COHORT.toString()), captor.capture());
        assertThat(captor.getAllValues()).extracting(EventEnvelope::eventType)
                .containsExactly("COURSE_MATERIAL_RETIRED", "COURSE_MATERIAL_PUBLISHED");
    }

    @Test
    void aReplacementDoesNotAnnounceTheNewVersionWhenTheRetirementFails() {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));

        dispatcher.replaced(new CourseMaterialReplacement(retired(), replacement()));

        ArgumentCaptor<EventEnvelope> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(publisher, times(2))
                .publish(eq(COHORT.toString()), captor.capture());
        assertThat(captor.getAllValues()).extracting(EventEnvelope::eventType)
                .containsExactly("COURSE_MATERIAL_RETIRED", "COURSE_MATERIAL_PUBLISHED");
    }

    @Test
    void aReplacementWithoutAPreviousVersionOnlyAnnouncesTheNewOne() {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.replaced(new CourseMaterialReplacement(null, replacement()));

        EventEnvelope<?> event = sentTo(COHORT.toString());
        assertThat(event.eventType()).isEqualTo("COURSE_MATERIAL_PUBLISHED");
    }

    @Test
    void anAvailabilityChangedPayloadIsSentToCoursesEventsKeyedByCohort() throws Exception {
        when(publisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        UUID sectionId = UUID.randomUUID();
        Instant from = Instant.parse("2026-11-08T13:46:00Z");
        Instant until = Instant.parse("2026-11-08T13:55:00Z");
        Instant changedAt = Instant.parse("2026-11-08T13:40:00Z");
        CourseSectionAvailabilityChanged payload = new CourseSectionAvailabilityChanged(
                COHORT, sectionId, from, until, changedAt);

        dispatcher.availabilityChanged(payload);

        EventEnvelope<?> event = sentTo(COHORT.toString());
        assertThat(event.eventType()).isEqualTo("COURSE_SECTION_AVAILABILITY_CHANGED");
        assertThat(event.eventVersion()).isEqualTo(1);
        assertThat(event.payload()).isSameAs(payload);

        JsonNode json = new ObjectMapper().readTree(wire.serialize(event));
        assertThat(json.get("event_type").asText()).isEqualTo("COURSE_SECTION_AVAILABILITY_CHANGED");
        JsonNode jsonPayload = json.get("payload");
        assertThat(jsonPayload.get("course_cohort_id").asText()).isEqualTo(COHORT.toString());
        assertThat(jsonPayload.get("section_id").asText()).isEqualTo(sectionId.toString());
        assertThat(jsonPayload.get("available_from").asText()).isEqualTo("2026-11-08T13:46:00Z");
        assertThat(jsonPayload.get("available_until").asText()).isEqualTo("2026-11-08T13:55:00Z");
        assertThat(jsonPayload.get("changed_at").asText()).isEqualTo("2026-11-08T13:40:00Z");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private EventEnvelope<?> sentTo(String key) {
        ArgumentCaptor<EventEnvelope> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(publisher).publish(eq(key), captor.capture());
        return captor.getValue();
    }

    private static CourseMaterialRetired retired() {
        return new CourseMaterialRetired(MATERIAL, 1, COHORT, UUID.randomUUID(), Instant.now());
    }

    private static CourseMaterialPublished replacement() {
        return new CourseMaterialPublished(MATERIAL, 2, "LINK", null, null, null, null, null,
                "https://example.com/guia", null, COHORT, null, null, "Guia", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Guia", null,
                null, null, null, null, null);
    }

    private static CourseMaterialPublished published() {
        return new CourseMaterialPublished(MATERIAL, 1, "FILE",
                new MaterialObject("course-materials", "cohorts/x/y.pdf", "https://read"),
                new MaterialHash("SHA-256", "b".repeat(64)), 10L, "application/pdf", "apunte.pdf", null, null, COHORT,
                UUID.randomUUID(), "Unidad 1", "Apunte", "es",
                new MaterialOwnership(UUID.randomUUID(), "courses-service"), Instant.now(), "Apunte", null,
                null, null, null, null, null);
    }
}
