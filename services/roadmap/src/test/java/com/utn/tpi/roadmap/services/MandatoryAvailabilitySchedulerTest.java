package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.TaskScheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * Pruebas unitarias para {@link MandatoryAvailabilityScheduler} (#252).
 */
class MandatoryAvailabilitySchedulerTest {

    private final MandatoryAvailabilityRecalculator recalculator = mock(MandatoryAvailabilityRecalculator.class);

    private final List<UUID> visited = new ArrayList<>();

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:scheduler-" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE student_course (organization_id UUID, active BOOLEAN, deleted_at TIMESTAMP)");
        doAnswer(invocation -> {
            visited.add(OrganizationContext.current().orElseThrow());
            return null;
        }).when(recalculator).recalculateAllActive();
    }

    @AfterEach
    void contextIsRestored() {
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void visitsOnlyOrganizationsWithActiveNonDeletedEnrollmentsOnce() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        enrollment(first, true, false);
        enrollment(first, true, false);
        enrollment(second, true, false);
        enrollment(UUID.randomUUID(), false, false);
        enrollment(UUID.randomUUID(), true, true);

        new MandatoryAvailabilityScheduler(recalculator, jdbc).runScheduledRecalculation();

        assertThat(visited).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void visitsNothingWhenNoActiveEnrollmentExists() {
        new MandatoryAvailabilityScheduler(recalculator, jdbc).runScheduledRecalculation();

        assertThat(visited).isEmpty();
    }

    @Test
    void aFailedOrganizationDoesNotPreventTheNextPassAndRestoresThePreviousContext() {
        UUID first = UUID.fromString("33333333-3333-4333-8333-333333333332");
        UUID second = UUID.fromString("33333333-3333-4333-8333-333333333333");
        UUID previous = UUID.randomUUID();
        enrollment(first, true, false);
        enrollment(second, true, false);
        doAnswer(invocation -> {
            UUID current = OrganizationContext.current().orElseThrow();
            visited.add(current);
            if (first.equals(current)) {
                throw new IllegalStateException("Enrollment query failed");
            }
            return null;
        }).when(recalculator).recalculateAllActive();

        OrganizationContext.withOrganization(previous, () -> {
            new MandatoryAvailabilityScheduler(recalculator, jdbc).runScheduledRecalculation();
            assertThat(OrganizationContext.current()).contains(previous);
        });

        assertThat(visited).containsExactly(first, second);
    }

    @Test
    void defaultConfigurationRegistersTheJobAndItsSchedulerWithoutBeanOverriding() {
        new ApplicationContextRunner()
                .withAllowBeanDefinitionOverriding(false)
                .withBean(MandatoryAvailabilityRecalculator.class, () -> recalculator)
                .withBean(JdbcTemplate.class, () -> jdbc)
                .withUserConfiguration(MandatoryAvailabilitySchedulingConfig.class,
                        MandatoryAvailabilityScheduler.class)
                .run(app -> {
                    assertThat(app).hasNotFailed().hasSingleBean(MandatoryAvailabilityScheduler.class);
                    assertThat(app.getBean(MandatoryAvailabilitySchedulingConfig.SCHEDULER))
                            .isInstanceOf(TaskScheduler.class);
                    app.getBean(MandatoryAvailabilityScheduler.class).runScheduledRecalculation();
                    assertThat(visited).isEmpty();
                });
    }

    private void enrollment(UUID organization, boolean active, boolean deleted) {
        jdbc.update("INSERT INTO student_course VALUES (?, ?, ?)", organization, active,
                deleted ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
    }
}
