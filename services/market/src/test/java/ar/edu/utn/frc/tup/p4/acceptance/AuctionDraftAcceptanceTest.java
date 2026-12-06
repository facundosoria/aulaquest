package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of draft creation and merge-patch edition (US-8394 T02, Task-8409). */
@SpringBootTest
@DisplayName("Auction drafts: creation and merge-patch edition (US-8394 T02)")
class AuctionDraftAcceptanceTest {

    private static final String COURSE_ID = "T8409_DRAFTS";
    private static final String OTHER_COURSE_ID = "T8409_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String DRAFTS_URL = BASE_URL + "/drafts";
    private static final String SHIELD = "t8409-shield";
    private static final String BOOST = "t8409-boost";
    private static final String TTL_BOOST = "t8409-boost-ttl";
    private static final String MINIMAL_DRAFT = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\"}}";
    private static final String FULL_DRAFT = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\","
            + "\"name\":\"Custom shield\",\"configuration\":{\"charges\":4}},\"duration_minutes\":120,"
            + "\"final_phase_minutes\":5,\"min_increment\":1,\"base_amount\":10}";
    /** Cohort end date 2026-10-31 cuts at 2026-11-01T00:00 Buenos Aires, 03:00 UTC. */
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime SCHEDULED_START = LocalDateTime.of(2026, 10, 25, 9, 0);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private AuctionRepository auctions;

