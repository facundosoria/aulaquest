package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the staff detail and the paged draft listing (US-8394 T02, Task-8409). */
@SpringBootTest
@DisplayName("Auction staff reads: detail and paged draft listing (US-8394 T02)")
class AuctionStaffQueryAcceptanceTest {

    private static final String COURSE_ID = "T8409_READS";
    private static final String OTHER_COURSE_ID = "T8409_READS_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String DRAFTS_URL = BASE_URL + "/drafts";
    private static final String HISTORY_URL = BASE_URL + "/history";
    private static final String PROFESSOR = "PROFESSOR";
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 1, 8, 0);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        for (String table : List.of("auction_bid_revisions", "auction_bid_attempts", "auction_bids")) {
            jdbc.update("delete from " + table + " where auction_id in (select id from auctions where course_id in (?, ?))",
                    COURSE_ID, OTHER_COURSE_ID);
        }
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "OPEN", "CANCELLED"})
    void detail_should_returnTheAuctionWithItsVersion_inAnyState(AuctionStatus state) throws Exception {
        AuctionEntity saved = seed(COURSE_ID, state, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(saved.getId().toString()))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.status").value(state.name()))
                .andExpect(jsonPath("$.version").value(saved.getVersion()))
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.duration_minutes").value(120))
                .andExpect(jsonPath("$.lot.template_id").value("t8409-reads"));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-1"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-1"));
    }

    @Test
    void detail_should_exposeTheCurrentVersion_afterAnUpdate() throws Exception {
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        saved.setBaseAmount(BigDecimal.ONE);
        assertThat(auctions.saveAndFlush(saved).getVersion()).isEqualTo(1L);
        getAs(BASE_URL + "/" + saved.getId(), "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.base_amount").value(1));
    }

    @Test
    void detail_should_answerNotFound_forAnAuctionOfAnotherCourse() throws Exception {
        AuctionEntity foreign = seed(OTHER_COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        getAs(BASE_URL + "/" + foreign.getId(), "prof-1", PROFESSOR)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    @Test
    void detail_should_answerNotFound_forAnUnknownId() throws Exception {
        getAs(BASE_URL + "/" + UUID.randomUUID(), "prof-1", PROFESSOR)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    @Test
    void detail_should_serveAReadOnlyProfessor_withReadAccessOnly() throws Exception {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), eq(CourseAccessLevel.WRITE), any());
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.SCHEDULED, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "prof-ro", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-ro"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));
        verify(memberships, never()).requireAuctionStaff(any(), any(), eq(CourseAccessLevel.WRITE), any());
    }

    @Test
    void detail_should_serveAdmin_withoutMembership() throws Exception {
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "admin-1", "ADMIN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));
        verifyNoInteractions(memberships);
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("admin-1"));
    }

    @Test
    void detail_should_forbidStudent_beforeTouchingAnything() throws Exception {
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "student-1", "STUDENT").andExpect(status().isForbidden());
        verifyNoInteractions(memberships, market);
    }

    @Test
    void detail_should_forbidAProfessorNotAssignedToTheCourse() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Not assigned", java.util.Map.of()))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "prof-9", PROFESSOR).andExpect(status().isForbidden());
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void detail_should_forbid_whenTheMarketIsDisabled() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        getAs(BASE_URL + "/" + saved.getId(), "prof-1", PROFESSOR).andExpect(status().isForbidden());
    }

    @Test
    void list_should_returnOnlyDraftAndScheduledOfTheCourse_scheduledFirstByNearestStart() throws Exception {
        AuctionEntity lateScheduled = seed(COURSE_ID, AuctionStatus.SCHEDULED, 5, 5);
        AuctionEntity soonScheduled = seed(COURSE_ID, AuctionStatus.SCHEDULED, 1, 1);
        AuctionEntity oldDraft = seed(COURSE_ID, AuctionStatus.DRAFT, 2, 2);
        AuctionEntity newDraft = seed(COURSE_ID, AuctionStatus.DRAFT, 3, 9);
        seed(COURSE_ID, AuctionStatus.OPEN, 0, 0);
        seed(COURSE_ID, AuctionStatus.CANCELLED, 0, 0);
        seed(OTHER_COURSE_ID, AuctionStatus.DRAFT, 0, 0);
        seed(OTHER_COURSE_ID, AuctionStatus.SCHEDULED, 0, 0);
        list("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(4)))
                .andExpect(jsonPath("$.content[0].id").value(soonScheduled.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(lateScheduled.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(newDraft.getId().toString()))
                .andExpect(jsonPath("$.content[3].id").value(oldDraft.getId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.content[0].version").exists())
                .andExpect(jsonPath("$.content[0].course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.total_elements").value(4))
                .andExpect(jsonPath("$.page.total_pages").value(1));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-1"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-1"));
    }

    @Test
    void list_should_sortByUpdatedDescending_whenAsked() throws Exception {
        AuctionEntity scheduled = seed(COURSE_ID, AuctionStatus.SCHEDULED, 1, 5);
        AuctionEntity draftNew = seed(COURSE_ID, AuctionStatus.DRAFT, 2, 9);
        AuctionEntity draftOld = seed(COURSE_ID, AuctionStatus.DRAFT, 3, 1);
        list("sort=updated_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(draftNew.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(scheduled.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(draftOld.getId().toString()));
    }

    @Test
    void list_should_sortByCreatedDescending_whenAsked() throws Exception {
        AuctionEntity oldest = seed(COURSE_ID, AuctionStatus.DRAFT, 1, 9);
        AuctionEntity newest = seed(COURSE_ID, AuctionStatus.SCHEDULED, 9, 1);
        AuctionEntity middle = seed(COURSE_ID, AuctionStatus.DRAFT, 5, 5);
        list("sort=created_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newest.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(oldest.getId().toString()));
    }

    @Test
    void list_should_acceptTheDefaultSortByName() throws Exception {
        AuctionEntity draft = seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        AuctionEntity scheduled = seed(COURSE_ID, AuctionStatus.SCHEDULED, 2, 2);
        list("sort=schedule", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(scheduled.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(draft.getId().toString()));
    }

    @Test
    void list_should_filterByStatus() throws Exception {
        AuctionEntity draft = seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        AuctionEntity scheduled = seed(COURSE_ID, AuctionStatus.SCHEDULED, 2, 2);
        seed(COURSE_ID, AuctionStatus.OPEN, 3, 3);
        list("status=DRAFT", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(draft.getId().toString()))
                .andExpect(jsonPath("$.page.total_elements").value(1));
        list("status=SCHEDULED", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(scheduled.getId().toString()))
                .andExpect(jsonPath("$.page.total_elements").value(1));
    }

    @Test
    void list_should_combineStatusAndSort() throws Exception {
        AuctionEntity first = seed(COURSE_ID, AuctionStatus.DRAFT, 1, 8);
        AuctionEntity second = seed(COURSE_ID, AuctionStatus.DRAFT, 2, 2);
        seed(COURSE_ID, AuctionStatus.SCHEDULED, 3, 9);
        list("status=DRAFT&sort=updated_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(first.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(second.getId().toString()));
    }

    @Test
    void list_should_pageTheResults_withMetadata() throws Exception {
        List<AuctionEntity> drafts = List.of(seed(COURSE_ID, AuctionStatus.DRAFT, 1, 4),
                seed(COURSE_ID, AuctionStatus.DRAFT, 2, 3), seed(COURSE_ID, AuctionStatus.DRAFT, 3, 2),
                seed(COURSE_ID, AuctionStatus.DRAFT, 4, 1));
        list("page=1&size=3", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(drafts.get(3).getId().toString()))
                .andExpect(jsonPath("$.page.size").value(3))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.total_elements").value(4))
                .andExpect(jsonPath("$.page.total_pages").value(2));
        list("page=5&size=3", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.total_elements").value(4));
    }

    @Test
    void list_should_clampThePageSize() throws Exception {
        seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        list("size=1000", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(100))
                .andExpect(jsonPath("$.page.total_elements").value(1));
    }

    @Test
    void list_should_breakTiesById_soPagesStayStable() throws Exception {
        List<AuctionEntity> sameInstant = List.of(seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1),
                seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1), seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1));
        // The database orders identifiers as unsigned bytes, which is the order of their canonical text.
        List<String> expected = sameInstant.stream().map(auction -> auction.getId().toString())
                .sorted(Comparator.naturalOrder()).toList();
        for (String sort : List.of("schedule", "updated_desc", "created_desc")) {
            for (int page = 0; page < 3; page++) {
                list("sort=" + sort + "&page=" + page + "&size=1", "prof-1", PROFESSOR)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.content[0].id").value(expected.get(page)));
            }
        }
    }

    @Test
    void list_should_notBeCapturedByTheDetailPath() throws Exception {
        list("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.total_elements").value(0))
                .andExpect(jsonPath("$.page.total_pages").value(0));
    }

    @Test
    void list_should_serveAReadOnlyProfessor_andAdmin() throws Exception {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), eq(CourseAccessLevel.WRITE), any());
        AuctionEntity draft = seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        list("", "prof-ro", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(draft.getId().toString()));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-ro"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));
        list("", "admin-1", "ADMIN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
        verify(memberships, never()).requireAuctionStaff(any(), eq(TestUsers.id("admin-1")), any(), any());
    }

    @Test
    void list_should_forbidStudent_evenWithAnInvalidQuery() throws Exception {
        seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        list("", "student-1", "STUDENT").andExpect(status().isForbidden());
        list("sort=nope&page=-1", "student-1", "STUDENT").andExpect(status().isForbidden());
        verifyNoInteractions(memberships, market);
    }

    @Test
    void list_should_forbidAProfessorNotAssignedToTheCourse_beforeValidatingTheQuery() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Not assigned", java.util.Map.of()))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());
        list("sort=nope", "prof-9", PROFESSOR).andExpect(status().isForbidden());
    }

    @Test
    void list_should_forbid_whenTheMarketIsDisabled() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
        list("", "prof-1", PROFESSOR).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sort=newest", "sort=SCHEDULE", "sort=", "sort=updated_asc"})
    void list_should_rejectAnUnknownSort(String query) throws Exception {
        seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        list(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("sort"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=OPEN", "status=CANCELLED", "status=draft", "status=", "status=nope"})
    void list_should_rejectAnUnknownStatus(String query) throws Exception {
        list(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("status"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=-5", "size=0"})
    void list_should_rejectNegativePageOrNonPositiveSize(String query) throws Exception {
        String field = query.substring(0, query.indexOf('='));
        list(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    void list_should_rejectANonNumericPage() throws Exception {
        list("page=abc", "prof-1", PROFESSOR).andExpect(status().isBadRequest());
    }


    @Test
    void history_should_returnOnlyHistoryStatesOfTheCourse_finishedFirstByDefault() throws Exception {
        AuctionEntity closed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(4), T0.plusDays(4), 1, 4);
        AuctionEntity cancelled = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 1, 3);
        AuctionEntity deserted = seedHistory(COURSE_ID, AuctionStatus.MARKED_DESERTED, T0.plusDays(2), T0.plusDays(2), 1, 2);
        AuctionEntity evaluating = seedHistory(COURSE_ID, AuctionStatus.EVALUATING_WINNER, T0.plusDays(1), T0.plusDays(1), 1, 1);
        seed(COURSE_ID, AuctionStatus.DRAFT, 1, 1);
        seed(COURSE_ID, AuctionStatus.SCHEDULED, 1, 1);
        seed(COURSE_ID, AuctionStatus.OPEN, 1, 1);
        AuctionEntity foreign = seedHistory(OTHER_COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(9), T0.plusDays(9), 1, 9);

        history("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(4)))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(foreign.getId().toString()))))
                .andExpect(jsonPath("$.content[0].id").value(closed.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(cancelled.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(deserted.getId().toString()))
                .andExpect(jsonPath("$.content[3].id").value(evaluating.getId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.content[0].course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.total_elements").value(4))
                .andExpect(jsonPath("$.page.total_pages").value(1));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-1"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("prof-1"));
    }

    @Test
    void history_should_orderAnEarlyClosedAuctionByItsClosedAt_notItsFutureEndsAt() throws Exception {
        AuctionEntity earlyClosed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusHours(1), T0.plusHours(10), 1, 1);
        AuctionEntity laterClosed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusHours(3), T0.plusHours(3), 1, 1);

        history("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(laterClosed.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(earlyClosed.getId().toString()));
    }

    @Test
    void history_should_orderCancelledAuctionByCancellationTimeEvenWithEarlierClosedAt() throws Exception {
        AuctionEntity cancelledAfterClose = seedHistory(COURSE_ID, AuctionStatus.CANCELLED,
                T0.plusDays(1), T0.plusDays(1), 1, 6);
        AuctionEntity closedBetween = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(3), T0.plusDays(3), 1, 3);

        history("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(cancelledAfterClose.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(closedBetween.getId().toString()));
    }

    @Test
    void history_should_fallBackToCancellationTimeForCancelledAuctions() throws Exception {
        AuctionEntity cancelledRecent = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 1, 5);
        AuctionEntity closedEarlier = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(2), T0.plusDays(2), 1, 2);
        AuctionEntity cancelledOld = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 1, 1);

        history("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].id").value(cancelledRecent.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(closedEarlier.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(cancelledOld.getId().toString()));
    }

    @Test
    void history_should_sortByUpdatedDescending_whenAsked() throws Exception {
        AuctionEntity closed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 5);
        AuctionEntity cancelledNew = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 2, 9);
        AuctionEntity cancelledOld = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 3, 1);

        history("sort=updated_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(cancelledNew.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(closed.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(cancelledOld.getId().toString()));
    }

    @Test
    void history_should_sortByCreatedDescending_whenAsked() throws Exception {
        AuctionEntity oldest = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 9);
        AuctionEntity newest = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 9, 1);
        AuctionEntity middle = seedHistory(COURSE_ID, AuctionStatus.MARKED_DESERTED, T0.plusDays(5), T0.plusDays(5), 5, 5);

        history("sort=created_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newest.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(oldest.getId().toString()));
    }

    @Test
    void history_should_acceptDefaultSortByNameAndAlias() throws Exception {
        AuctionEntity first = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(2), T0.plusDays(2), 1, 1);
        AuctionEntity second = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 2, 2);

        history("sort=finished_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(first.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(second.getId().toString()));

        history("sort=ended_desc", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(first.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(second.getId().toString()));
    }

    @Test
    void history_should_filterByStatus() throws Exception {
        AuctionEntity closed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1);
        AuctionEntity cancelled = seedHistory(COURSE_ID, AuctionStatus.CANCELLED, null, null, 2, 2);
        seedHistory(COURSE_ID, AuctionStatus.MARKED_DESERTED, T0.plusDays(3), T0.plusDays(3), 3, 3);

        history("status=CLOSED", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(closed.getId().toString()))
                .andExpect(jsonPath("$.page.total_elements").value(1));

        history("status=CANCELLED", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(cancelled.getId().toString()))
                .andExpect(jsonPath("$.page.total_elements").value(1));
    }

    @Test
    void history_should_pageTheResults_withMetadata() throws Exception {
        List<AuctionEntity> items = List.of(
                seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(4), T0.plusDays(4), 4, 4),
                seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(3), T0.plusDays(3), 3, 3),
                seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(2), T0.plusDays(2), 2, 2),
                seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1));

        history("page=1&size=3", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(items.get(3).getId().toString()))
                .andExpect(jsonPath("$.page.size").value(3))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.total_elements").value(4))
                .andExpect(jsonPath("$.page.total_pages").value(2));

        history("page=5&size=3", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.total_elements").value(4));
    }

    @Test
    void history_should_clampThePageSize() throws Exception {
        seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1);
        history("size=1000", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(100))
                .andExpect(jsonPath("$.page.total_elements").value(1));
    }

    @Test
    void history_should_notBeCapturedByTheDetailPath() throws Exception {
        history("", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.total_elements").value(0))
                .andExpect(jsonPath("$.page.total_pages").value(0));
    }

    @Test
    void history_should_serveAReadOnlyProfessor_andAdmin() throws Exception {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), eq(CourseAccessLevel.WRITE), any());
        AuctionEntity closed = seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1);

        history("", "prof-ro", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(closed.getId().toString()));
        verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-ro"), CourseAccessLevel.READ, Set.of(UserRole.PROFESSOR));

        history("", "admin-1", "ADMIN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
        verify(memberships, never()).requireAuctionStaff(any(), eq("admin-1"), any(), any());
    }

    @Test
    void history_should_forbidStudent_evenWithAnInvalidQuery() throws Exception {
        seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1);
        history("", "student-1", "STUDENT").andExpect(status().isForbidden());
        history("sort=nope&page=-1", "student-1", "STUDENT").andExpect(status().isForbidden());
        verifyNoInteractions(memberships, market);
    }

    @Test
    void history_should_forbidAProfessorNotAssignedToTheCourse_beforeValidatingTheQuery() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Not assigned", java.util.Map.of()))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());
        history("sort=nope", "prof-9", PROFESSOR).andExpect(status().isForbidden());
    }

    @Test
    void history_should_forbid_whenTheMarketIsDisabled() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
        history("", "prof-1", PROFESSOR).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sort=newest", "sort=schedule", "sort=SCHEDULE", "sort=", "sort=finished_asc"})
    void history_should_rejectAnUnknownSort(String query) throws Exception {
        seedHistory(COURSE_ID, AuctionStatus.CLOSED, T0.plusDays(1), T0.plusDays(1), 1, 1);
        history(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("sort"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=OPEN", "status=DRAFT", "status=SCHEDULED", "status=closed", "status=", "status=nope"})
    void history_should_rejectAnUnknownOrNonHistoryStatus(String query) throws Exception {
        history(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("status"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=-5", "size=0"})
    void history_should_rejectNegativePageOrNonPositiveSize(String query) throws Exception {
        String field = query.substring(0, query.indexOf('='));
        history(query, "prof-1", PROFESSOR)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    void bids_should_listEveryOfferNewestFirst_withAmountsOnABlindAuction_andRosterNames() throws Exception {
        AuctionEntity auction = seed(COURSE_ID, AuctionStatus.OPEN, 0, 0);
        jdbc.update("update auctions set mode = 'BLIND' where id = ?", auction.getId());
        when(cohorts.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(new CohortStudentRoster(true,
                List.of(new CohortStudent("ana", "Ana Pérez"))));
        AuctionBidEntity raised = bid(auction, "ana", "15.00");
        revision(raised, auction, 1L, "12.00", T0.plusMinutes(1));
        revision(raised, auction, 2L, "15.00", T0.plusMinutes(3));
        AuctionBidEntity withdrawn = bid(auction, "beto", "13.00");
        revision(withdrawn, auction, 1L, "13.00", T0.plusMinutes(2));
        withdrawn.withdraw(T0.plusMinutes(4));
        bids.saveAndFlush(withdrawn);

        getAs(BASE_URL + "/" + auction.getId() + "/bids?page=0&size=2", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].student_id").value("ana"))
                .andExpect(jsonPath("$.content[0].display_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.content[0].amount").value(15.0))
                .andExpect(jsonPath("$.content[0].placed_at").value("2026-10-01T08:03:00"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].bid_id").isNumber())
                .andExpect(jsonPath("$.content[1].student_id").value("beto"))
                .andExpect(jsonPath("$.content[1].display_name").isEmpty())
                .andExpect(jsonPath("$.content[1].status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.page.total_elements").value(3))
                .andExpect(jsonPath("$.page.total_pages").value(2));
        getAs(BASE_URL + "/" + auction.getId() + "/bids?page=1&size=2", "prof-1", PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(12.0))
                .andExpect(jsonPath("$.content[0].status").value("REPLACED"));
        verify(memberships, org.mockito.Mockito.times(2)).requireAuctionStaff(COURSE_ID, TestUsers.id("prof-1"), CourseAccessLevel.READ,
                Set.of(UserRole.PROFESSOR));
    }

    @Test
    void bids_should_answerNotFound_forAnAuctionOfAnotherCourse_andForbidAStudent() throws Exception {
        AuctionEntity foreign = seed(OTHER_COURSE_ID, AuctionStatus.OPEN, 0, 0);
        getAs(BASE_URL + "/" + foreign.getId() + "/bids", "prof-1", PROFESSOR)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        AuctionEntity own = seed(COURSE_ID, AuctionStatus.OPEN, 0, 0);
        getAs(BASE_URL + "/" + own.getId() + "/bids", "student-1", "STUDENT").andExpect(status().isForbidden());
        getAs(BASE_URL + "/" + own.getId() + "/bids", "admin-1", "ADMIN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.size").value(20));
    }

    private AuctionBidEntity bid(AuctionEntity auction, String student, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bids.saveAndFlush(bid);
    }

    private void revision(AuctionBidEntity bid, AuctionEntity auction, long sequence, String amount,
                          LocalDateTime at) {
        AuctionBidAttemptEntity attempt = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                TestOrganizations.ORG_A, auction.getId(), bid.getStudentId(), new BigDecimal(amount),
                UUID.randomUUID().toString(), "h".repeat(64)));
        attempt.confirmWith(bid.getId());
        attempts.saveAndFlush(attempt);
        revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(TestOrganizations.ORG_A, bid.getId(),
                auction.getId(), attempt.getId(), sequence, new BigDecimal(amount), at));
    }

    private ResultActions list(String query, String userId, String roles) throws Exception {
        return getAs(DRAFTS_URL + (query.isEmpty() ? "" : "?" + query), userId, roles);
    }


    private ResultActions history(String query, String userId, String roles) throws Exception {
        return getAs(HISTORY_URL + (query.isEmpty() ? "" : "?" + query), userId, roles);
    }

    private AuctionEntity seedHistory(String courseId, AuctionStatus state, LocalDateTime closedAt,
            LocalDateTime endsAt, int createdDays, int updatedDays) {
        AuctionEntity saved = seed(courseId, AuctionStatus.DRAFT, createdDays, updatedDays);
        jdbc.update("update auctions set status = ?, closed_at = ?, ends_at = ? where id = ?",
                state.name(),
                closedAt != null ? Timestamp.valueOf(closedAt) : null,
                endsAt != null ? Timestamp.valueOf(endsAt) : null,
                saved.getId());
        return auctions.findById(saved.getId()).orElseThrow();
    }

    private ResultActions getAs(String url, String userId, String roles) throws Exception {
        return mvc.perform(get(url).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id(userId))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    /** Persists an auction; its audit instants are {@code T0} plus the given days. */
    private AuctionEntity seed(String courseId, AuctionStatus state, int createdDays, int updatedDays) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8409-reads").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        switch (state) {
            case SCHEDULED -> auction.schedule(T0.plusDays(30L + createdDays));
            case OPEN -> {
                auction.setStartsAt(T0);
                auction.setEndsAt(T0.plusHours(2));
                auction.transitionTo(AuctionStatus.OPEN);
            }
            case CANCELLED -> auction.transitionTo(AuctionStatus.CANCELLED);
            default -> { }
        }
        AuctionEntity saved = auctions.saveAndFlush(auction);
        jdbc.update("update auctions set created_at = ?, updated_at = ? where id = ?",
                Timestamp.valueOf(T0.plusDays(createdDays)), Timestamp.valueOf(T0.plusDays(updatedDays)),
                saved.getId());
        return saved;
    }
}
