package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The global sweeps serve every organization and each unit of work takes the
 * organization of the row it processes: two goals of two organizations in the
 * same course get their own notices, their own outbox rows and their own roster
 * of students, with no request and no thread-local context involved.
 */
@SpringBootTest
@DisplayName("Sweeps: each unit of work uses the organization of its row")
class SweepOrganizationIntegrationTest {

    private static final String COURSE_ID = "COURSE_SWEEP_ORGANIZATIONS";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalClosingSoonService closingSoonService;

    @Autowired
    private GoalNotificationDispatchService dispatchService;

    @Autowired
    private GoalRepository goals;

    @Autowired
    private GoalNotificationRepository notifications;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private Clock clock;

    private final List<Long> goalIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        Mockito.when(courseCohortClient.listCohortStudents(ArgumentMatchers.eq(TestOrganizations.ORG_A),
                ArgumentMatchers.eq(COURSE_ID)))
                .thenReturn(new CohortStudentRoster(true, List.of(new CohortStudent("student-of-a", "A"))));
        Mockito.when(courseCohortClient.listCohortStudents(ArgumentMatchers.eq(TestOrganizations.ORG_B),
                ArgumentMatchers.eq(COURSE_ID)))
                .thenReturn(new CohortStudentRoster(true, List.of(new CohortStudent("student-of-b", "B"))));
    }

    @AfterEach
    void cleanUp() {
        for (Long goalId : goalIds) {
            notifications.deleteAll(notifications.findByGoalId(goalId));
            outbox.deleteAll(outbox.findAll().stream().filter(row -> goalId.equals(row.getAggregateId())
                    && OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType())).toList());
            goals.deleteById(goalId);
        }
        goalIds.clear();
    }

    @Test
    @DisplayName("the closing-soon sweep gives each goal's notice the organization of that goal")
    void closingSoonNoticeTakesTheOrganizationOfItsGoal() {
        GoalEntity ofA = goal(TestOrganizations.ORG_A);
        GoalEntity ofB = goal(TestOrganizations.ORG_B);

        closingSoonService.notifyClosingSoon();

        assertThat(notices(ofA)).extracting(GoalNotificationEntity::getOrganizationId)
                .containsExactly(TestOrganizations.ORG_A);
        assertThat(notices(ofB)).extracting(GoalNotificationEntity::getOrganizationId)
                .containsExactly(TestOrganizations.ORG_B);
    }

    @Test
    @DisplayName("the dispatch sweep writes each outbox row in the organization of its goal, with its roster")
    void dispatchWritesOutboxRowsInTheOrganizationOfEachGoal() {
        GoalEntity ofA = goal(TestOrganizations.ORG_A);
        GoalEntity ofB = goal(TestOrganizations.ORG_B);
        closingSoonService.notifyClosingSoon();

        dispatchService.dispatchPendingNotifications();

        OutboxEventEntity rowOfA = goalRow(ofA);
        OutboxEventEntity rowOfB = goalRow(ofB);
        assertThat(rowOfA.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
        assertThat(rowOfB.getOrganizationId()).isEqualTo(TestOrganizations.ORG_B);
        assertThat(rowOfA.getPayload()).contains("student-of-a").doesNotContain("student-of-b");
        assertThat(rowOfB.getPayload()).contains("student-of-b").doesNotContain("student-of-a");
    }

    private GoalEntity goal(UUID organizationId) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        GoalEntity saved = goals.saveAndFlush(GoalEntity.builder().organizationId(organizationId)
                .courseId(COURSE_ID).professorId("prof-sweep").title("Meta " + UUID.randomUUID())
                .benefitType(GoalBenefitType.EXTERNAL).externalBenefitTitle("Beneficio")
                .targetAmount(new BigDecimal("1000.00")).committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO).contributorsCount(0).contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00")).maxPerStudent(new BigDecimal("500.00"))
                .onFailure(GoalFailurePolicy.REFUND).closesAt(now.plusHours(10)).status(GoalStatus.OPEN)
                .publishedAt(now.minusDays(1)).deleted(false).build());
        goalIds.add(saved.getId());
        return saved;
    }

    private List<GoalNotificationEntity> notices(GoalEntity goal) {
        return notifications.findByGoalId(goal.getId()).stream()
                .filter(notice -> notice.getEventType() == GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON)
                .toList();
    }

    private OutboxEventEntity goalRow(GoalEntity goal) {
        return outbox.findAll().stream().filter(row -> goal.getId().equals(row.getAggregateId())
                && OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType())).findFirst().orElseThrow();
    }
}
