package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertSortResolver;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import jakarta.persistence.EntityManager;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The null handling of {@code notified_at} must travel in the SQL itself. PostgreSQL already puts nulls
 * last ascending and first descending, so a PostgreSQL result alone cannot tell an explicit
 * {@code nulls last/first} from a missing one. These tests read the statement Hibernate sends and run the
 * query on H2, whose default is the opposite (nulls first ascending), so dropping the explicit handling fails.
 */
@Tag("integration")
@DataJpaTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "ar.edu.utn.frc.tup.p4.reporting.repositories.AlertNotifiedAtSortSqlTest$SqlRecorder")
class AlertNotifiedAtSortSqlTest {

    /** Statements sent to the database, in order. */
    private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

    @Autowired
    private AlertRepository repository;

    @Autowired
    private EntityManager entityManager;

    /** Keeps every statement Hibernate prepares, so a test can read the ORDER BY it sent. */
    public static class SqlRecorder implements StatementInspector {

        /** {@inheritDoc} */
        @Override
        public String inspect(final String sql) {
            STATEMENTS.add(sql);
            return sql;
        }
    }

    @BeforeEach
    void setUp() {
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        threshold.setIndicator(AlertIndicator.FAILURE_RATE);
        threshold.setMinValue(BigDecimal.ZERO);
        threshold.setMaxValue(new BigDecimal("30"));
        threshold.setEnabled(true);
        entityManager.persist(threshold);
        final OffsetDateTime base = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        persistAlert(threshold, 1, base, base.plusMinutes(10));
        persistAlert(threshold, 2, base.plusMinutes(1), null);
        persistAlert(threshold, 3, base.plusMinutes(2), base.plusMinutes(20));
        persistAlert(threshold, 4, base.plusMinutes(3), null);
        entityManager.flush();
        entityManager.clear();
        STATEMENTS.clear();
    }

    private void persistAlert(final AlertThreshold threshold, final int value, final OffsetDateTime triggeredAt,
                              final OffsetDateTime notifiedAt) {
        final Alert alert = new Alert();
        alert.setThreshold(threshold);
        alert.setIndicator(AlertIndicator.FAILURE_RATE);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setCurrentValue(BigDecimal.valueOf(value));
        alert.setTriggeredAt(triggeredAt);
        alert.setNotifiedAt(notifiedAt);
        entityManager.persist(alert);
    }

    private List<Integer> page(final String sort) {
        final Pageable pageable = PageRequest.of(0, 10, AlertSortResolver.resolveAlerts(sort));
        return repository.findAll(pageable).stream().map(alert -> alert.getCurrentValue().intValue()).toList();
    }

    private String lastOrderBy() {
        return STATEMENTS.stream().filter(sql -> sql.toLowerCase(Locale.ROOT).contains("order by"))
                .reduce((first, second) -> second).orElseThrow().toLowerCase(Locale.ROOT);
    }

    @Test
    @DisplayName("ascending sends nulls last in the ORDER BY and puts never notified rows at the end")
    void findAll_notifiedAtAsc_sendsNullsLastAndOrdersThem() {
        // GIVEN rows 1 and 3 notified (1 first), rows 2 and 4 never notified

        // WHEN
        final List<Integer> values = page("notified_at,asc");

        // THEN the explicit clause is in the SQL and the never notified rows, newest first, close the list
        assertTrue(lastOrderBy().contains("notified_at asc nulls last"), lastOrderBy());
        assertEquals(List.of(1, 3, 4, 2), values);
    }

    @Test
    @DisplayName("descending sends nulls first in the ORDER BY and puts never notified rows at the start")
    void findAll_notifiedAtDesc_sendsNullsFirstAndOrdersThem() {
        // GIVEN the same four rows

        // WHEN
        final List<Integer> values = page("notified_at,desc");

        // THEN
        assertTrue(lastOrderBy().contains("notified_at desc nulls first"), lastOrderBy());
        assertEquals(List.of(4, 2, 3, 1), values);
    }

    @Test
    @DisplayName("another field leaves the null handling to the database")
    void findAll_currentValueSort_sendsNoNullHandling() {
        // GIVEN the same four rows

        // WHEN
        final List<Integer> values = page("current_value,desc");

        // THEN
        assertEquals(List.of(4, 3, 2, 1), values);
        assertFalse(lastOrderBy().contains("nulls"), lastOrderBy());
    }
}
