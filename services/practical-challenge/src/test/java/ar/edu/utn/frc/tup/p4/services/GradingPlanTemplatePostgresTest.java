package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanTemplateViews;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanTemplateJpaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;

/**
 * The real service on real PostgreSQL with the Flyway migrations and schema validation: a concurrent duplicate
 * insert that slips past the pre-check is stopped by the unique index and answers the same 400.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
class GradingPlanTemplatePostgresTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final GradingPlanDocument DOCUMENT = JSON.readValue("""
            {"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":100,"priority":100,"minimum":null,"configuration":{}}
            ],"instruction_sections":[]}
            """, GradingPlanDocument.class);
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(GradingPlanTemplatePostgresTest.class);

    @Autowired private GradingPlanTemplateService service;
    @MockitoSpyBean private GradingPlanTemplateJpaRepository templates;

    @AfterEach
    void restorePreChecks() {
        reset(templates);
    }

    @Test
    void theUniqueIndexAnswersARacedDuplicateLikeThePreCheckOnCreateAndUpdate() {
        String owner = "pg-professor-" + UUID.randomUUID();
        var first = service.create(owner, new GradingPlanTemplateViews.WriteRequest("Algorithms", DOCUMENT));
        var second = service.create(owner, new GradingPlanTemplateViews.WriteRequest("Other", DOCUMENT));

        // The honest pre-check answers 400 first.
        assertThatThrownBy(() -> service.create(owner, new GradingPlanTemplateViews.WriteRequest("ALGORITHMS", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'ALGORITHMS'");

        // Simulate the race: the competing insert committed after this request ran its pre-check.
        doReturn(false).when(templates).existsByOwnerProfessorIdAndNameIgnoreCase(anyString(), anyString());
        doReturn(false).when(templates).existsByOwnerProfessorIdAndNameIgnoreCaseAndIdNot(anyString(), anyString(), any());
        assertThatThrownBy(() -> service.create(owner, new GradingPlanTemplateViews.WriteRequest("algorithms", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'algorithms'")
                .hasCauseInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> service.update(owner, second.templateId(),
                new GradingPlanTemplateViews.WriteRequest("ALGORITHMS", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'ALGORITHMS'")
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        assertThat(service.list(owner, null)).extracting(GradingPlanTemplateViews.Template::name)
                .containsExactlyInAnyOrder("Algorithms", "Other");
        assertThat(templates.countByOwnerProfessorId(owner)).isEqualTo(2);
        assertThat(templates.findByIdAndOwnerProfessorId(first.templateId(), owner)).isPresent();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
