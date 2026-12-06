package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupNameConflictException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitGroupView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileSummary;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitRevocationResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenHasher;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitExpirationRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real PostgreSQL behaviour of the credential profile: the forward migration,
 * legacy rows, nullable immutable expiry, group lifecycle, bulk revocation and
 * the history that survives every one of them.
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
class TeacherGitProfilePostgresTest {

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final UUID OTHER_ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000002");

    private static final String PROFESSOR = "professor-profile";

    private static final String OTHER_PROFESSOR = "professor-other";

    private static final String REPOSITORY = "https://github.com/org/profile-template";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TeacherGitProfilePostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private TeacherGitProfileService profile;

    @Autowired
    private TeacherGitCredentialGroupService groupService;

    @Autowired
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityQueryService activity;

    @Autowired
    private TeacherGitCredentialService credentials;

    @Autowired
    private TeacherGitTokenHasher hasher;

    @Autowired
    private JdbcTemplate jdbc;

    private TestRequestIdentity identity;

    @BeforeEach
    void cleanSlate() {
        jdbc.update("DELETE FROM teacher_git_credential_activity");
        jdbc.update("DELETE FROM teacher_git_authorization");
        jdbc.update("DELETE FROM teacher_git_bootstrap");
        jdbc.update("DELETE FROM teacher_git_credential_group");
        identity = TestRequestIdentity.user(PROFESSOR, "PROFESSOR", ORGANIZATION);
    }

    @AfterEach
    void restoreIdentity() {
        identity.close();
    }

    @Test
    void theVisibleChallengeTitleComesFromTheCurrentEngineTitle() {
        String challenge = challenge(PROFESSOR, "Practical example");
        UUID authorization = insertAuthorization(challenge, PROFESSOR, Instant.now().plus(10, ChronoUnit.DAYS));

        TeacherGitCredentialView view = profile.get(PROFESSOR, authorization);

        assertThat(view.challengeAccessible()).isTrue();
        assertThat(view.challengeTitle()).isEqualTo("Practical example");
    }

    @Test
    void searchMatchesTheVisibleEngineTitleAndNotThePoolAlias() {
        String challenge = challenge(PROFESSOR, "Database normalization");
        UUID authorization = insertAuthorization(challenge, PROFESSOR, Instant.now().plus(10, ChronoUnit.DAYS));

        List<TeacherGitCredentialView> byTitle = profile.list(PROFESSOR,
                new TeacherGitCredentialFilter("normalization", null, null, null, null, false,
                        "created_at_desc", 0, 8)).items();
        List<TeacherGitCredentialView> byAlias = profile.list(PROFESSOR,
                new TeacherGitCredentialFilter("Pool alias", null, null, null, null, false,
                        "created_at_desc", 0, 8)).items();

        assertThat(byTitle).extracting(TeacherGitCredentialView::authorizationId).containsExactly(authorization);
        assertThat(byAlias).isEmpty();
    }

    @Test
    void anInaccessibleChallengeExposesNoTitleAndIsNotSearchable() {
        String challenge = challenge(OTHER_PROFESSOR, "Hidden engine title");
        UUID authorization = insertAuthorization(challenge, PROFESSOR, Instant.now().plus(10, ChronoUnit.DAYS));

        TeacherGitCredentialView view = profile.get(PROFESSOR, authorization);
        List<TeacherGitCredentialView> search = profile.list(PROFESSOR,
                new TeacherGitCredentialFilter("Hidden engine", null, null, null, null, false,
                        "created_at_desc", 0, 8)).items();

        assertThat(view.challengeAccessible()).isFalse();
        assertThat(view.challengeTitle()).isNull();
        assertThat(search).isEmpty();
    }

    @Test
    void legacyRowsKeepTheirExpiryWhileANeverCredentialHasNullAndBothCoexist() {
        String challenge = challenge(PROFESSOR);
        UUID legacyId = insertAuthorization(challenge, PROFESSOR, Instant.now().plus(10, ChronoUnit.DAYS));

        TeacherGitBootstrapExchange issued = issue(challenge, PROFESSOR, request("Never device", expirationNever()));
        TeacherGitCredentialView legacy = profile.get(PROFESSOR, legacyId);
        TeacherGitCredentialView never = profile.get(PROFESSOR, issued.authorizationId());

        assertThat(legacy.expiresAt()).isNotNull();
        assertThat(legacy.accessMode()).isEqualTo(TeacherGitAccessMode.READ_WRITE);
        assertThat(legacy.historyComplete()).isFalse();
        assertThat(legacy.tokenPrefix()).isNull();
        assertThat(legacy.groupId()).isNull();
        assertThat(never.expiresAt()).isNull();
        assertThat(never.historyComplete()).isTrue();
        assertThat(never.tokenPrefix()).hasSize(6);
        assertThat(never.status()).isEqualTo(TeacherGitCredentialStatus.ACTIVE);

        TeacherGitProfileSummary summary = profile.summary(PROFESSOR);
        assertThat(summary.totalCount()).isEqualTo(2);
        assertThat(summary.activeCount()).isEqualTo(2);
        assertThat(summary.expiredCount()).isZero();

        List<TeacherGitCredentialView> ascending = profile.list(PROFESSOR,
                new TeacherGitCredentialFilter(null, null, null, null, null, false, "expires_at_asc", 0, 8)).items();
        assertThat(ascending).extracting(TeacherGitCredentialView::authorizationId)
                .containsExactly(legacyId, issued.authorizationId());
    }

