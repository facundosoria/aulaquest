package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.Clock;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance tests of the management write paths of Task #9331 over real
 * JSON and the in-memory database: publish with {@code active} and
 * {@code publication_duration_minutes}, the professor edit, both status
 * endpoints, strict input parsing and the fail-closed cohort cutoff.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("Task #9331: publication duration on the management write paths")
class CatalogOfferPublicationDurationAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String MANAGE_URL = "/api/market/courses/" + COURSE_ID + "/catalog/manage";
    private static final String EDIT_URL = MANAGE_URL + "/%d";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final Instant BASE = Instant.parse("2026-10-01T10:00:00Z");
    private static final LocalDateTime BASE_TIME = LocalDateTime.ofInstant(BASE, ZoneOffset.UTC);
    /** End date 2026-10-01: cutoff 2026-10-02T00:00 Buenos Aires = 03:00Z, 1020 minutes after BASE. */
    private static final LocalDate SAME_DAY_END = LocalDate.of(2026, 10, 1);
    private static final String STUB_CUTOFF = "2100-01-01T03:00:00";
    private static final String PUBLISHED = "CATALOG_OFFER_PUBLISHED";
    private static final String REACTIVATED = "CATALOG_OFFER_REACTIVATED";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private Clock clock;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CourseCatalogOfferRepository offers;

    @Autowired
    private OutboxEventRepository outbox;

    private final ObjectMapper mapper = new ObjectMapper();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        at(BASE);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("Publish inactive: consumes nothing, starts no clock and writes no availability notice")
    void publishInactiveConsumesNothing() throws Exception {
        long id = created(publish(shield(",\"active\":false,\"publication_duration_minutes\":60"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active", is(false)))
                .andExpect(jsonPath("$.publication_expires_at", nullValue()))
                .andExpect(jsonPath("$.publication_duration_minutes", is(60)))
                .andExpect(jsonPath("$.publication_remaining_minutes", is(60))));

        CourseCatalogOfferEntity saved = offers.findById(id).orElseThrow();
        assertThat(saved.getActive()).isFalse();
        assertThat(saved.getPublicationActivatedAt()).isNull();
        assertThat(saved.getPublicationRemainingSeconds()).isEqualTo(3600L);
        assertThat(noticeTypes()).doesNotContain(PUBLISHED, REACTIVATED);

        at(BASE.plus(Duration.ofHours(5)));
        mvc.perform(professor(get(MANAGE_URL)))
                .andExpect(jsonPath("$[?(@.id == " + id + ")].publication_remaining_minutes").value(60));
    }

    @Test
    @DisplayName("Publish active: the clock starts at publication and the published notice is written")
    void publishActiveStartsTheClock() throws Exception {
        long id = created(publish(shield(",\"publication_duration_minutes\":60"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active", is(true)))
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T11:00:00")))
                .andExpect(jsonPath("$.publication_remaining_minutes", is(60))));

        assertThat(offers.findById(id).orElseThrow().getPublicationActivatedAt()).isEqualTo(BASE_TIME);
        assertThat(noticeTypes()).containsExactly(PUBLISHED);
    }

    @ParameterizedTest(name = "duration fragment [{0}] runs until the cohort ends")
    @ValueSource(strings = {",\"publication_duration_minutes\":0", ",\"publication_duration_minutes\":null", ""})
    @DisplayName("Publish with duration 0, null or omitted runs until the cohort cutoff")
    void publishWithoutOwnDurationRunsUntilTheCutoff(String fragment) throws Exception {
        publish(shield(fragment))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publication_duration_minutes", nullValue()))
                .andExpect(jsonPath("$.publication_remaining_minutes", nullValue()))
                .andExpect(jsonPath("$.publication_expires_at", is(STUB_CUTOFF)));
    }

    @Test
    @DisplayName("Publish: the maximum duration is the time left until the cohort cutoff; one more minute is rejected")
    void publishMaximumIsTheTimeLeft() throws Exception {
        endsOn(SAME_DAY_END);
        long before = offers.count();

        publish(shield(",\"publication_duration_minutes\":1021"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "validation-error")))
                .andExpect(jsonPath("$.errors[0].field", is("publication_duration_minutes")))
                .andExpect(jsonPath("$.errors[0].params.max", is(1020)));
        assertThat(offers.count()).isEqualTo(before);

        publish(shield(",\"publication_duration_minutes\":1020"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-02T03:00:00")));
    }

    @ParameterizedTest(name = "publish rejects publication_duration_minutes={0}")
    @ValueSource(strings = {"1.5", "1.0", "1e3", "\"12\"", "true", "{}", "[]", "-1", "2147483648"})
    @DisplayName("Publish: strict whole-minute parsing rejects the value with 400 before any write")
    void publishRejectsNonIntegerDurations(String raw) throws Exception {
        long before = offers.count();

        publish(shield(",\"publication_duration_minutes\":" + raw))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "validation-error")))
                .andExpect(jsonPath("$.errors[0].field", is("publicationDurationMinutes")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_OUT_OF_RANGE")))
                .andExpect(jsonPath("$.errors[0].params.min", is(0)));
        assertThat(offers.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "edit rejects publication_duration_minutes={0}")
    @ValueSource(strings = {"1.5", "1.0", "1e3", "\"12\"", "true", "{}", "[]", "-1", "2147483648"})
    @DisplayName("Edit: strict whole-minute parsing rejects the value with 400 and leaves the offer untouched")
    void editRejectsNonIntegerDurations(String raw) throws Exception {
        long id = publishActive(60);

        edit(id, "{\"custom_name\":\"Cambio\",\"publication_duration_minutes\":" + raw + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "validation-error")))
                .andExpect(jsonPath("$.errors[0].field", is("publicationDurationMinutes")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_OUT_OF_RANGE")))
                .andExpect(jsonPath("$.errors[0].params.min", is(0)));
        assertThat(offers.findById(id).orElseThrow().getCustomName()).isEqualTo("Escudo Temporal");
    }

    @ParameterizedTest(name = "publish rejects retired fragment {0}")
    @ValueSource(strings = {"\"publication_ttl_minutes\":60", "\"publication_ttl_minutes\":null",
            "\"publication_expires_at\":\"2026-10-06T12:00:00\"", "\"publication_expires_at\":null"})
    @DisplayName("Publish: the retired inputs are rejected even as null, with no write")
    void publishRejectsRetiredInputs(String fragment) throws Exception {
        long before = offers.count();

        publish(shield("," + fragment))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "validation-error")))
                .andExpect(jsonPath("$.errors[0].field", is(retiredField(fragment))))
                .andExpect(jsonPath("$.errors[0].message", containsString("ya no se admite")));
        assertThat(offers.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "edit rejects retired fragment {0}")
    @ValueSource(strings = {"\"publication_ttl_minutes\":60", "\"publication_ttl_minutes\":null",
            "\"publication_expires_at\":\"2026-10-06T12:00:00\"", "\"publication_expires_at\":null"})
    @DisplayName("Edit: the retired inputs are rejected even as null, with no partial effect")
    void editRejectsRetiredInputs(String fragment) throws Exception {
        long id = publishActive(60);

        edit(id, "{\"custom_name\":\"Cambio\"," + fragment + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "validation-error")))
                .andExpect(jsonPath("$.errors[0].field", is(retiredField(fragment))));
        CourseCatalogOfferEntity offer = offers.findById(id).orElseThrow();
        assertThat(offer.getCustomName()).isEqualTo("Escudo Temporal");
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(BASE_TIME.plusMinutes(60));
    }

    @Test
    @DisplayName("Edit: a quick toggle without the duration key keeps the balance and the stored cutoff")
    void toggleWithoutDurationKeyKeepsBalanceAndCutoff() throws Exception {
        long id = publishActive(60);
        LocalDateTime storedCutoff = offers.findById(id).orElseThrow().getPublicationCohortCutoffAt();
        endsOn(LocalDate.of(2100, 6, 30));
        at(BASE.plus(Duration.ofMinutes(10)));

        edit(id, "{\"custom_name\":\"Escudo Temporal\",\"custom_description\":\"d\",\"coin_price\":250,"
                + "\"active\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)))
                .andExpect(jsonPath("$.publication_remaining_minutes", is(50)));
        at(BASE.plus(Duration.ofMinutes(40)));
        edit(id, "{\"active\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T11:30:00")));

        assertThat(offers.findById(id).orElseThrow().getPublicationCohortCutoffAt()).isEqualTo(storedCutoff);
    }

    @Test
    @DisplayName("Edit: sending the same duration re-snapshots the cohort cutoff and keeps the balance")
    void editWithSameDurationReSnapshotsTheCutoff() throws Exception {
        long id = publishActive(60);
        endsOn(LocalDate.of(2100, 6, 30));
        at(BASE.plus(Duration.ofMinutes(10)));

        edit(id, "{\"custom_name\":\"Nuevo\",\"publication_duration_minutes\":60}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_remaining_minutes", is(50)));

        assertThat(offers.findById(id).orElseThrow().getPublicationCohortCutoffAt())
                .isEqualTo(LocalDateTime.of(2100, 7, 1, 3, 0));
    }

    @Test
    @DisplayName("Edit: a different duration restarts the publication with the new value")
    void durationChangeRestarts() throws Exception {
        long id = publishActive(60);
        at(BASE.plus(Duration.ofMinutes(10)));

        edit(id, "{\"publication_duration_minutes\":120}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_duration_minutes", is(120)))
                .andExpect(jsonPath("$.publication_remaining_minutes", is(120)))
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T12:10:00")));
    }

    @Test
    @DisplayName("Edit: restart_publication restores the full duration; without own duration it is rejected")
    void restartPublication() throws Exception {
        long id = publishActive(60);
        at(BASE.plus(Duration.ofMinutes(10)));
        edit(id, "{\"restart_publication\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_remaining_minutes", is(60)))
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T11:10:00")));

        long unlimited = created(publish(shield("")).andExpect(status().isCreated()));
        edit(unlimited, "{\"restart_publication\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "offer-update-not-allowed")))
                .andExpect(jsonPath("$.errors[0].field", is("restart_publication")));
    }

    @Test
    @DisplayName("An expired offer cannot be revived by PATCH active, duration, restart, the old field, as professor or admin")
    void expiredOfferCannotBeRevived() throws Exception {
        long id = publishActive(30);
        at(BASE.plus(Duration.ofMinutes(31)));

        expectExpired(edit(id, "{\"active\":true}"), "active");
        expectExpired(edit(id, "{\"publication_duration_minutes\":120}"), "publication_duration_minutes");
        expectExpired(edit(id, "{\"restart_publication\":true}"), "restart_publication");
        edit(id, "{\"publication_expires_at\":\"2026-10-09T12:00:00\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("publicationExpiresAt")));
        expectExpired(adminEdit(id, true), "active");

        edit(id, "{\"active\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_expired_at", is("2026-10-01T10:30:00")))
                .andExpect(jsonPath("$.publication_remaining_minutes", is(0)));
        expectExpired(edit(id, "{\"active\":true}"), "active");
    }

    @Test
    @DisplayName("D16: a balance longer than the time left is rejected on PATCH as professor and as admin")
    void reactivationLongerThanTheCohortIsRejected() throws Exception {
        endsOn(LocalDate.of(2026, 10, 2));
        long id = created(publish(shield(",\"active\":false,\"publication_duration_minutes\":1200"))
                .andExpect(status().isCreated()));
        at(Instant.parse("2026-10-02T10:00:00Z"));

        expectD16(edit(id, "{\"active\":true}"));
        expectD16(adminEdit(id, true));
        assertThat(offers.findById(id).orElseThrow().getActive()).isFalse();
        assertThat(noticeTypes()).isEmpty();
    }

    @Test
    @DisplayName("Activation of a paused offer through the edit route continues its balance")
    void statusActivationContinuesTheBalance() throws Exception {
        long id = created(publish(shield(",\"active\":false,\"publication_duration_minutes\":60"))
                .andExpect(status().isCreated()));
        at(BASE.plus(Duration.ofHours(2)));

        edit(id, "{\"active\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(true)))
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T13:00:00")));
        assertThat(noticeTypes()).containsExactly(REACTIVATED);
    }

    @Test
    @DisplayName("Cursos unavailable: publish and edit answer 503 and write nothing")
    void cursosUnavailableFailsClosed() throws Exception {
        long id = publishActive(60);
        long before = offers.count();
        when(courseCohortClient.findCohortEndDate(any())).thenThrow(new CourseServiceUnavailableException());

        publish(shield(",\"publication_duration_minutes\":60")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type", is(ERRORS + "course-service-unavailable")));
        edit(id, "{\"active\":false}").andExpect(status().isServiceUnavailable());
        adminEdit(id, false).andExpect(status().isServiceUnavailable());

        assertThat(offers.count()).isEqualTo(before);
        assertThat(offers.findById(id).orElseThrow().getActive()).isTrue();
    }

    @Test
    @DisplayName("Cohort not active: publish and edit answer 403 course-market-disabled and write nothing")
    void inactiveCohortDisablesWrites() throws Exception {
        long id = publishActive(60);
        long before = offers.count();
        when(courseCohortClient.findCohortEndDate(any())).thenReturn(Optional.empty());

        publish(shield("")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", endsWith("/course-market-disabled")));
        edit(id, "{\"active\":false}").andExpect(status().isForbidden());

        assertThat(offers.count()).isEqualTo(before);
        assertThat(offers.findById(id).orElseThrow().getActive()).isTrue();
    }

    private void expectExpired(ResultActions result, String field) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "offer-update-not-allowed")))
                .andExpect(jsonPath("$.errors[0].field", is(field)))
                .andExpect(jsonPath("$.errors[0].message", containsString("Una oferta vencida no puede reactivarse")));
    }

    private void expectD16(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is(ERRORS + "offer-update-not-allowed")))
                .andExpect(jsonPath("$.errors[0].field", is("active")))
                .andExpect(jsonPath("$.errors[0].message", containsString("No se puede activar «Escudo Temporal»")))
                .andExpect(jsonPath("$.errors[0].message", containsString("Edite la oferta y ajuste la duración")));
    }

    private static String retiredField(String fragment) {
        return fragment.contains("ttl") ? "publicationTtlMinutes" : "publicationExpiresAt";
    }

    private void at(Instant instant) {
        when(clock.instant()).thenReturn(instant);
    }

    private void endsOn(LocalDate endDate) {
        when(courseCohortClient.findCohortEndDate(any())).thenReturn(Optional.of(endDate));
    }

    private long publishActive(int minutes) throws Exception {
        return created(publish(shield(",\"publication_duration_minutes\":" + minutes)).andExpect(status().isCreated()));
    }

    private long created(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private java.util.List<String> noticeTypes() {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_OFFER.equals(row.getAggregateType()))
                .filter(row -> COURSE_ID.equals(row.getMessageKey()))
                .map(OutboxEventEntity::getEventType)
                .toList();
    }

    private ResultActions publish(String body) throws Exception {
        return mvc.perform(professor(post(MANAGE_URL)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions edit(long id, String body) throws Exception {
        return mvc.perform(professor(patch(MANAGE_URL + "/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions adminEdit(long id, boolean active) throws Exception {
        return mvc.perform(patch(String.format(EDIT_URL, id)).header("X-Principal-Type", "user")
                .header("X-User-Id", TestUsers.id("admin-1"))
                .header("X-Organization-Id", TestOrganizations.ORG_A.toString()).header("X-User-Roles", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":" + active + "}"));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder professor(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
        return request.header("X-Principal-Type", "user").header("X-User-Id", TestUsers.id("201")).header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                .header("X-User-Roles", "PROFESSOR");
    }

    private static String shield(String extra) {
        return "{\"template_id\":\"tpl-shield-base\",\"item_type\":\"SHIELD\",\"custom_name\":\"Escudo Temporal\","
                + "\"coin_price\":250,\"total_stock\":10,"
                + "\"configuration\":{\"charges\":2,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}" + extra + "}";
    }
}
