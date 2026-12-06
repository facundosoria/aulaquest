package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Proves that V42 normalizes the shield mechanics stored by goals created before exam eligibility was
 * a separate flag, so the delivery dispatcher still reads them and keeps their exam use.
 */
@Testcontainers(disabledWithoutDocker = true)
class GoalExamEligibilityMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void migration_should_normalizeStoredShieldGoals_and_leaveTheRestUntouched() throws Exception {
        flyway("41").migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        long noExams = insertGoal(jdbc, "SHIELD", "{\"charges\":2,\"applicable_challenges\":\"NO_EXAMS\"}");
        long theoretical = insertGoal(jdbc, "SHIELD", "{\"charges\":3,\"applicable_challenges\":\"THEORETICAL_ONLY\"}");
        long withoutScope = insertGoal(jdbc, "SHIELD", "{\"charges\":1}");
        long alreadyFalse = insertGoal(jdbc, "SHIELD",
                "{\"charges\":4,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":false}");
        String boostJson = "{\"multiplier\":1.5,\"boost_mode\":\"PER_EXAM\",\"attempts\":2}";
        long boost = insertGoal(jdbc, "BOOST_XP", boostJson);
        long external = insertGoal(jdbc, null, null);

        flyway("42").migrate();

        JsonNode retired = configuration(jdbc, noExams);
        assertThat(retired.get("applicable_challenges").asText()).isEqualTo("ALL");
        assertThat(retired.get("usable_in_exams").asBoolean(true)).isFalse();
        assertThat(retired.get("charges").asInt()).isEqualTo(2);
        assertThat(configuration(jdbc, theoretical).get("applicable_challenges").asText())
                .isEqualTo("THEORETICAL_ONLY");
        assertThat(configuration(jdbc, theoretical).get("usable_in_exams").asBoolean(false)).isTrue();
        assertThat(configuration(jdbc, withoutScope).get("usable_in_exams").asBoolean(false)).isTrue();
        assertThat(configuration(jdbc, alreadyFalse).get("usable_in_exams").asBoolean(true)).isFalse();
        assertThat(configuration(jdbc, boost)).isEqualTo(objectMapper.readTree(boostJson));
        assertThat(jdbc.queryForObject("select item_configuration from goal where id = ?", String.class, external))
                .isNull();

        assertThat(deliveredScope(jdbc, noExams)).isEqualTo(ChallengeApplicability.ALL);
        assertThat(deliveredExamUse(jdbc, noExams)).isFalse();
        assertThat(deliveredExamUse(jdbc, theoretical)).isTrue();
        assertThat(deliveredExamUse(jdbc, alreadyFalse)).isFalse();
    }

    private ChallengeApplicability deliveredScope(JdbcTemplate jdbc, long goalId) throws Exception {
        return dispatch(jdbc, goalId).applicableChallengeScope();
    }

    private boolean deliveredExamUse(JdbcTemplate jdbc, long goalId) throws Exception {
        return dispatch(jdbc, goalId).usableInExams();
    }

    /** Dispatches the stored goal as the settlement does and returns the single payload it emits. */
    private ItemConfirmedPayloadDto dispatch(JdbcTemplate jdbc, long goalId) throws Exception {
        OrderEventPublisher publisher = mock(OrderEventPublisher.class);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).id(goalId)
                .goalRef(UUID.randomUUID()).courseId("cohort-a").benefitType(GoalBenefitType.ITEM)
                .itemType(ItemType.SHIELD).itemName("Shield").status(GoalStatus.FUNDED)
                .itemConfiguration(jdbc.queryForObject("select item_configuration from goal where id = ?",
                        String.class, goalId)).build();
        GoalContributionEntity charged = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L).goalId(goalId).studentId("student").status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING).build();

        new GoalItemDeliveryDispatcher(publisher, new MessagingProperties(), objectMapper,
                new ItemConfirmedIconPolicy(false)).dispatch(goal, List.of(charged), LocalDateTime.now());

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(publisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        return (ItemConfirmedPayloadDto) envelope.getValue().payload();
    }

    private JsonNode configuration(JdbcTemplate jdbc, long goalId) throws Exception {
        return objectMapper.readTree(jdbc.queryForObject(
                "select item_configuration from goal where id = ?", String.class, goalId));
    }

    private static Flyway flyway(String version) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version)).load();
    }

    private static long insertGoal(JdbcTemplate jdbc, String itemType, String configuration) {
        return jdbc.queryForObject("""
                insert into goal (goal_ref, organization_id, course_id, professor_id, title, benefit_type,
                    item_type, item_configuration, target_amount, committed_amount, confirmed_amount,
                    contributors_count, contribution_mode, on_failure, closes_at, status, deleted,
                    created_at, updated_at)
                values (?, ?, 'cohort-a', 'prof', 'Goal', ?, ?, ?, 100, 0, 0, 0, 'FREE', 'REFUND',
                    now() + interval '1 day', 'OPEN', false, now(), now())
                returning id
                """, Long.class, UUID.randomUUID(), TestOrganizations.ORG_A,
                itemType == null ? "EXTERNAL" : "ITEM", itemType, configuration);
    }
}