    @Test
    void aReadOnlyIssuanceExposesTheBearerPrefixAndCreatedOnlyAfterTheExchange() {
        String challenge = challenge(PROFESSOR);
        TeacherGitBootstrapRequest readOnly = request("Reader", expirationNever());
        readOnly.setAccessMode("READ_ONLY");
        IssuedTeacherGitBootstrap pending = credentials.createBootstrap(challenge, PROFESSOR, readOnly);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teacher_git_authorization", Integer.class)).isZero();
        assertThat(activity.list(PROFESSOR, new TeacherGitActivityFilter(null, null,
                TeacherGitActivityAction.CREATED, null, null, null, 0, 50)).items()).isEmpty();

        TeacherGitBootstrapExchange exchange = credentials.exchange(pending.bootstrapCode());
        TeacherGitCredentialView view = profile.get(PROFESSOR, exchange.authorizationId());

        assertThat(view.accessMode()).isEqualTo(TeacherGitAccessMode.READ_ONLY);
        assertThat(view.tokenPrefix()).isEqualTo(exchange.bearerToken().substring(0, 6));
        assertThat(activity.list(PROFESSOR, new TeacherGitActivityFilter(exchange.authorizationId(), null,
                TeacherGitActivityAction.CREATED, null, null, null, 0, 50)).items()).hasSize(1);
    }

    @Test
    void aDateDeadlineThatPassedBeforeTheExchangeIsNotConsumedAndCreatesNoKey() {
        String challenge = challenge(PROFESSOR);
        String code = "expired-date-bootstrap";
        jdbc.update("INSERT INTO teacher_git_bootstrap (bootstrap_id, owner_user_id, challenge_id, device_label,"
                + " repository_url, bootstrap_hash, created_at, expires_at, expiration_mode, credential_expires_at)"
                + " VALUES (?, ?, ?, 'Laptop', ?, ?, ?, ?, 'DATE', ?)",
                UUID.randomUUID(), PROFESSOR, challenge, REPOSITORY, hasher.hash(code),
                Timestamp.from(Instant.now().minusSeconds(60)), Timestamp.from(Instant.now().plusSeconds(300)),
                Timestamp.from(Instant.now().minusSeconds(30)));

        assertThatThrownBy(() -> credentials.exchange(code)).isInstanceOf(TeacherGitBootstrapInvalidException.class);

        assertThat(jdbc.queryForObject("SELECT consumed_at FROM teacher_git_bootstrap WHERE bootstrap_hash = ?",
                Timestamp.class, hasher.hash(code))).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teacher_git_authorization", Integer.class)).isZero();
    }

