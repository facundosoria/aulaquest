package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupNameConflictException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitGroupView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitRevocationResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/**
 * Real PostgreSQL barriers around the shared serialization boundary: a group
 * deletion and an exchange cannot leave a live key behind, and a concurrent
 * duplicate group name ends in the documented conflict instead of an
 * infrastructure error.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "eureka.client.enabled=false",
        "app.teacher-git.base-url=https://practicos.example.test",
        "app.teacher-git.bootstrap-ttl=PT5M",
        "app.teacher-git.credential-ttl=P180D"})
class TeacherGitProfileSerializationPostgresTest {

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String PROFESSOR = "professor-serialization";

    private static final String REPOSITORY = "https://github.com/org/serialization-template";

    private static final long WAIT_SECONDS = 30;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TeacherGitProfileSerializationPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private TeacherGitCredentialService credentials;

    @Autowired
    private TeacherGitCredentialGroupService groups;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private TeacherGitCredentialActivityRecorder activity;

    private TestRequestIdentity identity;

    @BeforeEach
    void cleanSlate() {
        reset(activity);
        jdbc.update("DELETE FROM teacher_git_credential_activity");
        jdbc.update("DELETE FROM teacher_git_authorization");
        jdbc.update("DELETE FROM teacher_git_bootstrap");
        jdbc.update("DELETE FROM teacher_git_credential_group");
        identity = TestRequestIdentity.inheritableUser(PROFESSOR, "PROFESSOR", ORGANIZATION);
    }

    @AfterEach
    void restoreIdentity() {
        identity.close();
    }

    @Test
    void aConcurrentGroupDeletionCannotLeaveALiveKey() throws Exception {
        String challenge = challenge();
        TeacherGitGroupView group = groups.create(PROFESSOR, "Race");
        TeacherGitBootstrapRequest existingRequest = request("Existing");
        existingRequest.setGroupId(group.groupId());
        credentials.exchange(credentials.createBootstrap(challenge, PROFESSOR, existingRequest).bootstrapCode());
        IssuedTeacherGitBootstrap issued = credentials.createBootstrap(challenge, PROFESSOR, existingRequest);

        CountDownLatch consumed = new CountDownLatch(1);
        CountDownLatch deletionStarted = new CountDownLatch(1);
        doAnswer(invocation -> {
            if (TeacherGitActivityAction.CREATED.equals(invocation.getArgument(1))) {
                consumed.countDown();
                assertThat(deletionStarted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            }
            if (TeacherGitActivityAction.REVOKED.equals(invocation.getArgument(1))) {
                deletionStarted.countDown();
            }
            return invocation.callRealMethod();
        }).when(activity).recordCredential(any(TeacherGitAuthorizationEntity.class), any(), any(), any(), any(),
                any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<TeacherGitBootstrapExchange> exchange = pool.submit(() -> {
                try {
                    return credentials.exchange(issued.bootstrapCode());
                } catch (TeacherGitBootstrapInvalidException expected) {
                    return null;
                }
            });
            assertThat(consumed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            Future<TeacherGitRevocationResult> deletion =
                    pool.submit(() -> groups.delete(PROFESSOR, group.groupId()));
            assertThat(deletionStarted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            exchange.get(WAIT_SECONDS, TimeUnit.SECONDS);
            deletion.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_authorization"
                + " WHERE group_id = ? AND revoked_at IS NULL", Integer.class, group.groupId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_credential_group"
                + " WHERE group_id = ? AND deleted_at IS NOT NULL", Integer.class, group.groupId())).isEqualTo(1);
    }

    @Test
    void aConcurrentDuplicateGroupNameIsTheDocumentedConflict() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = List.of(
                    pool.submit(() -> createRace(start)),
                    pool.submit(() -> createRace(start)));
            start.countDown();
            List<Object> outcomes = List.of(futures.get(0).get(WAIT_SECONDS, TimeUnit.SECONDS),
                    futures.get(1).get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertThat(outcomes).filteredOn(TeacherGitGroupView.class::isInstance).hasSize(1);
            assertThat(outcomes).filteredOn(Throwable.class::isInstance).singleElement()
                    .isInstanceOf(TeacherGitCredentialGroupNameConflictException.class);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_credential_group"
                + " WHERE organization_id = ? AND deleted_at IS NULL", Integer.class, ORGANIZATION)).isEqualTo(1);
    }

    private Object createRace(CountDownLatch start) throws InterruptedException {
        start.await(WAIT_SECONDS, TimeUnit.SECONDS);
        try {
            return groups.create(PROFESSOR, "Notebook");
        } catch (RuntimeException failure) {
            return failure;
        }
    }

    private String challenge() {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id, name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id, name, language_id, version, is_active)"
                + " VALUES (?, 'test', ?, 1, true)", profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id, profile_id, modification_datetime,"
                + " version, is_active, allow_multifile) VALUES (?, ?, ?, 1, true, false)",
                type, profile, Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, challenge_type_id, statement,"
                + " repository_url, version_commit_sha, user_creator_id, creation_datetime, version,"
                + " organization_id, variant_name) VALUES (?, ?, 'statement', ?, 'sha', ?, ?, 1, ?, 'Serialization')",
                challenge, type, REPOSITORY, PROFESSOR, Timestamp.from(Instant.now()), ORGANIZATION);
        return challenge;
    }

    private static TeacherGitBootstrapRequest request(String label) {
        TeacherGitBootstrapRequest request = new TeacherGitBootstrapRequest();
        request.setDeviceLabel(label);
        return request;
    }
}
