package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The VPCR creation row against a real PostgreSQL with the Flyway migrations:
 * a VPCR challenge goes straight to READY without a repository or a version
 * commit, which the V53 check used to reject with a misleading 409, and a
 * replayed create answers the stored row instead of inserting twice.
 */
@SpringJUnitConfig(VpcrReadyConstraintPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class VpcrReadyConstraintPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(VpcrReadyConstraintPostgresTest.class);

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String TEACHER = "teacher-1";
    private static final String CHECK_NAME = "ck_challenge_provisioning_ready_sha";

    @Autowired
    private PracticalChallengeService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void creatingAVpcrChallengePersistsARowReadyWithoutAVersionCommit() {
        String challengeId = UUID.randomUUID().toString();

        PracticalChallengeResponse created = service.create(vpcrRequest(challengeId), TEACHER);

        assertThat(created.getId()).isEqualTo(challengeId);
        assertThat(created.getProvisioningStatus()).isEqualTo(ProvisioningStatus.READY);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT provisioning_status, version_commit_sha, repository_url FROM practical_challenges"
                        + " WHERE practical_challenge_id = ?",
                challengeId);
        assertThat(row.get("provisioning_status")).isEqualTo("READY");
        assertThat(row.get("version_commit_sha")).isNull();
        assertThat(row.get("repository_url")).isEqualTo("");
    }

    @Test
    void replayingTheSameCreateAnswersTheStoredRowWithoutInsertingTwice() {
        String challengeId = UUID.randomUUID().toString();
        service.create(vpcrRequest(challengeId), TEACHER);

        PracticalChallengeResponse replay = service.create(vpcrRequest(challengeId), TEACHER);

        assertThat(replay.getId()).isEqualTo(challengeId);
        assertThat(replay.getProvisioningStatus()).isEqualTo(ProvisioningStatus.READY);
        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM practical_challenges WHERE practical_challenge_id = ?",
                Integer.class, challengeId);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void aGitBackedReadyRowStillRequiresItsVersionCommit() {
        String challengeId = UUID.randomUUID().toString();
        String typeId = insertCatalogChain();

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO practical_challenges (practical_challenge_id, challenge_type_id, statement,"
                        + " repository_url, version_commit_sha, creation_datetime, version, organization_id,"
                        + " provisioning_status)"
                        + " VALUES (?, ?, 'test', 'https://example.invalid/template.git', NULL, now(), 1, ?, 'READY')",
                challengeId, typeId, ORGANIZATION_ID))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining(CHECK_NAME);
    }

    @Test
    void theReadyCheckExemptsOnlyTheRepositorylessVpcrRow() {
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?", String.class, CHECK_NAME);
        assertThat(definition)
                .contains("version_commit_sha IS NOT NULL")
                .contains("repository_url")
                .contains("= ''");
        String comment = jdbc.queryForObject(
                "SELECT obj_description(oid, 'pg_constraint') FROM pg_constraint WHERE conname = ?",
                String.class, CHECK_NAME);
        assertThat(comment).isNotNull().contains("VPCR");
    }

    private static PracticalChallengeRequest vpcrRequest(String challengeId) {
        return new PracticalChallengeRequest(challengeId, "Review the pull request", "Find the issue",
                Difficulty.BASIC, ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.CSHARP, "course-1");
    }

    /** A catalogue chain of language, profile and type, for the foreign keys of a raw insert. */
    private String insertCatalogChain() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String languageId = "LANG_" + suffix;
        String profileId = "PROF_" + suffix;
        String typeId = "TYPE_" + suffix;
        jdbc.update("INSERT INTO languages (language_id, name) VALUES (?, ?)", languageId, "Java");
        jdbc.update(
                "INSERT INTO profiles (profile_id, name, language_id, version, is_active) VALUES (?, 'test', ?, 1, true)",
                profileId, languageId);
        jdbc.update(
                "INSERT INTO challenge_types (challenge_type_id, profile_id, modification_datetime, version,"
                        + " is_active, allow_multifile) VALUES (?, ?, now(), 1, true, false)",
                typeId, profileId);
        return typeId;
    }

    /** Spring wiring of the real service on a migrated PostgreSQL: the repository and the catalogue are real. */
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackages = "ar.edu.utn.frc.tup.p4.repositories")
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(source);
            factory.setPackagesToScan("ar.edu.utn.frc.tup.p4");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            Properties properties = new Properties();
            properties.setProperty("hibernate.hbm2ddl.auto", "none");
            factory.setJpaProperties(properties);
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        PracticalChallengeCatalog catalog(LanguageJpaRepository languages, ProfileJpaRepository profiles,
                ChallengeTypeJpaRepository challengeTypes) {
            return new PracticalChallengeCatalog(languages, profiles, challengeTypes);
        }

        @Bean
        EngineStubDataResolver engineStubResolver() {
            EngineStubDataResolver resolver = mock(EngineStubDataResolver.class);
            when(resolver.resolveOrThrow(anyString()))
                    .thenReturn(StubEngineChallengeEntity.builder()
                            .id("engine-id").title("Review the pull request").difficulty(Difficulty.BASIC).build());
            return resolver;
        }

        @Bean
        OrganizationAccess organizationAccess() {
            OrganizationAccess access = mock(OrganizationAccess.class);
            when(access.organizationForNewChallenge()).thenReturn(ORGANIZATION_ID);
            return access;
        }

        @Bean
        PracticalChallengeService service(PracticalChallengeJpaRepository repository,
                PracticalChallengeCatalog catalog, ChallengeEngineClient engineClient,
                EngineStubDataResolver engineStubResolver,
                MotorAuthoringVerificationPort motorAuthoringVerifier,
                MotorAuthoringContextPort motorAuthoringContext,
                OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort,
                BaseTemplateResolver baseTemplateResolver, WorkspaceGitProperties gitProperties,
                WorkspaceService workspaceService, RepositoryNamingService namingService,
                ProfessorIdentityProvider professorIdentityProvider, ChallengeLanguagePolicy languagePolicy,
                ChallengeCompositionAvailability composition, ChallengeProvisioningDispatcher provisioningDispatcher,
                ChallengeProvisioningService provisioningService, ChallengeAccessPolicy accessPolicy,
                TransactionTemplate transactions, OrganizationAccess organizationAccess) {
            PracticalChallengeService service = new PracticalChallengeService(
                    repository, catalog, engineClient, engineStubResolver, motorAuthoringVerifier,
                    motorAuthoringContext, organizationGitRepositoryConfigPort, baseTemplateResolver,
                    gitProperties, workspaceService, namingService, professorIdentityProvider,
                    languagePolicy, composition, provisioningDispatcher, provisioningService,
                    accessPolicy, transactions, mock(PoolVariantEvaluationConfigCopier.class));
            service.setOrganizationAccess(organizationAccess);
            return service;
        }

        @Bean
        ChallengeEngineClient engineClient() {
            return mock(ChallengeEngineClient.class);
        }

        @Bean
        MotorAuthoringVerificationPort motorAuthoringVerifier() {
            return mock(MotorAuthoringVerificationPort.class);
        }

        @Bean
        MotorAuthoringContextPort motorAuthoringContext() {
            return mock(MotorAuthoringContextPort.class);
        }

        @Bean
        OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort() {
            return mock(OrganizationGitRepositoryConfigPort.class);
        }

        @Bean
        BaseTemplateResolver baseTemplateResolver() {
            return mock(BaseTemplateResolver.class);
        }

        @Bean
        WorkspaceGitProperties gitProperties() {
            return mock(WorkspaceGitProperties.class);
        }

        @Bean
        WorkspaceService workspaceService() {
            return mock(WorkspaceService.class);
        }

        @Bean
        RepositoryNamingService namingService() {
            return mock(RepositoryNamingService.class);
        }

        @Bean
        ProfessorIdentityProvider professorIdentityProvider() {
            return mock(ProfessorIdentityProvider.class);
        }

        @Bean
        ChallengeLanguagePolicy languagePolicy() {
            return mock(ChallengeLanguagePolicy.class);
        }

        @Bean
        ChallengeCompositionAvailability composition() {
            return mock(ChallengeCompositionAvailability.class);
        }

        @Bean
        ChallengeProvisioningDispatcher provisioningDispatcher() {
            return mock(ChallengeProvisioningDispatcher.class);
        }

        @Bean
        ChallengeProvisioningService provisioningService() {
            return mock(ChallengeProvisioningService.class);
        }

        @Bean
        ChallengeAccessPolicy accessPolicy() {
            return mock(ChallengeAccessPolicy.class);
        }

        @Bean
        TransactionTemplate transactions(JpaTransactionManager transactionManager) {
            return new TransactionTemplate(transactionManager);
        }
    }
}
