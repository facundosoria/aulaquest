package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.DockerClientFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU18: pertenencia del profesor sobre evaluaciones, con el esquema real. */
@SpringBootTest
@Transactional
@EnabledIf("postgresAvailable")
class EvaluationRepositoryOwnershipPostgresTest {

    @Autowired private EvaluationRepository evaluations;
    @Autowired private ContentRepository contents;

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Test
    void ownerCanReadByBothIdentifiersButAnotherTeacherCannot() {
        final EvaluationEntity evaluation = seed();
        assertThat(evaluations.findByDeliveryIdAndAuthorId(evaluation.getDeliveryId(), "teacher")).isPresent();
        assertThat(evaluations.findByIdAndAuthorId(evaluation.getId(), "teacher")).isPresent();
        assertThat(evaluations.findByDeliveryIdAndAuthorId(evaluation.getDeliveryId(), "other")).isEmpty();
        assertThat(evaluations.findByIdAndAuthorId(evaluation.getId(), "other")).isEmpty();
        assertThat(evaluations.findByIdAndAuthorId(UUID.randomUUID(), "teacher")).isEmpty();
    }

    @Test
    void deletedEvaluationIsNotAccessible() {
        final EvaluationEntity evaluation = seed();
        evaluation.markDeleted(Instant.now());
        evaluations.saveAndFlush(evaluation);
        assertThat(evaluations.findByIdAndAuthorId(evaluation.getId(), "teacher")).isEmpty();
        assertThat(evaluations.findByDeliveryIdAndAuthorId(evaluation.getDeliveryId(), "teacher")).isEmpty();
    }

    @Test
    void deletedContentDoesNotGrantAccess() {
        final EvaluationEntity evaluation = seed();
        final ContentEntity content = contents.findById(evaluation.getContentId()).orElseThrow();
        content.markDeleted(Instant.now());
        contents.saveAndFlush(content);
        assertThat(evaluations.findByIdAndAuthorId(evaluation.getId(), "teacher")).isEmpty();
        assertThat(evaluations.findByDeliveryIdAndAuthorId(evaluation.getDeliveryId(), "teacher")).isEmpty();
    }

    private EvaluationEntity seed() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", Instant.now());
        content.setTotalPoints(new BigDecimal("100.00"));
        content.setCorrection(CorrectionMode.IMMEDIATE);
        contents.saveAndFlush(content);
        return evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).status("FINAL")
                .correction("IMMEDIATE").createdAt(Instant.now()).build());
    }
}