    @Test
    void metadataAndAccessReductionPreserveTheImmutableExpiry() {
        String challenge = challenge(PROFESSOR);
        TeacherGitBootstrapExchange issued = issue(challenge, PROFESSOR, request("Laptop",
                expirationDays(30)));
        TeacherGitCredentialView before = profile.get(PROFESSOR, issued.authorizationId());
        TeacherGitGroupView group = groupService.create(PROFESSOR, "Notebook");

        TeacherGitCredentialView renamed = profile.updateMetadata(PROFESSOR, issued.authorizationId(), "Desktop",
                true, group.groupId(), true, Map.of());
        assertThat(renamed.deviceLabel()).isEqualTo("Desktop");
        assertThat(renamed.groupId()).isEqualTo(group.groupId());
        assertThat(renamed.expiresAt()).isEqualTo(before.expiresAt());

        TeacherGitCredentialView reduced = profile.reduceAccess(PROFESSOR, issued.authorizationId(), "READ_ONLY");
        assertThat(reduced.accessMode()).isEqualTo(TeacherGitAccessMode.READ_ONLY);
        assertThat(reduced.expiresAt()).isEqualTo(before.expiresAt());

        assertThatThrownBy(() -> profile.reduceAccess(PROFESSOR, issued.authorizationId(), "READ_WRITE"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application
                        .TeacherGitAccessUpgradeForbiddenException.class);
        assertThatThrownBy(() -> profile.updateMetadata(PROFESSOR, issued.authorizationId(), "PC", true, null, false,
                Map.of("expires_at", "2027-01-01"))).isInstanceOf(TeacherGitProfileValidationException.class);
        assertThat(profile.get(PROFESSOR, issued.authorizationId()).deviceLabel()).isEqualTo("Desktop");

        List<TeacherGitActivityView> history = activity.list(PROFESSOR,
                new TeacherGitActivityFilter(issued.authorizationId(), null, null, null, null, null, 0, 50)).items();
        assertThat(history).extracting(TeacherGitActivityView::action)
                .contains(TeacherGitActivityAction.CREATED, TeacherGitActivityAction.RENAMED,
                        TeacherGitActivityAction.GROUP_CHANGED, TeacherGitActivityAction.ACCESS_REDUCED);
    }

    @Test
    void deletingAGroupRevokesAndCancelsWithoutLosingTheHistory() {
        String challenge = challenge(PROFESSOR);
        TeacherGitGroupView group = groupService.create(PROFESSOR, "Notebook");
        TeacherGitBootstrapRequest grouped = request("Laptop", null);
        grouped.setGroupId(group.groupId());
        TeacherGitBootstrapExchange issued = issue(challenge, PROFESSOR, grouped);
        IssuedTeacherGitBootstrap pending = credentials.createBootstrap(challenge, PROFESSOR,
                request("Pending", null, group.groupId()));

        TeacherGitRevocationResult result = groupService.delete(PROFESSOR, group.groupId());

        assertThat(result.revokedCount()).isEqualTo(1);
        assertThat(result.cancelledBootstrapCount()).isEqualTo(1);
        TeacherGitCredentialView revoked = profile.get(PROFESSOR, issued.authorizationId());
        assertThat(revoked.status()).isEqualTo(TeacherGitCredentialStatus.REVOKED);
        assertThat(revoked.groupId()).isEqualTo(group.groupId());
        assertThat(revoked.groupDeleted()).isTrue();
        assertThatThrownBy(() -> credentials.exchange(pending.bootstrapCode()))
                .isInstanceOf(TeacherGitBootstrapInvalidException.class);
        assertThat(groupService.delete(PROFESSOR, group.groupId()))
                .isEqualTo(new TeacherGitRevocationResult(0, 0));
        assertThat(groupService.list(PROFESSOR, null, 0, 8).items()).isEmpty();
        assertThat(activity.list(PROFESSOR, new TeacherGitActivityFilter(null, group.groupId(), null, null, null,
                null, 0, 50)).items()).extracting(TeacherGitActivityView::action)
                .contains(TeacherGitActivityAction.GROUP_CREATED, TeacherGitActivityAction.REVOKED)
                .doesNotContain(TeacherGitActivityAction.GROUP_DELETED, TeacherGitActivityAction.GROUP_RENAMED);
    }

    @Test
    void selectedBulkRevocationIsAtomicAndScopedWhileAllCancelsPendingBootstraps() {
        String challenge = challenge(PROFESSOR);
        TeacherGitBootstrapExchange first = issue(challenge, PROFESSOR, request("First", null));
        TeacherGitBootstrapExchange second = issue(challenge, PROFESSOR, request("Second", null));

        assertThat(profile.revokeBulk(PROFESSOR, "SELECTED", List.of(first.authorizationId()), null))
                .isEqualTo(new TeacherGitRevocationResult(1, 0));
        assertThat(profile.revokeBulk(PROFESSOR, "SELECTED", List.of(first.authorizationId()), null))
                .isEqualTo(new TeacherGitRevocationResult(0, 0));
        assertThat(profile.get(PROFESSOR, second.authorizationId()).status())
                .isEqualTo(TeacherGitCredentialStatus.ACTIVE);
        assertThatThrownBy(() -> profile.revokeBulk(PROFESSOR, "SELECTED", List.of(UUID.randomUUID()), null))
                .isInstanceOf(TeacherGitAuthorizationNotFoundException.class);
        assertThat(profile.get(PROFESSOR, second.authorizationId()).status())
                .isEqualTo(TeacherGitCredentialStatus.ACTIVE);

        credentials.createBootstrap(challenge, PROFESSOR, request("Pending", null));
        TeacherGitRevocationResult all = profile.revokeBulk(PROFESSOR, "ALL", null, null);
        assertThat(all.revokedCount()).isEqualTo(1);
        assertThat(all.cancelledBootstrapCount()).isEqualTo(1);

        TeacherGitBootstrapExchange later = issue(challenge, PROFESSOR, request("Later", null));
        assertThat(profile.get(PROFESSOR, later.authorizationId()).status())
                .isEqualTo(TeacherGitCredentialStatus.ACTIVE);
    }

    @Test
    void groupNamesAreUniquePerOwnerAndOrganizationOnly() {
        groupService.create(PROFESSOR, "Notebook");
        assertThatThrownBy(() -> groupService.create(PROFESSOR, " notebook "))
                .isInstanceOf(TeacherGitCredentialGroupNameConflictException.class);

        identity.close();
        identity = TestRequestIdentity.user(PROFESSOR, "PROFESSOR", OTHER_ORGANIZATION);
        assertThat(groupService.create(PROFESSOR, "Notebook").name()).isEqualTo("Notebook");
    }

    @Test
    void aLegacyBootstrapStillExchangesUngroupedReadWriteWithTheConfiguredTtl() {
        String challenge = challenge(PROFESSOR);
        String code = "legacy-bootstrap";
        jdbc.update("INSERT INTO teacher_git_bootstrap (bootstrap_id, owner_user_id, challenge_id, device_label,"
                + " repository_url, bootstrap_hash, created_at, expires_at)"
                + " VALUES (?, ?, ?, 'Legacy', ?, ?, ?, ?)",
                UUID.randomUUID(), PROFESSOR, challenge, REPOSITORY, hasher.hash(code),
                Timestamp.from(Instant.now()), Timestamp.from(Instant.now().plusSeconds(300)));

        TeacherGitBootstrapExchange exchange = credentials.exchange(code);
        TeacherGitCredentialView view = profile.get(PROFESSOR, exchange.authorizationId());

        assertThat(view.accessMode()).isEqualTo(TeacherGitAccessMode.READ_WRITE);
        assertThat(view.groupId()).isNull();
        assertThat(view.expiresAt()).isAfter(Instant.now().plus(179, ChronoUnit.DAYS));
        assertThat(view.historyComplete()).isTrue();
    }

    private TeacherGitBootstrapExchange issue(String challenge, String owner, TeacherGitBootstrapRequest request) {
        IssuedTeacherGitBootstrap issued = credentials.createBootstrap(challenge, owner, request);
        return credentials.exchange(issued.bootstrapCode());
    }

    private static TeacherGitBootstrapRequest request(String label, TeacherGitExpirationRequest expiration) {
        TeacherGitBootstrapRequest request = new TeacherGitBootstrapRequest();
        request.setDeviceLabel(label);
        if (expiration != null) {
            request.setExpiration(expiration);
        }
        return request;
    }

    private static TeacherGitBootstrapRequest request(String label, TeacherGitExpirationRequest expiration,
            UUID groupId) {
        TeacherGitBootstrapRequest request = request(label, expiration);
        request.setGroupId(groupId);
        return request;
    }

    private static TeacherGitExpirationRequest expirationNever() {
        TeacherGitExpirationRequest expiration = new TeacherGitExpirationRequest();
        expiration.setMode("NEVER");
        return expiration;
    }

    private static TeacherGitExpirationRequest expirationDays(int days) {
        TeacherGitExpirationRequest expiration = new TeacherGitExpirationRequest();
        expiration.setMode("DAYS");
        expiration.setDays(days);
        return expiration;
    }

    private String challenge(String owner) {
        return challenge(owner, "Engine profile title");
    }

    private String challenge(String owner, String engineTitle) {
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
                + " organization_id, variant_name) VALUES (?, ?, 'statement', ?, 'sha', ?, ?, 1, ?, 'Pool alias')",
                challenge, type, REPOSITORY, owner, Timestamp.from(Instant.now()), ORGANIZATION);
        jdbc.update("INSERT INTO stub_engine_challenges (challenge_id, title, difficulty)"
                + " VALUES (?, ?, 'BASIC')", challenge, engineTitle);
        return challenge;
    }

    private UUID insertAuthorization(String challenge, String owner, Instant expiresAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO teacher_git_authorization (authorization_id, owner_user_id, challenge_id,"
                + " device_label, repository_url, token_hash, created_at, expires_at)"
                + " VALUES (?, ?, ?, 'Legacy', ?, ?, ?, ?)",
                id, owner, challenge, REPOSITORY, hasher.hash(UUID.randomUUID().toString()),
                Timestamp.from(Instant.now().minusSeconds(120)), Timestamp.from(expiresAt));
        return id;
    }
}