    private MockMvc mvc;
    private List<Long> templateIds;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        BaseTemplateEntity shield = BaseTemplateEntity.builder()
                .templateId(SHIELD).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build();
        BaseTemplateEntity boost = BaseTemplateEntity.builder()
                .templateId(BOOST).itemType(ItemType.BOOST_XP)
                .name("Template boost").defaultCoinPrice(500)
                .defaultMultiplier(new BigDecimal("1.50")).defaultBoostMode(BoostMode.PER_EXAM)
                .defaultAttempts(3).defaultConsumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                .active(true).deleted(false).build();
        BaseTemplateEntity ttlBoost = BaseTemplateEntity.builder()
                .templateId(TTL_BOOST).itemType(ItemType.BOOST_XP)
                .name("Template TTL boost").defaultCoinPrice(500)
                .defaultMultiplier(new BigDecimal("1.50")).defaultBoostMode(BoostMode.TTL)
                .defaultDurationMinutes(120).active(true).deleted(false).build();
        templateIds = List.of(templates.saveAndFlush(shield).getId(), templates.saveAndFlush(boost).getId(),
                templates.saveAndFlush(ttlBoost).getId());
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        templates.deleteAllById(templateIds);
    }

    @Test
    void createDraft_should_persistMinimalDraft_withoutOpeningIt() throws Exception {
        createDraft(MINIMAL_DRAFT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.duration_minutes").value(nullValue()))
                .andExpect(jsonPath("$.scheduled_start_at").value(nullValue()))
                .andExpect(jsonPath("$.starts_at").value(nullValue()))
                .andExpect(jsonPath("$.snapshot_frozen").value(false))
                .andExpect(jsonPath("$.losing_bids_pay").value(false))
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(false))
                .andExpect(jsonPath("$.lot.template_id").value(SHIELD))
                .andExpect(jsonPath("$.lot.configuration.charges").value(2));
        AuctionEntity stored = onlyStored();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(stored.getDurationMinutes()).isNull();
        assertThat(stored.getStartsAt()).isNull();
        assertThat(stored.getEndsAt()).isNull();
        assertThat(stored.isSnapshotFrozen()).isFalse();
        assertThat(stored.getCreatedBy()).isEqualTo(TestUsers.id("prof-1"));
        verify(memberships).requireAuctionStaff(any(), any(), any(), any());
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-1"));
    }

    @Test
    void createDraft_should_keepEveryPresentField() throws Exception {
        createDraft(FULL_DRAFT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.duration_minutes").value(120))
                .andExpect(jsonPath("$.final_phase_minutes").value(5))
                .andExpect(jsonPath("$.lot.name").value("Custom shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(4));
        AuctionEntity stored = onlyStored();
        assertThat(stored.getDurationMinutes()).isEqualTo(120);
        assertThat(stored.getBaseAmount()).isEqualByComparingTo("10");
        assertThat(stored.getItemSnapshot().getItemName()).isEqualTo("Custom shield");
    }

    @Test
    void draft_should_keepLosingBidsPay_acrossPatches_untilCleared() throws Exception {
        UUID id = createdDraftId("{\"mode\":\"BLIND\",\"lot\":{\"template_id\":\"" + SHIELD + "\"},"
                + "\"losing_bids_pay\":true}");
        assertThat(auctions.findById(id).orElseThrow().isLosingBidsPay()).isTrue();

        patchAuction(id, "{\"version\":0,\"duration_minutes\":90}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.losing_bids_pay").value(true));
        patchAuction(id, "{\"version\":1,\"losing_bids_pay\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.losing_bids_pay").value(false));
        assertThat(auctions.findById(id).orElseThrow().isLosingBidsPay()).isFalse();
    }

    @Test
    void draft_should_keepAllowRebidAfterWithdrawal_acrossPatches_untilCleared() throws Exception {
        UUID id = createdDraftId("{\"mode\":\"BLIND\",\"lot\":{\"template_id\":\"" + SHIELD + "\"},"
                + "\"allow_rebid_after_withdrawal\":true}");
        assertThat(auctions.findById(id).orElseThrow().isAllowRebidAfterWithdrawal()).isTrue();

        patchAuction(id, "{\"version\":0,\"duration_minutes\":90}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(true));
        assertThat(auctions.findById(id).orElseThrow().isAllowRebidAfterWithdrawal()).isTrue();
        patchAuction(id, "{\"version\":1,\"allow_rebid_after_withdrawal\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(false));
        assertThat(auctions.findById(id).orElseThrow().isAllowRebidAfterWithdrawal()).isFalse();
    }

    @Test
    void patch_should_rejectSwitchingToVisible_whileAllowRebidIsOn_andKeepTheDraft() throws Exception {
        UUID id = createdDraftId("{\"mode\":\"BLIND\",\"lot\":{\"template_id\":\"" + SHIELD + "\"},"
                + "\"allow_rebid_after_withdrawal\":true}");

        patchAuction(id, "{\"version\":0,\"mode\":\"VISIBLE\",\"final_phase_minutes\":5,\"duration_minutes\":90}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("allow_rebid_after_withdrawal"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID"));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getMode()).isEqualTo(AuctionMode.BLIND);
        assertThat(stored.isAllowRebidAfterWithdrawal()).isTrue();
        assertThat(stored.getVersion()).isZero();
    }

    @Test
    void createDraft_should_acceptVisibleDraft_withoutFinalPhaseYet() throws Exception {
        createDraft("{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\"},\"duration_minutes\":90}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.final_phase_minutes").value(nullValue()));
        assertThat(onlyStored().getDurationMinutes()).isEqualTo(90);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"lot\":{\"template_id\":\"t8409-shield\"}}|mode|VALIDATION_REQUIRED",
        "{\"mode\":\"VISIBLE\"}|lot|VALIDATION_REQUIRED",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"name\":\"x\"}}|lot.template_id|VALIDATION_REQUIRED",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"t8409-shield\"},\"duration_minutes\":10}"
                + "|duration_minutes|VALIDATION_OUT_OF_RANGE",
        "{\"mode\":\"BLIND\",\"lot\":{\"template_id\":\"t8409-shield\"},\"final_phase_minutes\":5}"
                + "|final_phase_minutes|MARKET_AUCTION_FINAL_PHASE_INVALID",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"t8409-shield\"},\"base_amount\":-1}"
                + "|base_amount|VALIDATION_OUT_OF_RANGE",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"t8409-shield\"},\"allow_rebid_after_withdrawal\":true}"
                + "|allow_rebid_after_withdrawal|MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID",
        "{\"mode\":\"BLIND\",\"lot\":{\"template_id\":\"t8409-shield\"},\"losing_bids_pay\":true,"
                + "\"allow_rebid_after_withdrawal\":true}"
                + "|allow_rebid_after_withdrawal|MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"t8409-shield\"},\"starts_at\":\"2026-10-20T10:00:00\"}"
                + "|starts_at|VALIDATION_INVALID_VALUE",
        "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"t8409-shield\",\"configuration\":{\"charges\":0}}}"
                + "|lot.configuration.charges|VALIDATION_OUT_OF_RANGE"
    })
    void createDraft_should_validatePresentFields_likeTheLaunch(String body, String field, String code)
            throws Exception {
        createDraft(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value(code));
        assertThat(stored()).isEmpty();
    }

    @Test
    void createDraft_should_forbidStudent_beforeInspectingTheBody() throws Exception {
        mvc.perform(post(DRAFTS_URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lot\":null}"))
                .andExpect(status().isForbidden());
        assertThat(stored()).isEmpty();
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void createDraft_should_forbidReadOnlyProfessor() throws Exception {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());
        createDraft(MINIMAL_DRAFT)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        assertThat(stored()).isEmpty();
    }

    @Test
    void createDraft_should_forbid_when_marketDisabled() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
        createDraft(MINIMAL_DRAFT).andExpect(status().isForbidden());
        assertThat(stored()).isEmpty();
    }

    @Test
    void patch_should_keepAbsent_clearNull_andReplaceValues() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":0,\"base_amount\":null,\"duration_minutes\":90}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.duration_minutes").value(90))
                .andExpect(jsonPath("$.base_amount").value(nullValue()))
                .andExpect(jsonPath("$.final_phase_minutes").value(5))
                .andExpect(jsonPath("$.min_increment").value(1))
                .andExpect(jsonPath("$.lot.name").value("Custom shield"));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getDurationMinutes()).isEqualTo(90);
        assertThat(stored.getBaseAmount()).isNull();
        assertThat(stored.getFinalPhaseMinutes()).isEqualTo(5);
        assertThat(stored.getVersion()).isEqualTo(1L);
    }

    @Test
    void patch_should_mergeLotFields_andResolveThemAgain() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":null,\"configuration\":{\"charges\":5}}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.template_id").value(SHIELD))
                .andExpect(jsonPath("$.lot.name").value("Template shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(5))
                .andExpect(jsonPath("$.lot.configuration.applicable_challenges").value("ALL"));
        assertThat(auctions.findById(id).orElseThrow().getItemSnapshot().getCharges()).isEqualTo(5);
    }

    @Test
    void patch_should_dropPreviousLotOverrides_when_templateChanges() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":0,\"lot\":{\"template_id\":\"" + BOOST + "\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.template_id").value(BOOST))
                .andExpect(jsonPath("$.lot.item_type").value("BOOST_XP"))
                .andExpect(jsonPath("$.lot.name").value("Template boost"))
                .andExpect(jsonPath("$.lot.configuration.boost_mode").value("PER_EXAM"))
                .andExpect(jsonPath("$.lot.configuration.attempts").value(3))
                .andExpect(jsonPath("$.lot.configuration.charges").doesNotExist());
    }

    @Test
    @DisplayName("A TTL boost cannot be the lot of an auction while TTL boosts are off (tpi-market#254)")
    void patch_should_rejectTtlBoostLot_andKeepTheDraft() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":0,\"lot\":{\"template_id\":\"" + TTL_BOOST + "\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("lot.configuration.boost_mode"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getItemSnapshot().getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(stored.getVersion()).isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"version\":0,\"duration_minutes\":10}|duration_minutes|VALIDATION_OUT_OF_RANGE",
        "{\"version\":0,\"mode\":null}|mode|VALIDATION_REQUIRED",
        "{\"version\":0,\"lot\":null}|lot|VALIDATION_REQUIRED",
        "{\"version\":0,\"lot\":{\"template_id\":null}}|lot.template_id|VALIDATION_REQUIRED",
        "{\"version\":0,\"mode\":\"BLIND\"}|final_phase_minutes|MARKET_AUCTION_FINAL_PHASE_INVALID",
        "{\"version\":0,\"status\":\"OPEN\"}|status|VALIDATION_INVALID_VALUE",
        "{\"base_amount\":5}|version|VALIDATION_REQUIRED",
        "{\"version\":\"0\"}|version|VALIDATION_INVALID_FORMAT"
    })
    void patch_should_rejectInvalidOrClearedFields_andKeepTheRow(String body, String field, String code)
            throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value(code));
        assertUnchangedFullDraft(id);
    }

    @Test
    void patch_should_conflict_when_versionIsStale_andChangeNothing() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":7,\"base_amount\":50}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.type").value(endsWith("auction-version-conflict")))
                .andExpect(jsonPath("$.params.currentVersion").value(0));
        assertUnchangedFullDraft(id);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"OPEN", "CANCELLED"})
    void patch_should_conflict_when_auctionIsNotEditable(AuctionStatus state) throws Exception {
        AuctionEntity auction = completeAuction(COURSE_ID);
        auction.setStatus(state);
        if (state == AuctionStatus.OPEN) {
            auction.setStartsAt(LocalDateTime.of(2026, 10, 19, 11, 0));
            auction.setEndsAt(LocalDateTime.of(2026, 10, 19, 13, 0));
        }
        AuctionEntity saved = auctions.saveAndFlush(auction);

        patchAuction(saved.getId(), "{\"version\":0,\"base_amount\":50}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value(state.name()));
        AuctionEntity reloaded = auctions.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getBaseAmount()).isEqualByComparingTo("10");
        assertThat(reloaded.getVersion()).isZero();
    }

    @Test
    void patch_should_beNotFound_when_auctionBelongsToAnotherCourse() throws Exception {
        AuctionEntity foreign = auctions.saveAndFlush(completeAuction(OTHER_COURSE_ID));

        patchAuction(foreign.getId(), "{\"version\":0,\"base_amount\":50}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        assertThat(auctions.findById(foreign.getId()).orElseThrow().getBaseAmount()).isEqualByComparingTo("10");
    }

    @Test
    void patch_should_conflict_when_draftReceivesAScheduledStart() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);

        patchAuction(id, "{\"version\":0,\"scheduled_start_at\":\"2026-10-25T09:00:00\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"))
                .andExpect(jsonPath("$.errors[0].field").value("scheduled_start_at"));
        assertUnchangedFullDraft(id);
    }

    @Test
    void patch_should_editScheduledAuction_includingItsStart() throws Exception {
        UUID id = scheduledAuctionId();

        patchAuction(id, "{\"version\":0,\"scheduled_start_at\":\"2026-10-26T10:00:00\",\"base_amount\":20}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.scheduled_start_at").value("2026-10-26T10:00:00"))
                .andExpect(jsonPath("$.base_amount").value(20));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getScheduledStartAt()).isEqualTo(LocalDateTime.of(2026, 10, 26, 10, 0));
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"version\":0,\"scheduled_start_at\":\"2026-10-19T12:00:00\"}|scheduled_start_at"
                + "|MARKET_AUCTION_START_NOT_IN_FUTURE",
        "{\"version\":0,\"scheduled_start_at\":\"2026-11-01T02:00:00\"}|scheduled_start_at"
                + "|MARKET_AUCTION_ENDS_AFTER_COHORT",
        "{\"version\":0,\"duration_minutes\":20160}|scheduled_start_at|MARKET_AUCTION_ENDS_AFTER_COHORT",
        "{\"version\":0,\"scheduled_start_at\":null}|scheduled_start_at|VALIDATION_REQUIRED",
        "{\"version\":0,\"duration_minutes\":null}|duration_minutes|VALIDATION_REQUIRED",
        "{\"version\":0,\"final_phase_minutes\":null}|final_phase_minutes|MARKET_AUCTION_FINAL_PHASE_INVALID"
    })
    void patch_should_keepScheduledAuctionCompleteAndInsideTheCohort(String body, String field, String code)
            throws Exception {
        UUID id = scheduledAuctionId();

        patchAuction(id, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value(code));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getScheduledStartAt()).isEqualTo(SCHEDULED_START);
        assertThat(stored.getDurationMinutes()).isEqualTo(120);
        assertThat(stored.getFinalPhaseMinutes()).isEqualTo(5);
        assertThat(stored.getVersion()).isZero();
    }

    @Test
    void patch_should_forbidReadOnlyProfessor_andKeepTheRow() throws Exception {
        UUID id = createdDraftId(FULL_DRAFT);
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());

        patchAuction(id, "{\"version\":0,\"base_amount\":50}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        assertUnchangedFullDraft(id);
    }

    @Test
    void launch_should_persistItsDuration_andExposeTheVersion() throws Exception {
        mvc.perform(post(BASE_URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"" + SHIELD + "\"},\"mode\":\"BLIND\","
                                + "\"duration_minutes\":60}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.duration_minutes").value(60));
        assertThat(onlyStored().getDurationMinutes()).isEqualTo(60);
    }

    private ResultActions createDraft(String body) throws Exception {
        return mvc.perform(post(DRAFTS_URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchAuction(UUID id, String body) throws Exception {
        return mvc.perform(patch(BASE_URL + "/" + id).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID createdDraftId(String body) throws Exception {
        createDraft(body).andExpect(status().isCreated());
        return onlyStored().getId();
    }

    private UUID scheduledAuctionId() {
        AuctionEntity auction = completeAuction(COURSE_ID);
        auction.schedule(SCHEDULED_START);
        return auctions.saveAndFlush(auction).getId();
    }

    private static AuctionEntity completeAuction(String courseId) {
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

    private void assertUnchangedFullDraft(UUID id) {
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(stored.getMode()).isEqualTo(AuctionMode.VISIBLE);
        assertThat(stored.getDurationMinutes()).isEqualTo(120);
        assertThat(stored.getFinalPhaseMinutes()).isEqualTo(5);
        assertThat(stored.getBaseAmount()).isEqualByComparingTo("10");
        assertThat(stored.getItemSnapshot().getTemplateId()).isEqualTo(SHIELD);
        assertThat(stored.getScheduledStartAt()).isNull();
        assertThat(stored.getVersion()).isZero();
    }

    private AuctionEntity onlyStored() {
        List<AuctionEntity> stored = stored();
        assertThat(stored).hasSize(1);
        return stored.getFirst();
    }

    private List<AuctionEntity> stored() {
        return auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
    }
}
