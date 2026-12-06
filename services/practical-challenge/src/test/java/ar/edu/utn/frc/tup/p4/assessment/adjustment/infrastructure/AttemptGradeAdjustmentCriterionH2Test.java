package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that Hibernate's H2 DDL generated from {@link AttemptGradeAdjustmentEntity} and
 * {@link AttemptGradeAdjustmentCriterionEntity} preserves 12-decimal weights and higher-precision
 * contributions without truncating to scale 2.
 */
class AttemptGradeAdjustmentCriterionH2Test {

    @Test
    void h2SchemaPreservesTwelveDecimalWeightsAndHighPrecisionContributions() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:grade_adj_criteria_h2;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.H2Dialect"));
        factoryBean.afterPropertiesSet();

        EntityManagerFactory emf = factoryBean.getObject();
        try {
            AttemptGradeAdjustmentRepository repository = new AttemptGradeAdjustmentRepository(
                    new JdbcTemplate(dataSource));
            UUID adjustmentId = UUID.randomUUID();
            String attemptId = "attempt-h2-1";
            GradeAdjustmentCriterion criterion = new GradeAdjustmentCriterion(
                    GradeAdjustmentKind.CRITERION,
                    "crit-12-dec",
                    "High precision criterion",
                    new BigDecimal("33.333333333333"),
                    new BigDecimal("33.333333333333"),
                    new BigDecimal("80.123456"),
                    new BigDecimal("26.707818666666123"),
                    new BigDecimal("50.1234"),
                    true,
                    false,
                    true,
                    "NON_DETERMINISTIC",
                    null);
            GradeAdjustment adjustment = new GradeAdjustment(
                    adjustmentId,
                    attemptId,
                    2,
                    new BigDecimal("60.00"),
                    new BigDecimal("80.12"),
                    "H2 precision check",
                    "prof-1",
                    Instant.parse("2026-11-18T12:00:00Z"),
                    null,
                    null,
                    GradeAdjustmentOrigin.MANUAL,
                    null,
                    false,
                    true,
                    true,
                    List.of(criterion));

            repository.insert(adjustment);

            GradeAdjustment loaded = repository.findLatestCriteriaRevision(attemptId).orElseThrow();
            assertThat(loaded.criteria()).hasSize(1);
            GradeAdjustmentCriterion stored = loaded.criteria().get(0);
            assertThat(stored.weight()).isEqualByComparingTo("33.333333333333");
            assertThat(stored.effectiveWeight()).isEqualByComparingTo("33.333333333333");
            assertThat(stored.score()).isEqualByComparingTo("80.123456");
            assertThat(stored.contribution()).isEqualByComparingTo("26.707818666666123");
            assertThat(stored.minimum()).isEqualByComparingTo("50.1234");
            AttemptGradeAdjustmentCriterionEntity.Key key = new AttemptGradeAdjustmentCriterionEntity.Key();
            assertThat(key).isEqualTo(new AttemptGradeAdjustmentCriterionEntity.Key());
        } finally {
            if (emf != null) {
                emf.close();
            }
            factoryBean.destroy();
        }
    }
}
