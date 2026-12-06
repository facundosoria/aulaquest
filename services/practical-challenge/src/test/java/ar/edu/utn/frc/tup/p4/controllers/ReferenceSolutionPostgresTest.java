package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercises the same authorization and concurrency scenarios against actual Flyway migrations. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
class ReferenceSolutionPostgresTest extends ReferenceSolutionIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReferenceSolutionService service;
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(ReferenceSolutionPostgresTest.class);

    @Test
    void migrationEnforcesForeignKeysUniqueSequenceAndPositiveRevisions() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        var snapshot = service.get(challenge, teacher);
        var confirmed = service.confirm(challenge, teacher, new ReferenceSolutionRequest("constraint fixture", null,
                snapshot.templateCommitSha(), snapshot.statementHash()));
        String copy = "insert into reference_solution_revisions "
                + "(revision_id, challenge_id, revision_number, content, content_hash, template_commit_sha, "
                + "statement_hash, created_by, created_at) "
                + "select ?, ?, ?, content, content_hash, template_commit_sha, statement_hash, created_by, created_at "
                + "from reference_solution_revisions where revision_id = ?";
        UUID source = confirmed.revision().revisionId();
        assertThatThrownBy(() -> jdbc.update(copy, UUID.randomUUID(), challenge, 1, source))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(copy, UUID.randomUUID(), UUID.randomUUID().toString(), 1, source))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(copy, UUID.randomUUID(), challenge, -1, source))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from reference_solution_revisions where challenge_id = ?",
                Integer.class, challenge)).isEqualTo(1);
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
