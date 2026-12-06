package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Repeats binding, concurrency and rollback scenarios against Flyway and PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
class AttemptTemplateBindingPostgresTest extends AttemptTemplateBindingIntegrationTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptTemplateBindingPostgresTest.class);

    @Autowired
    private AttemptJpaRepository attemptRows;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private AttemptTemplateBindingService bindingService;

    @Autowired
    private AttemptTemplateBindingJpaRepository bindings;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    @Override
    void legacyAttemptsAreNotBackfilledByReads() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        AttemptEntity legacy = attemptRows.saveAndFlush(AttemptEntity.builder().id(attemptId)
                .organizationId(TEST_ORGANIZATION_ID)
                .practicalChallenge(challenges.findById(challenge).orElseThrow()).repositoryUrl("legacy://workspace")
                .creationDatetime(Instant.now()).build());
        assertThat(bindingService.templateVersion(legacy))
                .isEqualTo(legacy.getPracticalChallenge().getVersionCommitSha());
        assertThat(bindingService.templateRepository(legacy))
                .isEqualTo(legacy.getPracticalChallenge().getRepositoryUrl());
        assertThat(bindings.findById(attemptId)).isEmpty();
    }
}
