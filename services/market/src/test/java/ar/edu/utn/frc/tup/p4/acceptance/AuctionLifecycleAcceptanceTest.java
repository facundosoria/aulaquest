package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of draft scheduling and cancellation (US-8394 T02, Task-8409). */
@SpringBootTest
@DisplayName("Auction lifecycle: schedule and cancel (US-8394 T02)")
class AuctionLifecycleAcceptanceTest {

    private static final String COURSE_ID = "T8409_LIFECYCLE";
    private static final String OTHER_COURSE_ID = "T8409_LIFECYCLE_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final String SHIELD = "t8409-lifecycle-shield";
    /** Cohort end date 2026-10-31 cuts at 2026-11-01T00:00 Buenos Aires, 03:00 UTC. */
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 19, 12, 0);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
    }

    @Test
    void schedule_should_moveCompleteDraftToScheduled_andPersistIt() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), body(START, draft.getVersion()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(draft.getId().toString()))
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.scheduled_start_at").value("2026-10-25T09:00:00"))
                .andExpect(jsonPath("$.version").value(draft.getVersion() + 1));
        AuctionEntity stored = auctions.findById(draft.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
        assertThat(stored.getScheduledStartAt()).isEqualTo(START);
        assertThat(stored.getVersion()).isEqualTo(draft.getVersion() + 1);
        assertThat(stored.getStartsAt()).isNull();
        verify(memberships).requireAuctionStaff(any(), any(), any(), any());
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-2"));
    }

    @Test
    void schedule_should_rejectIncompleteDraft_namingTheMissingField() throws Exception {
        AuctionEntity incomplete = completeDraft(COURSE_ID);
        incomplete.setDurationMinutes(null);
        AuctionEntity draft = auctions.saveAndFlush(incomplete);

        schedule(draft.getId(), body(START, draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("duration_minutes"));
        assertStillDraft(draft);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/schedule", "/open"})
    void scheduleAndOpen_should_rejectADraftWithAnInvalidRebidFlag(String action) throws Exception {
        AuctionEntity invalid = completeDraft(COURSE_ID);
        invalid.setMode(AuctionMode.VISIBLE);
        invalid.setAllowRebidAfterWithdrawal(true);
        AuctionEntity draft = auctions.saveAndFlush(invalid);

        perform(draft.getId(), action, "/schedule".equals(action) ? body(START, draft.getVersion())
                : "{\"version\":" + draft.getVersion() + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("allow_rebid_after_withdrawal"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_rejectDraftHoldingTtlBoost_savedBeforeTheGate() throws Exception {
        AuctionEntity ttlDraft = completeDraft(COURSE_ID);
        ttlDraft.setItemSnapshot(AuctionItemSnapshot.builder().templateId("ttl-boost").itemType(ItemType.BOOST_XP)
                .itemName("TTL boost").multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL)
                .durationMinutes(90).build());
        AuctionEntity draft = auctions.saveAndFlush(ttlDraft);

        schedule(draft.getId(), body(START, draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("lot.configuration.boost_mode"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
        assertStillDraft(draft);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-19T11:00:00", "2026-10-19T12:00:00"})
    void schedule_should_rejectPastOrCurrentStart(String start) throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), body(LocalDateTime.parse(start), draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_START_NOT_IN_FUTURE"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_rejectAuctionEndingAfterCohortCutoff() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), body(CUTOFF.minusMinutes(119), draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_ENDS_AFTER_COHORT"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_acceptAuctionEndingExactlyAtCohortCutoff() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), body(CUTOFF.minusMinutes(120), draft.getVersion()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.scheduled_start_at").value("2026-11-01T01:00:00"));
        assertThat(auctions.findById(draft.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"SCHEDULED", "OPEN", "CANCELLED"})
    void schedule_should_conflict_when_notDraft(AuctionStatus current) throws Exception {
        AuctionEntity stored = savedInState(current);

        schedule(stored.getId(), body(START, stored.getVersion()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"));
        AuctionEntity after = auctions.findById(stored.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(current);
        assertThat(after.getVersion()).isEqualTo(stored.getVersion());
    }

    @Test
    void schedule_should_conflict_when_versionIsStale_andKeepTheRow() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), body(START, draft.getVersion() + 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_requireAnIntegerVersion() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), "{\"scheduled_start_at\":\"2026-10-25T09:00:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
        schedule(draft.getId(), "{\"scheduled_start_at\":\"2026-10-25T09:00:00\",\"version\":\"0\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_FORMAT"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_requireAValidStart() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), "{\"version\":" + draft.getVersion() + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
        schedule(draft.getId(), "{\"scheduled_start_at\":\"tomorrow\",\"version\":" + draft.getVersion() + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_FORMAT"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_rejectUnknownField() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        schedule(draft.getId(), "{\"scheduled_start_at\":\"2026-10-25T09:00:00\",\"version\":"
                + draft.getVersion() + ",\"surprise\":1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("surprise"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_answerNotFound_forAnotherCourse() throws Exception {
        AuctionEntity foreign = auctions.saveAndFlush(completeDraft(OTHER_COURSE_ID));

        schedule(foreign.getId(), body(START, foreign.getVersion()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        assertThat(auctions.findById(foreign.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.DRAFT);
    }

    @Test
    void schedule_should_forbidReadOnlyProfessor_andKeepTheRow() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());

        schedule(draft.getId(), body(START, draft.getVersion()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        assertStillDraft(draft);
    }

    @Test
    void schedule_should_forbidStudent_beforeLookingTheAuctionUp() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        asStudent(draft.getId(), "/schedule", body(START, draft.getVersion()))
                .andExpect(status().isForbidden());
        assertStillDraft(draft);
        verify(market, never()).requireEnabled(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
    void cancel_should_moveToCancelled_keepingTheRow(AuctionStatus current) throws Exception {
        AuctionEntity stored = savedInState(current);

        cancel(stored.getId(), "{\"version\":" + stored.getVersion() + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(stored.getId().toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.version").value(stored.getVersion() + 1));
        AuctionEntity after = auctions.findById(stored.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(after.getVersion()).isEqualTo(stored.getVersion() + 1);
        assertThat(after.getScheduledStartAt()).isEqualTo(stored.getScheduledStartAt());
        assertThat(after.getItemSnapshot().getTemplateId()).isEqualTo(SHIELD);
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-2"));
    }

    @Test
    void cancel_should_conflict_when_alreadyCancelled() throws Exception {
        AuctionStatus current = AuctionStatus.CANCELLED;
        AuctionEntity stored = savedInState(current);

        cancel(stored.getId(), "{\"version\":" + stored.getVersion() + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"));
        AuctionEntity after = auctions.findById(stored.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(current);
        assertThat(after.getVersion()).isEqualTo(stored.getVersion());
    }

    @Test
    void cancel_should_conflict_when_versionIsStale_andKeepTheRow() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        cancel(draft.getId(), "{\"version\":" + (draft.getVersion() + 1) + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"));
        assertStillDraft(draft);
    }

    @Test
    void cancel_should_requireVersion_andRejectUnknownFields() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        cancel(draft.getId(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"));
        cancel(draft.getId(), "{\"version\":" + draft.getVersion() + ",\"scheduled_start_at\":\"2026-10-25T09:00:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"));
        assertStillDraft(draft);
    }

    @Test
    void cancel_should_answerNotFound_forAnotherCourse() throws Exception {
        AuctionEntity foreign = auctions.saveAndFlush(completeDraft(OTHER_COURSE_ID));

        cancel(foreign.getId(), "{\"version\":" + foreign.getVersion() + "}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        assertThat(auctions.findById(foreign.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.DRAFT);
    }

    @Test
    void cancel_should_forbidReadOnlyProfessor_andStudent() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());

        cancel(draft.getId(), "{\"version\":" + draft.getVersion() + "}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        asStudent(draft.getId(), "/cancel", "{\"version\":0}").andExpect(status().isForbidden());
        assertStillDraft(draft);
    }

    private ResultActions schedule(UUID id, String body) throws Exception {
        return perform(id, "/schedule", body);
    }

    private ResultActions cancel(UUID id, String body) throws Exception {
        return perform(id, "/cancel", body);
    }

    private ResultActions perform(UUID id, String action, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + action).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions asStudent(UUID id, String action, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + action).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String body(LocalDateTime start, Long version) {
        return "{\"scheduled_start_at\":\"" + start + "\",\"version\":" + version + "}";
    }

    private AuctionEntity savedInState(AuctionStatus target) {
        AuctionEntity auction = completeDraft(COURSE_ID);
        if (target == AuctionStatus.SCHEDULED) {
            auction.schedule(START);
        } else if (target == AuctionStatus.OPEN) {
            auction.schedule(START);
            auction.transitionTo(AuctionStatus.OPEN);
        } else if (target == AuctionStatus.CANCELLED) {
            auction.transitionTo(AuctionStatus.CANCELLED);
        }
        return auctions.saveAndFlush(auction);
    }

    private void assertStillDraft(AuctionEntity original) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(stored.getScheduledStartAt()).isNull();
        assertThat(stored.getVersion()).isEqualTo(original.getVersion());
    }

    private static AuctionEntity completeDraft(String courseId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(SHIELD).itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }
}
