package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxAuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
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

/** HTTP-to-H2 acceptance of opening a draft now (audit F1-001 / F1-002). */
@SpringBootTest
@DisplayName("Auction lifecycle: open a draft now (audit F1-001 / F1-002)")
class AuctionOpenNowAcceptanceTest {

    private static final String COURSE_ID = "F1001_OPEN_NOW";
    private static final String OTHER_COURSE_ID = "F1001_OPEN_NOW_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final String TEMPLATE_ID = "f1001-open-now-shield";
    /** Cohort end date 2026-10-31 cuts at 2026-11-01T00:00 Buenos Aires, 03:00 UTC. */
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 19, 12, 0);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);
    private static final int DURATION = 120;

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionNoticeRepository notices;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;
    private Long templateKey;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        templateKey = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .forEach(auction -> {
                    jdbc.update("delete from outbox_events where aggregate_type = ? and aggregate_id in "
                            + "(select id from auction_notices where auction_id = ?)",
                            OutboxAuctionNoticeEventPublisher.AGGREGATE_AUCTION_NOTICE, auction.getId());
                    jdbc.update("delete from auction_notices where auction_id = ?", auction.getId());
                    auctions.delete(auction);
                });
        templates.deleteById(templateKey);
    }

    @Test
    void open_should_moveCompleteDraftToOpen_fromNow_freezeTheSnapshot_andAnnounceIt() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(draft.getId().toString()))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.starts_at").value("2026-10-19T12:00:00"))
                .andExpect(jsonPath("$.ends_at").value("2026-10-19T14:00:00"))
                .andExpect(jsonPath("$.snapshot_frozen").value(true))
                .andExpect(jsonPath("$.version").value(draft.getVersion() + 1));
        AuctionEntity stored = auctions.findById(draft.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.getStartsAt()).isEqualTo(NOW);
        assertThat(stored.getEndsAt()).isEqualTo(NOW.plusMinutes(DURATION));
        assertThat(stored.getScheduledStartAt()).isNull();
        assertThat(stored.isSnapshotFrozen()).isTrue();
        assertThat(notices.findAll()).filteredOn(row -> draft.getId().equals(row.getAuctionId()))
                .singleElement().extracting(row -> row.getEventType()).isEqualTo(AuctionNoticeType.AUCTION_OPENED);
        verify(memberships).requireAuctionStaff(any(), any(), any(), any());
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-2"));
    }

    @Test
    void open_should_acceptAuctionEndingExactlyAtCohortCutoff() throws Exception {
        AuctionEntity fitting = completeDraft(COURSE_ID);
        fitting.setDurationMinutes(minutesUntilCutoff());
        AuctionEntity draft = auctions.saveAndFlush(fitting);

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ends_at").value("2026-11-01T03:00:00"));
    }

    @Test
    void open_should_rejectAuctionEndingAfterCohortCutoff() throws Exception {
        AuctionEntity tooLong = completeDraft(COURSE_ID);
        tooLong.setDurationMinutes(minutesUntilCutoff() + 1);
        AuctionEntity draft = auctions.saveAndFlush(tooLong);

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("duration_minutes"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_ENDS_AFTER_COHORT"));
        assertStillDraft(draft);
    }

    @Test
    void open_should_rejectIncompleteDraft_namingTheMissingField() throws Exception {
        AuctionEntity incomplete = completeDraft(COURSE_ID);
        incomplete.setDurationMinutes(null);
        AuctionEntity draft = auctions.saveAndFlush(incomplete);

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("duration_minutes"));
        assertStillDraft(draft);
        verify(cohorts, never()).findCohortEndDate(any());
    }

    @Test
    void open_should_rejectDraftHoldingTtlBoost_savedBeforeTheGate() throws Exception {
        AuctionEntity ttlDraft = completeDraft(COURSE_ID);
        ttlDraft.setItemSnapshot(AuctionItemSnapshot.builder().templateId("ttl-boost").itemType(ItemType.BOOST_XP)
                .itemName("TTL boost").multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL)
                .durationMinutes(90).build());
        AuctionEntity draft = auctions.saveAndFlush(ttlDraft);

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lot.configuration.boost_mode"));
        assertStillDraft(draft);
    }

    @Test
    void open_should_rejectDraft_whoseBaseTemplateIsNoLongerActive() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));
        BaseTemplateEntity template = templates.findById(templateKey).orElseThrow();
        template.setActive(false);
        templates.saveAndFlush(template);

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lot.template_id"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_TEMPLATE_NOT_FOUND"));
        assertStillDraft(draft);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"SCHEDULED", "OPEN", "CANCELLED"})
    void open_should_conflict_when_notDraft(AuctionStatus current) throws Exception {
        AuctionEntity stored = savedInState(current);

        open(stored.getId(), version(stored.getVersion()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"));
        AuctionEntity after = auctions.findById(stored.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(current);
        assertThat(after.getVersion()).isEqualTo(stored.getVersion());
    }

    @Test
    void open_should_conflict_when_versionIsStale_andKeepTheRow() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        open(draft.getId(), version(draft.getVersion() + 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"));
        assertStillDraft(draft);
    }

    @Test
    void open_should_requireVersion_andRejectUnknownFields() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));

        open(draft.getId(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"));
        open(draft.getId(), "{\"version\":" + draft.getVersion() + ",\"scheduled_start_at\":\"2026-10-25T09:00:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"));
        assertStillDraft(draft);
    }

    @Test
    void open_should_answerNotFound_forAnotherCourse() throws Exception {
        AuctionEntity foreign = auctions.saveAndFlush(completeDraft(OTHER_COURSE_ID));

        open(foreign.getId(), version(foreign.getVersion()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        assertThat(auctions.findById(foreign.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.DRAFT);
    }

    @Test
    void open_should_forbidReadOnlyProfessor_andStudent_andKeepTheRow() throws Exception {
        AuctionEntity draft = auctions.saveAndFlush(completeDraft(COURSE_ID));
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());

        open(draft.getId(), version(draft.getVersion()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        asStudent(draft.getId(), version(draft.getVersion())).andExpect(status().isForbidden());
        assertStillDraft(draft);
    }

    private ResultActions open(UUID id, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + "/open").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions asStudent(UUID id, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + "/open").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String version(Long version) {
        return "{\"version\":" + version + "}";
    }

    private static int minutesUntilCutoff() {
        return (int) Duration.between(NOW, CUTOFF).toMinutes();
    }

    private AuctionEntity savedInState(AuctionStatus target) {
        AuctionEntity auction = completeDraft(COURSE_ID);
        LocalDateTime start = NOW.plusDays(1);
        if (target == AuctionStatus.SCHEDULED) {
            auction.schedule(start);
        } else if (target == AuctionStatus.OPEN) {
            auction.schedule(start);
            auction.transitionTo(AuctionStatus.OPEN);
        } else if (target == AuctionStatus.CANCELLED) {
            auction.transitionTo(AuctionStatus.CANCELLED);
        }
        return auctions.saveAndFlush(auction);
    }

    private void assertStillDraft(AuctionEntity original) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(stored.getStartsAt()).isNull();
        assertThat(stored.getEndsAt()).isNull();
        assertThat(stored.getVersion()).isEqualTo(original.getVersion());
        assertThat(notices.findAll()).noneMatch(row -> original.getId().equals(row.getAuctionId()));
    }

    private static AuctionEntity completeDraft(String courseId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(DURATION);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }
}
