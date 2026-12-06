package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrationOutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deactivating a cohort leaves COURSE_COHORT_DEACTIVATED in the outbox, in the
 * same transaction, with the cohort's organization and the snake_case wire.
 */
@SpringBootTest
class CourseCohortDeactivatedEventTest {

    private static final String EVENT_TYPE = "COURSE_COHORT_DEACTIVATED";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository baseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private IntegrationOutboxEventRepository outboxEventRepository;

    @MockitoBean
    private KafkaEventPublisher kafkaEventPublisher;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockMvc mockMvc;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort draft = new CourseCohort(base, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 12, 1));
        draft.setStatus(CohortStatus.ACTIVE);
        cohort = cohortRepository.save(draft);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        outboxEventRepository.deleteAll();
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private static MockHttpServletRequestBuilder deactivateAs(UUID userId, String role, UUID cohortId) {
        return patch("/api/course/course-cohorts/" + cohortId + "/deactivate")
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role)
                .header("X-Organization-Id", TestOrganization.ID.toString());
    }

    private List<IntegrationOutboxEvent> deactivatedEvents() {
        return outboxEventRepository.findAll().stream()
                .filter(event -> event.getPayload().contains(EVENT_TYPE))
                .toList();
    }

    @Test
    void deactivatingACohortEnqueuesTheEventWithItsOrganization() throws Exception {
        UUID gestorId = UUID.randomUUID();

        mockMvc.perform(deactivateAs(gestorId, "GESTOR", cohort.getId()))
                .andExpect(status().isNoContent());

        List<IntegrationOutboxEvent> events = deactivatedEvents();
        assertThat(events).hasSize(1);
        IntegrationOutboxEvent row = events.getFirst();
        assertThat(row.getTopic()).isEqualTo("courses.events");
        assertThat(row.getMessageKey()).isEqualTo(cohort.getId().toString());

        JsonNode envelope = objectMapper.readTree(row.getPayload());
        assertThat(envelope.get("event_type").asText()).isEqualTo(EVENT_TYPE);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("tema-02-cursos-matricula");
        assertThat(envelope.get("organization_id").asText()).isEqualTo(TestOrganization.ID.toString());

        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(cohort.getId().toString());
        assertThat(payload.get("course_base_id").asText()).isEqualTo(cohort.getCourseBase().getId().toString());
        assertThat(payload.get("actor_id").asText()).isEqualTo(gestorId.toString());
        assertThat(payload.get("deactivated_at").asText()).matches("\\d{4}-\\d{2}-\\d{2}T.*Z");

        assertThat(row.getHeadersJson()).contains("organization_id");
        assertThat(cohortRepository.findUnscopedById(cohort.getId()).orElseThrow().isActive()).isFalse();
    }

    @Test
    void aRejectedDeactivationEnqueuesNothing() throws Exception {
        mockMvc.perform(deactivateAs(UUID.randomUUID(), "PROFESSOR", cohort.getId()))
                .andExpect(status().isForbidden());

        assertThat(deactivatedEvents()).isEmpty();
        assertThat(cohortRepository.findUnscopedById(cohort.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void deactivatingTwiceEnqueuesOnlyOneEvent() throws Exception {
        UUID gestorId = UUID.randomUUID();
        mockMvc.perform(deactivateAs(gestorId, "GESTOR", cohort.getId()))
                .andExpect(status().isNoContent());

        mockMvc.perform(deactivateAs(gestorId, "GESTOR", cohort.getId()))
                .andExpect(status().isNotFound());

        assertThat(deactivatedEvents()).hasSize(1);
    }
}
