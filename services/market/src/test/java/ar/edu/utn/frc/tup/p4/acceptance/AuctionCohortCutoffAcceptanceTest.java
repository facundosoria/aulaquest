package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The cohort cutoff of a scheduled auction comes from Cursos over HTTP, so it
 * is resolved before the write transaction opens and never holds a database
 * connection (US-8394 T02, Task-8409).
 */
@SpringBootTest
@DisplayName("Auction cohort cutoff outside the write transaction (US-8394 T02)")
class AuctionCohortCutoffAcceptanceTest {

    private static final String COURSE_ID = "T8409_CUTOFF";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    /** Cohort end date 2026-10-31 cuts at 2026-11-01T00:00 Buenos Aires, 03:00 UTC. */
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 19, 12, 0);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;

    private MockMvc mvc;
    /** Whether a transaction was active at each Cursos cutoff lookup. */
    private final List<Boolean> lookupsInTransaction = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenAnswer(invocation -> {
            lookupsInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return Optional.of(COHORT_END);
        });
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
    }

    @Test
    void patch_should_resolveTheCutoffOutsideTheTransaction_when_auctionIsScheduled() throws Exception {
        AuctionEntity scheduled = saved(AuctionStatus.SCHEDULED);

        patchAuction(scheduled.getId(), "{\"version\":0,\"scheduled_start_at\":\"2026-10-26T10:00:00\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduled_start_at").value("2026-10-26T10:00:00"));

        assertThat(lookupsInTransaction).containsExactly(false);
        assertThat(auctions.findById(scheduled.getId()).orElseThrow().getScheduledStartAt())
                .isEqualTo(LocalDateTime.of(2026, 10, 26, 10, 0));
    }

    @Test
    void schedule_should_resolveTheCutoffOutsideTheTransaction() throws Exception {
        AuctionEntity draft = saved(AuctionStatus.DRAFT);

        schedule(draft.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + START + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        assertThat(lookupsInTransaction).containsExactly(false);
        assertThat(auctions.findById(draft.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
    }

    @Test
    void patch_should_notLookTheCohortUp_when_auctionIsDraft() throws Exception {
        AuctionEntity draft = saved(AuctionStatus.DRAFT);

        patchAuction(draft.getId(), "{\"version\":0,\"base_amount\":20}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base_amount").value(20));

        verify(cohorts, never()).findCohortEndDate(any());
    }

    @Test
    void schedule_should_answerServiceUnavailable_when_cursosIsDown_andKeepTheRow() throws Exception {
        when(cohorts.findCohortEndDate(COURSE_ID)).thenThrow(new CourseServiceUnavailableException());
        AuctionEntity draft = saved(AuctionStatus.DRAFT);

        schedule(draft.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + START + "\"}")
                .andExpect(status().isServiceUnavailable());

        assertUnchanged(draft, AuctionStatus.DRAFT, null);
    }

    @Test
    void patch_should_answerServiceUnavailable_when_cursosIsDown_andKeepTheRow() throws Exception {
        when(cohorts.findCohortEndDate(COURSE_ID)).thenThrow(new CourseServiceUnavailableException());
        AuctionEntity scheduled = saved(AuctionStatus.SCHEDULED);

        patchAuction(scheduled.getId(), "{\"version\":0,\"scheduled_start_at\":\"2026-10-26T10:00:00\"}")
                .andExpect(status().isServiceUnavailable());

        assertUnchanged(scheduled, AuctionStatus.SCHEDULED, START);
    }

    @Test
    void schedule_should_forbid_when_cohortIsNotActive_andKeepTheRow() throws Exception {
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.empty());
        AuctionEntity draft = saved(AuctionStatus.DRAFT);

        schedule(draft.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + START + "\"}")
                .andExpect(status().isForbidden());

        assertUnchanged(draft, AuctionStatus.DRAFT, null);
    }

    @Test
    void schedule_should_reportRequestErrors_beforeLookingTheCohortUp() throws Exception {
        AuctionEntity scheduled = saved(AuctionStatus.SCHEDULED);
        AuctionEntity draft = saved(AuctionStatus.DRAFT);

        schedule(scheduled.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + START + "\"}")
                .andExpect(status().isConflict());
        schedule(draft.getId(), "{\"version\":7,\"scheduled_start_at\":\"" + START + "\"}")
                .andExpect(status().isConflict());
        schedule(draft.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + NOW + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_START_NOT_IN_FUTURE"));

        verify(cohorts, never()).findCohortEndDate(any());
        assertUnchanged(draft, AuctionStatus.DRAFT, null);
    }

    @Test
    void patch_should_reportRequestErrors_beforeLookingTheCohortUp() throws Exception {
        AuctionEntity scheduled = saved(AuctionStatus.SCHEDULED);

        patchAuction(scheduled.getId(), "{\"version\":7,\"base_amount\":20}")
                .andExpect(status().isConflict());
        patchAuction(scheduled.getId(), "{\"version\":0,\"final_phase_minutes\":null}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_FINAL_PHASE_INVALID"));
        patchAuction(scheduled.getId(), "{\"version\":0,\"scheduled_start_at\":\"" + NOW + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_START_NOT_IN_FUTURE"));

        verify(cohorts, never()).findCohortEndDate(any());
        assertUnchanged(scheduled, AuctionStatus.SCHEDULED, START);
    }

    private ResultActions patchAuction(UUID id, String body) throws Exception {
        return mvc.perform(patch(BASE_URL + id).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions schedule(UUID id, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + "/schedule").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void assertUnchanged(AuctionEntity original, AuctionStatus status, LocalDateTime scheduledStart) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getScheduledStartAt()).isEqualTo(scheduledStart);
        assertThat(stored.getVersion()).isEqualTo(original.getVersion());
    }

    private AuctionEntity saved(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8409-cutoff-shield")
                .itemType(ItemType.SHIELD).itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).build());
        if (status == AuctionStatus.SCHEDULED) {
            auction.schedule(START);
        }
        return auctions.saveAndFlush(auction);
    }
}
