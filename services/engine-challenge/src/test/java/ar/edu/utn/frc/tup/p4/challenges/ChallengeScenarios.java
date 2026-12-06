package ar.edu.utn.frc.tup.p4.challenges;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventProducers;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeOpeningSweep;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Shared observable scenarios, run against one isolated implementation at a time. */
abstract class ChallengeScenarios {
    static final String BASE = "/api/engine-challenge/challenges";
    static final UUID OWNER = UUID.fromString("55555555-5555-5555-5555-555555555555");
    /** Legacy deadline reused as an opening-date probe; new versions carry no due date (G09-HU39). */
    static final String DUE_DATE = "2099-12-31T23:59:00";
    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forName("challenge_scenarios");
    @Autowired ApplicationContext context;
    @Autowired MockMvc http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeOpeningSweep openingSweep;
    @Autowired ChallengeLifecycle lifecycle;
    @Autowired AttemptRepository attempts;
    @Autowired ContentConfirmation contentConfirmation;
    @MockitoSpyBean ChallengeVersionRepository versions;
    @MockitoSpyBean PracticalContentReceiptRepository receipts;
    @MockitoBean GatewayTheoreticalChallengeClient theoretical;
    @MockitoBean GatewayPracticalChallengeClient practical;
    @MockitoBean CourseParametersProvider parameters;

    abstract void record(UUID event, UUID challenge, ChallengeType type);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE challenge, practical_content_receipt CASCADE");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(3));
        when(theoretical.contentExists(any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return true;
        });
        when(practical.contentExists(any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return false;
        });
    }

    @Test
    void isolatedCapabilityDoesNotStartWorkers() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        context.getBeansOfType(KafkaListenerEndpointRegistry.class).values().forEach(registry ->
                assertThat(registry.getListenerContainers()).isEmpty());
    }

    @Test
    void ownershipRolesLifecycleAndMissingResourcesRemainEndpointSpecific() throws Exception {
        UUID id = create("THEORETICAL");
        UUID stranger = UUID.randomUUID();
        http.perform(patch(BASE + "/" + id + "/estado").contentType("application/json")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isUnauthorized());
        http.perform(user(get(BASE + "/" + id), stranger, "STUDENT")).andExpect(status().isForbidden());
        http.perform(user(get(BASE + "/" + id + "/versiones"), stranger, "PROFESSOR"))
                .andExpect(status().isForbidden());
        http.perform(user(get(BASE + "/" + id), stranger, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.title").doesNotExist());
        http.perform(user(get(BASE + "/" + UUID.randomUUID()), OWNER, "PROFESSOR"))
                .andExpect(status().isNotFound());
        UUID missing = UUID.randomUUID();
        http.perform(user(patch(BASE + "/" + missing + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isNotFound());
        http.perform(user(patch(BASE + "/" + id + "/estado"), stranger, "PROFESSOR")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isForbidden());
        http.perform(user(patch(BASE + "/" + id + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"DRAFT\"}")).andExpect(status().isBadRequest());
        http.perform(user(patch(BASE + "/" + id + "/estado"), stranger, "ADMIN")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isOk());
        edit(id, 70, 1).andExpect(status().isConflict());
        publish(id).andExpect(status().isConflict());
        http.perform(user(get(BASE + "/" + id + "/versiones/1"), stranger, "ADMIN"))
                .andExpect(status().isOk());
        http.perform(user(get(BASE + "/" + id), stranger, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    void gestorAuthorCanCreateMaterialAndPublishWhileStudentRemainsForbidden() throws Exception {
        UUID gestor = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        String draft = """
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        http.perform(user(post(BASE), student, "STUDENT").content(draft)).andExpect(status().isForbidden());
        String response = http.perform(user(post(BASE), gestor, "GESTOR").content(draft))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        http.perform(user(patch(BASE + "/" + id + "/estado"), student, "STUDENT")
                .content("{\"status\":\"PUBLISHED\"}")).andExpect(status().isForbidden());
        material(id, "material");
        http.perform(user(patch(BASE + "/" + id + "/estado"), gestor, "GESTOR")
                .content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Test
    void anonymousStudentAndAdminCatalogAndEditContractsRemainDistinct() throws Exception {
        String valid = """
                {"title":"Title","type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        UUID student = UUID.randomUUID();
        http.perform(get(BASE)).andExpect(status().isUnauthorized());
        http.perform(user(get(BASE), student, "STUDENT")).andExpect(status().isForbidden());
        http.perform(post(BASE).contentType("application/json").content(valid)).andExpect(status().isUnauthorized());
        http.perform(user(post(BASE), student, "STUDENT").content(valid)).andExpect(status().isForbidden());

        UUID own = create("THEORETICAL");
        UUID foreign = create("PRACTICAL");
        UUID foreignAuthor = UUID.randomUUID();
        ChallengeEntity foreignRow = challenges.findById(foreign).orElseThrow();
        foreignRow.setAuthorId(foreignAuthor);
        foreignRow.setCreatedAt(LocalDateTime.parse("2026-09-29T12:00:00"));
        challenges.saveAndFlush(foreignRow);
        ChallengeEntity ownRow = challenges.findById(own).orElseThrow();
        ownRow.setCreatedAt(LocalDateTime.parse("2026-09-29T13:00:00"));
        challenges.saveAndFlush(ownRow);

        http.perform(user(get(BASE).param("size", "100"), UUID.randomUUID(), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(own.toString()))
                .andExpect(jsonPath("$.content[1].id").value(foreign.toString()));
        http.perform(get(BASE + "/" + own)).andExpect(status().isUnauthorized());
        http.perform(user(get(BASE + "/" + own), student, "STUDENT")).andExpect(status().isForbidden());
        http.perform(service(get(BASE + "/" + own), "challenges.catalog.read"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(own.toString()))
                .andExpect(jsonPath("$.author_id").value(OWNER.toString()))
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.current_version").value(1))
                .andExpect(jsonPath("$.type").value("THEORETICAL"))
                .andExpect(jsonPath("$.title").doesNotExist());
        http.perform(service(get(BASE + "/" + own), "other.scope")).andExpect(status().isForbidden());
        editAs(own, student, "STUDENT", 70, 1).andExpect(status().isForbidden());
        editAs(foreign, UUID.randomUUID(), "PROFESSOR", 70, 1).andExpect(status().isForbidden());

        ChallengeEntity noVersion = challenges.findById(foreign).orElseThrow();
        noVersion.setCurrentVersion(null);
        challenges.saveAndFlush(noVersion);
        http.perform(service(get(BASE + "/" + foreign), "challenges.catalog.read"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(foreign.toString()))
                .andExpect(jsonPath("$.author_id").value(foreignAuthor.toString()))
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.current_version").value((Object) null))
                .andExpect(jsonPath("$.type").value("PRACTICAL"));
        UUID missing = UUID.randomUUID();
        http.perform(service(get(BASE + "/" + missing), "challenges.catalog.read"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/challenge-not-found"))
                .andExpect(jsonPath("$.status").value(404));

        noVersion.setCurrentVersion(1);
        challenges.saveAndFlush(noVersion);
        editAs(foreign, UUID.randomUUID(), "ADMIN", 75, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                // The draft save renumbers its single snapshot so a stale editor is rejected next.
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.approval_threshold").value(75));
    }

    @Test
    void professorAndAdminListChallengeAttemptsNewestFirstWithOptionalStatus() throws Exception {
        UUID challengeId = create("THEORETICAL");
        UUID challengeVersionId = current(challengeId).getId();
        UUID olderAttemptId = UUID.randomUUID();
        UUID unrecognizedReasonAttemptId = UUID.randomUUID();
        UUID newerAttemptId = UUID.randomUUID();
        LocalDateTime olderStart = LocalDateTime.parse("2026-09-20T12:00:00");
        LocalDateTime unrecognizedReasonStart = olderStart.plusMinutes(30);
        LocalDateTime newerStart = olderStart.plusHours(1);
        attempts.saveAndFlush(listedAttempt(challengeId, challengeVersionId, olderAttemptId,
                AttemptStatus.SUBMITTED, olderStart, olderStart.plusMinutes(10), null, null));
        attempts.saveAndFlush(listedAttempt(challengeId, challengeVersionId, unrecognizedReasonAttemptId,
                AttemptStatus.FAILED, unrecognizedReasonStart, null, unrecognizedReasonStart.plusMinutes(30), "UNEXPECTED"));
        attempts.saveAndFlush(listedAttempt(challengeId, challengeVersionId, newerAttemptId,
                AttemptStatus.FAILED, newerStart, null, newerStart.plusMinutes(30), ClosureReason.EXPIRED.name()));
        String route = BASE + "/" + challengeId + "/intentos";

        http.perform(get(route)).andExpect(status().isUnauthorized());
        http.perform(user(get(route), UUID.randomUUID(), "STUDENT")).andExpect(status().isForbidden());
        http.perform(user(get(route), UUID.randomUUID(), "PROFESSOR")).andExpect(status().isForbidden());
        http.perform(user(get(route), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].attempt_id").value(newerAttemptId.toString()))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].closure_reason").value("EXPIRED"))
                .andExpect(jsonPath("$.content[0].started_at").value(jsonTimestamp(newerStart)))
                .andExpect(jsonPath("$.content[0].submitted_at").doesNotExist())
                .andExpect(jsonPath("$.content[0].completed_at").value(jsonTimestamp(newerStart.plusMinutes(30))))
                .andExpect(jsonPath("$.content[1].attempt_id").value(unrecognizedReasonAttemptId.toString()))
                .andExpect(jsonPath("$.content[1].closure_reason").doesNotExist())
                .andExpect(jsonPath("$.content[2].attempt_id").value(olderAttemptId.toString()))
                .andExpect(jsonPath("$.content[2].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(1));
        http.perform(user(get(route).param("status", "SUBMITTED"), UUID.randomUUID(), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(hasSize(1)))
                .andExpect(jsonPath("$.content[0].attempt_id").value(olderAttemptId.toString()))
                .andExpect(jsonPath("$.total_elements").value(1));
        // Paged newest first (#493): the second page of one holds the middle attempt.
        http.perform(user(get(route).param("page", "1").param("size", "1"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(hasSize(1)))
                .andExpect(jsonPath("$.content[0].attempt_id").value(unrecognizedReasonAttemptId.toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total_pages").value(3));
    }

    @Test
    void catalogScopesPublishedVisibilityFiltersPagingAndMissingCurrentVersion() throws Exception {
        UUID own = create("THEORETICAL");
        UUID other = create("PRACTICAL");
        UUID otherAuthor = UUID.randomUUID();
        var foreign = challenges.findById(other).orElseThrow();
        foreign.setAuthorId(otherAuthor);
        challenges.saveAndFlush(foreign);
        http.perform(user(get(BASE), OWNER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));
        record(UUID.randomUUID(), other, ChallengeType.PRACTICAL);
        http.perform(user(patch(BASE + "/" + other + "/estado"), otherAuthor, "PROFESSOR")
                .content("{\"status\":\"PUBLISHED\"}")).andExpect(status().isOk());
        http.perform(user(get(BASE).param("status", "PUBLISHED"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(other.toString()));
        http.perform(service(get(BASE), "challenges.catalog.read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(other.toString()));
        http.perform(service(get(BASE).param("type", "PRACTICAL").param("difficulty", "MEDIUM"),
                "challenges.catalog.read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(other.toString()));
        http.perform(service(get(BASE).param("type", "THEORETICAL"), "challenges.catalog.read"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        var noVersion = challenges.findById(other).orElseThrow();
        noVersion.setCurrentVersion(null);
        challenges.saveAndFlush(noVersion);
        http.perform(service(get(BASE), "challenges.catalog.read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(0));
        String[][] invalidPages = {
            {"page", "-1", "page no puede ser negativo"},
            {"size", "0", "size debe ser al menos 1"},
            {"size", "101", "size no puede superar 100"}
        };
        for (String[] bad : invalidPages) {
            http.perform(service(get(BASE).param(bad[0], bad[1]), "challenges.catalog.read"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.violations[0].field").value(bad[0]))
                    .andExpect(jsonPath("$.violations[0].message").value(bad[2]))
                    .andExpect(jsonPath("$.violations[0].code").value((Object) null))
                    .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
        }
    }

    @Test
    void catalogRefinementsNarrowTheWholeCatalogBeforePagingAndNeverCrossAuthors() throws Exception {
        UUID recursion = create("THEORETICAL");
        UUID byDescription = create("PRACTICAL");
        UUID graphs = create("PRACTICAL");
        UUID foreign = create("PRACTICAL");
        describeVersion(recursion, "Recursion basica", "Ejercicio", true, "ref-recursion");
        describeVersion(byDescription, "Arboles", "Practica de RECURSION", false, null);
        describeVersion(graphs, "Grafos", null, true, "");
        describeVersion(foreign, "Recursion ajena", "x", true, "ref-foreign");
        UUID otherAuthor = UUID.randomUUID();
        var foreignChallenge = challenges.findById(foreign).orElseThrow();
        foreignChallenge.setAuthorId(otherAuthor);
        challenges.saveAndFlush(foreignChallenge);

        // The text matches the title or the description, ignoring case.
        http.perform(user(get(BASE).param("search", "recursion"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                        recursion.toString(), byDescription.toString())));
        http.perform(user(get(BASE).param("search", "  ARBOLES "), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(byDescription.toString()));

        // Paging happens after the filter, so the totals describe the filtered catalog.
        http.perform(user(get(BASE).param("search", "recursion").param("size", "1").param("page", "1"),
                        OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(2)).andExpect(jsonPath("$.content", hasSize(1)));

        // The other refinements.
        http.perform(user(get(BASE).param("mandatoryOnly", "false"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                        recursion.toString(), byDescription.toString(), graphs.toString())));
        http.perform(user(get(BASE).param("hasContent", "true"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(recursion.toString()));
        http.perform(user(get(BASE).param("hasContent", "false"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                        byDescription.toString(), graphs.toString())));
        http.perform(user(get(BASE).param("search", "recursion").param("mandatoryOnly", "false")
                        .param("hasContent", "true"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(recursion.toString()));

        // Reverse cases: nothing matches, wildcards are literal text, a blank search restricts nothing.
        for (String noMatch : new String[] {"zzz-no-title", "%", "_", "re_ursion"}) {
            http.perform(user(get(BASE).param("search", noMatch), OWNER, "PROFESSOR"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0))
                    .andExpect(jsonPath("$.total_pages").value(0)).andExpect(jsonPath("$.content").isEmpty());
        }
        http.perform(user(get(BASE).param("search", "   "), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(3));
        http.perform(user(get(BASE).param("mandatoryOnly", "false").param("hasContent", ""), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(3));

        // A professor never sees another author's challenge through the search; an admin does.
        http.perform(user(get(BASE).param("search", "ajena"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        http.perform(user(get(BASE).param("search", "ajena"), UUID.randomUUID(), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(foreign.toString()));

        // Existing filters keep composing with the new ones.
        http.perform(user(get(BASE).param("search", "recursion").param("type", "THEORETICAL"),
                        OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(recursion.toString()));
        http.perform(user(get(BASE).param("search", "recursion").param("status", "PUBLISHED"),
                        OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
    }

    private void describeVersion(UUID challengeId, String title, String description, boolean mandatory,
            String contentReference) {
        int updated = jdbc.update("""
                UPDATE challenge_version
                SET title = ?, description = ?, mandatory = ?, content_reference = ?
                WHERE challenge_id = ? AND version_number = 1
                """, title, description, mandatory, contentReference, challengeId);
        assertThat(updated).isEqualTo(1);
    }

    @Test
    void authoringParametersShowTheGlobalCoursesDefaultsToAuthorsOnly() throws Exception {
        String route = BASE + "/authoring-parameters";
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(4));

        http.perform(get(route)).andExpect(status().isUnauthorized());
        http.perform(user(get(route), UUID.randomUUID(), "STUDENT")).andExpect(status().isForbidden());
        http.perform(service(get(route), "challenges.catalog.read")).andExpect(status().isForbidden());
        for (String role : new String[] {"PROFESSOR", "ADMIN", "GESTOR"}) {
            http.perform(user(get(route), OWNER, role)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.max_retries").value(4))
                    .andExpect(jsonPath("$.xp_by_difficulty.easy").value(100))
                    .andExpect(jsonPath("$.xp_by_difficulty.hard").value(500))
                    .andExpect(jsonPath("$.xp_by_complexity.high").value(30))
                    .andExpect(jsonPath("$.quality_variation_percent").value(15))
                    .andExpect(jsonPath("$.ai_adjustment_percent").value(20))
                    .andExpect(jsonPath("$.versions['PAR-13']").value(1))
                    .andExpect(jsonPath("$.maxRetries").doesNotExist());
        }
    }

    @Test
    void authoringParametersAnswerUnavailableWhileCoursesHasNotAnswered() throws Exception {
        when(parameters.current()).thenThrow(new CourseServiceUnavailableException());

        http.perform(user(get(BASE + "/authoring-parameters"), OWNER, "PROFESSOR"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
    }

    @Test
    void authoringParametersDoNotChangeWhatTheEngineValidatesOnWrite() throws Exception {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(1));

        http.perform(user(get(BASE + "/authoring-parameters"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.max_retries").value(1));
        String tooManyRetries = """
                {"title":"New","type":"PRACTICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(tooManyRetries))
                .andExpect(status().isBadRequest());
        assertThat(challenges.count()).isZero();
    }

    @Test
    void practicalAuthoringRequiresMsAndRejectsWrongTypeOrArchived() throws Exception {
        UUID practical = create("PRACTICAL");
        String authoringResponse = http.perform(practicalService(
                get(BASE + "/" + practical + "/practical-authoring-context")
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.challenge_id").value(practical.toString()))
                .andExpect(jsonPath("$.author_id").value(OWNER.toString()))
                .andExpect(jsonPath("$.type").value("PRACTICAL"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.title").value("Title"))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.current_version").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(authoringResponse, "$")).containsOnlyKeys("challenge_id",
                "author_id", "type", "status", "title", "difficulty", "current_version", "course_cohort_id");
        http.perform(user(get(BASE + "/" + practical + "/practical-authoring-context")
                .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID), OWNER, "PROFESSOR"))
                .andExpect(status().isForbidden());
        http.perform(get(BASE + "/" + practical + "/practical-authoring-context")
                .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isUnauthorized());
        UUID theory = create("THEORETICAL");
        http.perform(practicalService(get(BASE + "/" + theory + "/practical-authoring-context")
                .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID)))
                .andExpect(status().isNotFound());
        http.perform(user(patch(BASE + "/" + practical + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isOk());
        http.perform(practicalService(get(BASE + "/" + practical + "/practical-authoring-context")
                .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID)))
                .andExpect(status().isNotFound());
        http.perform(service(get(BASE).param("status", "ARCHIVED"), "challenges.catalog.read"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        http.perform(service(get(BASE).param("status", "ARCHIVED").param("includeArchived", "true"),
                "challenges.catalog.read")).andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        http.perform(user(get(BASE).param("status", "ARCHIVED").param("includeArchived", "true"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1));
    }

    @Test
    void serviceCatalogListsOnlyPublishedWhileProfessorAndAdminKeepTheirView() throws Exception {
        UUID draft = create("THEORETICAL");
        UUID published = create("THEORETICAL");
        material(published, "material");
        publish(published).andExpect(status().isOk());
        UUID archived = create("THEORETICAL");
        material(archived, "material");
        publish(archived).andExpect(status().isOk());
        http.perform(user(patch(BASE + "/" + archived + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isOk());
        UUID foreign = create("PRACTICAL");
        UUID otherAuthor = UUID.randomUUID();
        ChallengeEntity foreignChallenge = challenges.findById(foreign).orElseThrow();
        foreignChallenge.setAuthorId(otherAuthor);
        challenges.saveAndFlush(foreignChallenge);
        record(UUID.randomUUID(), foreign, ChallengeType.PRACTICAL);
        http.perform(user(patch(BASE + "/" + foreign + "/estado"), otherAuthor, "PROFESSOR")
                .content("{\"status\":\"PUBLISHED\"}")).andExpect(status().isOk());
        String scope = "challenges.catalog.read";

        for (MockHttpServletRequestBuilder request : List.of(get(BASE), get(BASE).param("status", "PUBLISHED"),
                get(BASE).param("includeArchived", "true"))) {
            http.perform(service(request, scope)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total_elements").value(2))
                    .andExpect(jsonPath("$.content[*].status").value(everyItem(is("PUBLISHED"))))
                    .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                            published.toString(), foreign.toString())));
        }
        http.perform(service(get(BASE).param("status", "DRAFT").param("page", "2").param("size", "5"), scope))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value(hasSize(0)))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.total_elements").value(0)).andExpect(jsonPath("$.total_pages").value(0));
        http.perform(service(get(BASE).param("status", "ARCHIVED").param("includeArchived", "true"), scope))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        http.perform(service(get(BASE).param("type", "PRACTICAL"), scope)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(foreign.toString()));
        http.perform(service(get(BASE).param("size", "1").param("page", "1"), scope))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.total_pages").value(2));
        http.perform(service(get(BASE), "other.scope")).andExpect(status().isForbidden());
        http.perform(user(get(BASE), UUID.randomUUID(), "STUDENT")).andExpect(status().isForbidden());
        http.perform(get(BASE)).andExpect(status().isUnauthorized());

        http.perform(user(get(BASE), OWNER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                        draft.toString(), published.toString())));
        http.perform(user(get(BASE).param("status", "DRAFT"), OWNER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(draft.toString()));
        http.perform(user(get(BASE).param("includeArchived", "true"), OWNER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(3));
        http.perform(user(get(BASE).param("status", "PUBLISHED"), OWNER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2));
        UUID admin = UUID.randomUUID();
        http.perform(user(get(BASE), admin, "ADMIN")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder(
                        draft.toString(), published.toString(), foreign.toString())));
        http.perform(user(get(BASE).param("includeArchived", "true"), admin, "ADMIN")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(4));
    }

    @Test
    void catalogLookupReturnsOnlyPublishedChallengesToCatalogServices() throws Exception {
        String route = BASE + "/catalog/lookup";
        String scope = "challenges.catalog.read";
        UUID draft = create("THEORETICAL");
        UUID published = create("THEORETICAL");
        material(published, "material");
        publish(published).andExpect(status().isOk());
        UUID archived = create("THEORETICAL");
        material(archived, "material");
        publish(archived).andExpect(status().isOk());
        http.perform(user(patch(BASE + "/" + archived + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"ARCHIVED\"}")).andExpect(status().isOk());
        String ids = ids(draft, published, archived, UUID.randomUUID(), published);

        http.perform(service(post(route).contentType("application/json").content(ids), scope))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").value(hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(published.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$.items[0].title").value("Title"));
        http.perform(service(post(route).contentType("application/json").content(ids(draft)), scope))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").value(hasSize(0)));
    }

    @Test
    void catalogLookupRequiresTheCatalogScopeAndRejectsPeople() throws Exception {
        String route = BASE + "/catalog/lookup";
        String body = ids(UUID.randomUUID());
        http.perform(post(route).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        http.perform(service(post(route).contentType("application/json").content(body), "other.scope"))
                .andExpect(status().isForbidden());
        for (String role : new String[] {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"}) {
            http.perform(user(post(route), OWNER, role).content(body)).andExpect(status().isForbidden());
        }
    }

    @Test
    void catalogLookupAcceptsUpToOneHundredIdsAndRejectsEveryOtherShape() throws Exception {
        String route = BASE + "/catalog/lookup";
        String scope = "challenges.catalog.read";
        List<UUID> hundred = Stream.generate(UUID::randomUUID).limit(100).toList();
        http.perform(service(post(route).contentType("application/json").content(ids(hundred.toArray(UUID[]::new))),
                scope)).andExpect(status().isOk()).andExpect(jsonPath("$.items").value(hasSize(0)));
        List<UUID> tooMany = new ArrayList<>(hundred);
        tooMany.add(UUID.randomUUID());
        for (String bad : new String[] {ids(tooMany.toArray(UUID[]::new)), "{\"ids\":[]}", "{\"ids\":null}", "{}",
                "{\"ids\":[\"not-a-uuid\"]}", "{\"ids\":[null]}", "{\"ids\":[\"" + UUID.randomUUID() + "\",\"x\"]}"}) {
            http.perform(service(post(route).contentType("application/json").content(bad), scope))
                    .andExpect(status().isBadRequest());
        }
    }

    private static String ids(UUID... ids) {
        return "{\"ids\":[" + Arrays.stream(ids).map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(",")) + "]}";
    }

    private MockHttpServletRequestBuilder service(MockHttpServletRequestBuilder request, String scope) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "content-service")
                .header(IdentityHeaders.SERVICE_SCOPES, scope);
    }

    @Test
    void draftOverwriteNoOpPublishedSnapshotsAndAttemptPinning() throws Exception {
        UUID id = create("THEORETICAL");
        ChallengeVersionEntity initial = current(id);
        // The draft save renumbers its single snapshot (1 → 2) so a stale base_version is rejected.
        edit(id, 70, 1).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(2));
        assertThat(current(id).getId()).isEqualTo(initial.getId());
        assertThat(current(id).getChangedFields()).isEmpty();
        material(id, "material");
        publish(id).andExpect(status().isOk());
        UUID student = UUID.randomUUID();
        AttemptEntity pinned = attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).studentId(student)
                .challengeId(id).challengeVersionId(initial.getId()).courseCohortId(UUID.randomUUID()).attemptNumber(1)
                .status(AttemptStatus.STARTED).authorizationRef("authorization").startedAt(LocalDateTime.now())
                .createdBy(student).createdAt(LocalDateTime.now()).build());
        edit(id, 70, 2).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(2));
        edit(id, 80, 2).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(3));
        ChallengeVersionEntity next = current(id);
        assertThat(next.getTitle()).isEqualTo(initial.getTitle());
        assertThat(next.getContentReference()).isEqualTo("material");
        assertThat(next.getApprovalThreshold()).isEqualTo(80);
        assertThat(versions.findById(attempts.findById(pinned.getId()).orElseThrow().getChallengeVersionId())
                .orElseThrow().getApprovalThreshold()).isEqualTo(70);
        AttemptEntity pinnedToCurrent = attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(UUID.randomUUID()).challengeId(id).challengeVersionId(next.getId())
                .courseCohortId(UUID.randomUUID()).attemptNumber(1).status(AttemptStatus.COMPLETED)
                .authorizationRef("authorization-current").startedAt(LocalDateTime.now())
                .createdBy(UUID.randomUUID()).createdAt(LocalDateTime.now()).build());
        edit(id, 80, 2).andExpect(status().isConflict()).andExpect(jsonPath("$.type").value(
                "https://tpi.utn.frc/errors/edit-conflict"));
        edit(id, 90, 3).andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(4));
        assertThat(attempts.findById(pinnedToCurrent.getId()).orElseThrow().getChallengeVersionId())
                .isEqualTo(next.getId());
        assertThat(versions.findById(attempts.findById(pinnedToCurrent.getId()).orElseThrow()
                .getChallengeVersionId()).orElseThrow().getApprovalThreshold()).isEqualTo(80);
        assertThat(versions.findById(initial.getId()).orElseThrow().getCreatedAt())
                .isEqualTo(initial.getCreatedAt());
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].changed_fields[0]").value("APPROVAL_THRESHOLD"))
                .andExpect(jsonPath("$[2].version_number").value(2));
    }

    @Test
    void editedVersionHistoryAndNumberedLookupReturnCompleteOrderedFields() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        publish(id).andExpect(status().isOk());
        ChallengeVersionEntity initial = current(id);
        LocalDateTime challengeCreatedAt = challenges.findById(id).orElseThrow().getCreatedAt();
        UUID administrator = UUID.randomUUID();
        http.perform(user(put(BASE + "/" + id), administrator, "ADMIN").content("""
                {"title":"Changed","description":"Instructions","difficulty":"ADVANCED",
                 "retries":4,"approval_threshold":75,"base_version":1}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("retries"))
                .andExpect(jsonPath("$.violations[0].message").value("retries debe estar entre 0 y 3, vino 4"))
                .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
        assertThat(challenges.findById(id).orElseThrow().getCurrentVersion()).isEqualTo(1);
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);
        String update = """
                {"title":"Changed","description":"Instructions","difficulty":"ADVANCED",
                 "retries":3,"approval_threshold":75,"base_version":1}
                """;
        String response = http.perform(user(put(BASE + "/" + id), administrator, "ADMIN").content(update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.author_id").value(OWNER.toString()))
                .andExpect(jsonPath("$.type").value("THEORETICAL"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.incomplete").value(false))
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.title").value("Changed"))
                .andExpect(jsonPath("$.description").value("Instructions"))
                .andExpect(jsonPath("$.difficulty").value("ADVANCED"))
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.retries").value(3))
                .andExpect(jsonPath("$.approval_threshold").value(75))
                .andExpect(jsonPath("$.due_date").value(nullValue()))
                .andExpect(jsonPath("$.content_reference").value("material"))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> editedFields = JsonPath.read(response, "$");
        assertThat(editedFields).containsOnlyKeys("id", "author_id", "type", "status", "incomplete", "current_version",
                "title", "description", "difficulty", "mandatory", "retries", "approval_threshold", "due_date",
                "content_reference", "created_at", "settings", "opens_at", "auto_publish", "course_cohort_id",
                "can_read_content", "can_edit_content");
        assertThat(JsonPath.<Boolean>read(response, "$.auto_publish")).isTrue();
        assertThat(LocalDateTime.parse((String) editedFields.get("created_at"))).isEqualTo(challengeCreatedAt);

        MvcResult history = http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].version_number").value(2))
                .andExpect(jsonPath("$[0].title").value("Changed"))
                .andExpect(jsonPath("$[0].description").value("Instructions"))
                .andExpect(jsonPath("$[0].difficulty").value("ADVANCED"))
                .andExpect(jsonPath("$[0].mandatory").value(nullValue()))
                .andExpect(jsonPath("$[0].due_date").value(nullValue()))
                .andExpect(jsonPath("$[0].retries").value(3))
                .andExpect(jsonPath("$[0].approval_threshold").value(75))
                .andExpect(jsonPath("$[0].content_reference").value("material"))
                .andExpect(jsonPath("$[0].created_by").value(administrator.toString()))
                .andExpect(jsonPath("$[0].created_at").isNotEmpty())
                .andExpect(jsonPath("$[1].version_number").value(1))
                .andExpect(jsonPath("$[1].description").value((Object) null))
                .andExpect(jsonPath("$[1].content_reference").value("material"))
                .andExpect(jsonPath("$[1].changed_fields").isEmpty())
                .andReturn();
        String historyBody = history.getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(historyBody, "$[0].changed_fields"))
                .containsExactly("TITLE", "DESCRIPTION", "DIFFICULTY", "RETRIES", "APPROVAL_THRESHOLD");
        assertThat(JsonPath.<List<String>>read(historyBody, "$[0].changed_fields"))
                .doesNotContain("MANDATORY", "DUE_DATE");
        Map<String, Object> latestVersion = JsonPath.read(historyBody, "$[0]");
        assertThat(latestVersion).containsOnlyKeys("id", "version_number", "title", "description", "difficulty",
                "mandatory", "retries", "approval_threshold", "due_date", "content_reference", "changed_fields",
                "created_by", "created_at", "settings");
        assertThat(latestVersion).containsEntry("created_by", administrator.toString());

        String firstVersionResponse = http.perform(user(get(BASE + "/" + id + "/versiones/1"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(initial.getId().toString()))
                .andExpect(jsonPath("$.version_number").value(1)).andExpect(jsonPath("$.title").value("Title"))
                .andExpect(jsonPath("$.description").value((Object) null))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.due_date").value(nullValue()))
                .andExpect(jsonPath("$.retries").value(2))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.content_reference").value("material"))
                .andExpect(jsonPath("$.changed_fields").isEmpty())
                .andExpect(jsonPath("$.created_by").value(OWNER.toString()))
                .andExpect(jsonPath("$.created_at").isNotEmpty()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(firstVersionResponse, "$")).containsOnlyKeys("id",
                "version_number", "title", "description", "difficulty", "mandatory", "retries",
                "approval_threshold", "due_date", "content_reference", "changed_fields", "created_by", "created_at",
                "settings");
        ChallengeVersionEntity current = current(id);
        assertThat(current.getCreatedAt()).isAfter(initial.getCreatedAt());
        assertThat(current.getCreatedBy()).isEqualTo(administrator);
    }

    @Test
    void timeLimitChangeOnPublishedChallengeCreatesNewVersionWithChangedField() throws Exception {
        UUID id = create("THEORETICAL");
        edit(id, 60, 1).andExpect(status().isOk());
        material(id, "material");
        publish(id).andExpect(status().isOk());
        String update = """
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"base_version":1,
                 "settings":{"time_limit_minutes":30}}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.settings.time_limit_minutes").value(30))
                .andExpect(jsonPath("$.settings.on_time_limit").value("SUBMIT"));

        MvcResult history = http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].version_number").value(2))
                .andExpect(jsonPath("$[0].settings.time_limit_minutes").value(30))
                .andExpect(jsonPath("$[0].changed_fields[0]").value("TIME_LIMIT_MINUTES"))
                .andReturn();
        String historyBody = history.getResponse().getContentAsString();
        // The theoretical SUBMIT default is materialized as a versioned setting.
        assertThat(JsonPath.<List<String>>read(historyBody, "$[0].changed_fields"))
                .containsExactly("TIME_LIMIT_MINUTES", "ON_TIME_LIMIT");
    }

    @Test
    void correctionReleaseChangeOnPublishedChallengeCreatesNewVersion() throws Exception {
        UUID id = create("THEORETICAL");
        edit(id, 60, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.correction_release").value("ON_PASS"));
        material(id, "material");
        publish(id).andExpect(status().isOk());
        String update = """
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"base_version":1,
                 "settings":{"correction_release":"AFTER_NODE_CLOSE"}}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.settings.correction_release").value("AFTER_NODE_CLOSE"));
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].settings.correction_release").value("AFTER_NODE_CLOSE"))
                .andExpect(jsonPath("$[0].changed_fields[0]").value("CORRECTION_RELEASE"))
                .andExpect(jsonPath("$[0].changed_fields.length()").value(1))
                .andExpect(jsonPath("$[1].settings.correction_release").value("ON_PASS"));
    }

    @Test
    void catalogStaysAgnosticOnCreateAndEdit() throws Exception {
        UUID id = create("THEORETICAL");
        assertThat(current(id).getMandatory()).isNull();
        assertThat(current(id).getDueDate()).isNull();

        material(id, "material");
        publish(id).andExpect(status().isOk());

        edit(id, 70, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.due_date").value(nullValue()));
        assertThat(current(id).getMandatory()).isNull();
        assertThat(current(id).getDueDate()).isNull();

        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mandatory").value(nullValue()))
                .andExpect(jsonPath("$[0].due_date").value(nullValue()))
                .andExpect(jsonPath("$[1].mandatory").value(nullValue()))
                .andExpect(jsonPath("$[1].due_date").value(nullValue()))
                .andExpect(jsonPath("$[0].changed_fields").value(not(hasItem("DUE_DATE"))))
                .andExpect(jsonPath("$[0].changed_fields").value(not(hasItem("MANDATORY"))));
    }

    @Test
    void editWithoutDueDateNorMandatorySucceedsAndStaysAgnostic() throws Exception {
        UUID id = create("PRACTICAL");
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Changed","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"base_version":1}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Changed"))
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.due_date").value(nullValue()));
        ChallengeVersionEntity updated = current(id);
        assertThat(updated.getTitle()).isEqualTo("Changed");
        assertThat(updated.getMandatory()).isNull();
        assertThat(updated.getDueDate()).isNull();
    }

    @Test
    void createWithoutDueDateNorMandatorySucceedsAsAgnostic() throws Exception {
        String creation = """
                {"title":"Title","description":null,"type":"PRACTICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(creation))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.due_date").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(current(id).getMandatory()).isNull();
        assertThat(current(id).getDueDate()).isNull();
    }

    @Test
    void legacyDueDatesRemainVisibleWhileNewVersionsStayAgnostic() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        publish(id).andExpect(status().isOk());
        int legacy = jdbc.update("UPDATE challenge_version SET mandatory = ?, due_date = ?"
                + " WHERE challenge_id = ? AND version_number = 1",
                true, LocalDateTime.parse("2030-06-01T12:00:00"), id);
        assertThat(legacy).isEqualTo(1);
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mandatory").value(true))
                .andExpect(jsonPath("$[0].due_date").value("2030-06-01T12:00:00"));
        edit(id, 70, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.mandatory").value(nullValue()))
                .andExpect(jsonPath("$.due_date").value(nullValue()));
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mandatory").value(nullValue()))
                .andExpect(jsonPath("$[0].due_date").value(nullValue()))
                .andExpect(jsonPath("$[1].mandatory").value(true))
                .andExpect(jsonPath("$[1].due_date").value("2030-06-01T12:00:00"));
    }

    @Test
    void descriptionAcceptsUpTo20000CharactersOnCreateAndEdit() throws Exception {
        String creation = """
                {"title":"Title","description":"%s","type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        String longest = "<p>" + "d".repeat(19993) + "</p>";
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR")
                        .content(creation.formatted(longest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value(longest))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(creation.formatted(longest + "d")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("description"))
                .andExpect(jsonPath("$.violations[0].message").value("description must not exceed 20000 characters"));

        String edit = """
                {"title":"Title","description":"%s","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"base_version":1}
                """;
        String edited = "<p>" + "e".repeat(19993) + "</p>";
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(edit.formatted(edited)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(edited));
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(edit.formatted(edited + "e")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("description"))
                .andExpect(jsonPath("$.violations[0].message").value("description must not exceed 20000 characters"));
        assertThat(current(id).getDescription()).isEqualTo(edited);
    }

    @Test
    void settingsPersistOnCreateSurviveEditsWithoutThemAndVersionEveryReplacedOption() throws Exception {
        String body = """
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":6,
                 "settings":{"grading_mode":"MIXED","max_score":10,
                             "threshold_inclusive":false,"items_allowed":false,"coins":200}}
                """;
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settings.grading_mode").value("MIXED"))
                .andExpect(jsonPath("$.settings.max_score").value(10))
                .andExpect(jsonPath("$.settings.threshold_inclusive").value(true))
                .andExpect(jsonPath("$.settings.items_allowed").value(false))
                .andExpect(jsonPath("$.settings.coins").value(200))
                .andExpect(jsonPath("$.settings.late_policy").value("ACCEPT"))
                .andExpect(jsonPath("$.settings.allowed_item_effects").isEmpty())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(current(id).getMaxScore()).isEqualTo(10);
        assertThat(current(id).getItemsAllowed()).isFalse();
        edit(id, 6, 1).andExpect(status().isOk());
        material(id, "material");
        publish(id).andExpect(status().isOk());

        String withoutSettings = """
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":6,"base_version":1}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(withoutSettings))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(1))
                .andExpect(jsonPath("$.settings.max_score").value(10))
                .andExpect(jsonPath("$.settings.coins").value(200));

        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":11,"base_version":1}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("approval_threshold"))
                .andExpect(jsonPath("$.violations[0].message")
                        .value("approval_threshold debe estar entre 0 y 10, vino 11"));
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":6,"base_version":1,
                 "settings":{"late_policy":"ACCEPT_WITH_PENALTY"}}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("settings.late_penalty_percent"))
                .andExpect(jsonPath("$.violations[0].message")
                        .value("settings.late_penalty_percent is required with ACCEPT_WITH_PENALTY"));
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);

        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"base_version":1,
                 "settings":{"grading_mode":"MANUAL"}}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.settings.grading_mode").value("MANUAL"))
                .andExpect(jsonPath("$.settings.max_score").value(100))
                .andExpect(jsonPath("$.settings.coins").value((Object) null));
        String history = http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].settings.max_score").value(10))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(history, "$[0].changed_fields")).containsExactly("APPROVAL_THRESHOLD",
                "GRADING_MODE", "MAX_SCORE", "COINS");
    }

    // Angular authoring form contract (challenge-create-page + challenge-settings-form)

    // The settings block the form sends: every option it knows, including the ones it never edits
    // and whose loaded value it carries over, because a PUT replaces the whole block.
    private static final String FORM_SETTINGS = """
            {"late_policy":"ACCEPT","late_penalty_percent":null,
             "time_limit_minutes":45,"on_time_limit":"MARK_LATE","cooldown_minutes":10,
             "grading_mode":"AUTOMATIC","max_score":100,"threshold_inclusive":false,
             "score_rounding":"HALF_UP","counted_attempt":"BEST",
             "coins":50,"xp":300,"quality_variation_enabled":true,
             "ai_adjustment_enabled":true,"items_allowed":true,
             "allowed_item_effects":["SHIELD"],"max_items_per_attempt":1,
             "llm_allowed":true,"results_visibility":"ON_CORRECTION"}
            """;

    @Test
    void angularAuthoringFormRoundTripsEveryFieldItSends() throws Exception {
        // The form sends zone-less wall-clock dates on the edit; creation no longer accepts them.
        String creation = """
                {"title":"Práctica 1","description":"Resolvé el ejercicio","type":"PRACTICAL",
                 "difficulty":"MEDIUM","retries":2,"approval_threshold":60,
                 "settings":%s}
                """.formatted(FORM_SETTINGS);
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(creation))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Práctica 1"))
                .andExpect(jsonPath("$.description").value("Resolvé el ejercicio"))
                .andExpect(jsonPath("$.type").value("PRACTICAL"))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.retries").value(2))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.due_date").value((Object) null))
                .andExpect(jsonPath("$.opens_at").value((Object) null))
                .andExpect(jsonPath("$.current_version").value(1))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.settings.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.settings.on_time_limit").value("MARK_LATE"))
                .andExpect(jsonPath("$.settings.cooldown_minutes").value(10))
                .andExpect(jsonPath("$.settings.counted_attempt").value("BEST"))
                .andExpect(jsonPath("$.settings.coins").value(50))
                .andExpect(jsonPath("$.settings.xp").value(300))
                .andExpect(jsonPath("$.settings.xp_semantics").value("MAX_PROPORTIONAL"))
                .andExpect(jsonPath("$.settings.items_allowed").value(true))
                .andExpect(jsonPath("$.settings.allowed_item_effects[0]").value("SHIELD"))
                .andExpect(jsonPath("$.settings.max_items_per_attempt").value(1))
                .andExpect(jsonPath("$.settings.results_visibility").value("ON_CORRECTION"))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(current(id).getXp()).isEqualTo(300);

        // The identity lookup of the edit page carries no academic content by design.
        http.perform(user(get(BASE + "/" + id), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PRACTICAL"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.current_version").value(1))
                .andExpect(jsonPath("$.title").doesNotExist());
        http.perform(user(get(BASE + "/" + id + "/opening"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opens_at").value((Object) null));
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Práctica 1"))
                .andExpect(jsonPath("$[0].due_date").value((Object) null))
                .andExpect(jsonPath("$[0].settings.coins").value(50));

        // An edit always re-sends the whole block, so no option the form does not edit is lost.
        // A draft still overwrites its single snapshot, but the save renumbers it so the next
        // editor holding an old base_version is rejected instead of silently overwriting.
        String edit = """
                {"title":"Práctica 1","description":"Resolvé el ejercicio","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":70,
                 "due_date":"2099-12-31T23:59","opens_at":"2099-12-30T00:00",
                 "settings":%s,"base_version":1}
                """.formatted(FORM_SETTINGS);
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(edit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.approval_threshold").value(70))
                .andExpect(jsonPath("$.due_date").value("2099-12-31T23:59:00"))
                .andExpect(jsonPath("$.settings.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.settings.coins").value(50))
                .andExpect(jsonPath("$.settings.xp").value(300))
                .andExpect(jsonPath("$.settings.max_score").value(100));
        assertThat(current(id).getXp()).isEqualTo(300);

        // Practical content is confirmed by Tema 05 through the receipt, never by this endpoint.
        record(UUID.randomUUID(), id, ChallengeType.PRACTICAL);
        // With a future opening date the detail page asks, and SCHEDULED keeps it closed.
        http.perform(user(patch(BASE + "/" + id + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"PUBLISHED\",\"opening\":\"SCHEDULED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        http.perform(user(get(BASE + "/" + id + "/opening"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opens_at").value("2099-12-30T00:00:00"));

        // Saving a published challenge snapshots it, still carrying the untouched options.
        // The draft save already moved current_version to 2, so this edit carries base_version 2.
        String publishedEdit = """
                {"title":"Práctica 1","description":"Resolvé el ejercicio","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":80,
                 "due_date":"2099-12-31T23:59","opens_at":"2099-12-30T00:00",
                 "settings":%s,"base_version":2}
                """.formatted(FORM_SETTINGS);
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(publishedEdit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(3))
                .andExpect(jsonPath("$.approval_threshold").value(80))
                .andExpect(jsonPath("$.settings.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.settings.coins").value(50))
                .andExpect(jsonPath("$.settings.xp").value(300))
                .andExpect(jsonPath("$.settings.max_score").value(100));
        assertThat(current(id).getChangedFields()).contains(VersionedField.APPROVAL_THRESHOLD);
        assertThat(current(id).getXp()).isEqualTo(300);
    }

    @Test
    void legacyAuthoringRequestsStillSendingTheRetiredRetryPenaltyAreAcceptedAndIgnoreIt() throws Exception {
        // Removing retry_penalty_percent is a contract change: clients built against the previous
        // form keep sending it, so the engine must accept the request and ignore the value.
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                {"title":"Legado","description":null,"type":"THEORETICAL",
                 "difficulty":"MEDIUM","retries":0,"approval_threshold":60,
                 "settings":{"retry_penalty_percent":40}}
                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settings.retry_penalty_percent").doesNotExist())
                .andExpect(jsonPath("$.settings.counted_attempt").value("BEST"))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(current(id).getChangedFields()).isEmpty();

        // The published edit snapshots a new version and records the options that differ: the
        // retired field must not appear among them.
        material(id, "material");
        publish(id).andExpect(status().isOk());
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Legado","description":null,"difficulty":"MEDIUM",
                 "retries":0,"approval_threshold":60,"base_version":1,
                 "settings":{"counted_attempt":"LAST","retry_penalty_percent":40}}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.settings.counted_attempt").value("LAST"))
                .andExpect(jsonPath("$.settings.retry_penalty_percent").doesNotExist());
        assertThat(current(id).getChangedFields()).containsExactly(VersionedField.COUNTED_ATTEMPT);
    }

    @Test
    void creationIgnoresTheDatesAndAPastDeadlineIsRefusedOnTheEdit() throws Exception {
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                {"title":"Sin apertura","description":null,"type":"THEORETICAL",
                 "difficulty":"MEDIUM","retries":2,"approval_threshold":60,
                 "opens_at":"2020-01-01T00:00:00","due_date":"2099-12-31T23:59","settings":%s}
                """.formatted(FORM_SETTINGS)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.opens_at").value((Object) null))
                .andExpect(jsonPath("$.due_date").value((Object) null))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isNull();
        assertThat(current(id).getDueDate()).isNull();

        // The academic dates are no longer accepted on creation, but the edit still validates them.
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Vencida","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,
                 "due_date":"2020-01-01T23:59","base_version":1}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("due_date"));
    }

    @Test
    void formSaveKeepsAnLlmComplexityTheAuthoringScreenCannotExpress() throws Exception {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global());
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,
                 "settings":{"llm_allowed":true,"llm_complexity":"high"}}
                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settings.llm_complexity").value("high"))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));

        // The form sends the whole block without this option, so an unrelated save must keep it.
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":70,"base_version":1,
                 "settings":%s}
                """.formatted(FORM_SETTINGS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_threshold").value(70))
                .andExpect(jsonPath("$.settings.llm_complexity").value("high"));
        assertThat(current(id).getLlmComplexity()).isEqualTo("high");

        // Switching the LLM variant off is what clears an option nobody can edit yet.
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":70,"base_version":2,
                 "settings":{"llm_allowed":false}}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.llm_complexity").value((Object) null));
        assertThat(current(id).getLlmComplexity()).isNull();
    }

    @Test
    void publishedEditRejectsBothWriteRangeBoundariesWithoutChangingSnapshots() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        publish(id).andExpect(status().isOk());
        ChallengeEntity published = challenges.findById(id).orElseThrow();
        ChallengeVersionEntity initial = current(id);
        Object[][] invalidEdits = {
            {5, 60, "retries", "5", "retries debe estar entre 0 y 3, vino 5"},
            {2, 101, "approval_threshold", "101", "approval_threshold debe estar entre 0 y 100, vino 101"}
        };
        for (Object[] invalid : invalidEdits) {
            String update = """
                    {"title":"Changed","description":"Instructions","difficulty":"ADVANCED",
                     "retries":%d,"approval_threshold":%d,"base_version":1}
                    """.formatted(invalid[0], invalid[1]);
            http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(update))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.violations[0].field").value(invalid[2]))
                    .andExpect(jsonPath("$.violations[0].message").value(invalid[4]))
                    .andExpect(jsonPath("$.violations[0].code").value((Object) null))
                    .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
            ChallengeEntity unchanged = challenges.findById(id).orElseThrow();
            assertThat(unchanged.getStatus().name()).isEqualTo("PUBLISHED");
            assertThat(unchanged.getCurrentVersion()).isEqualTo(1);
            assertThat(unchanged.getUpdatedAt()).isEqualTo(published.getUpdatedAt());
            assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);
            ChallengeVersionEntity unchangedVersion = current(id);
            assertThat(unchangedVersion.getId()).isEqualTo(initial.getId());
            assertThat(unchangedVersion.getCreatedAt()).isEqualTo(initial.getCreatedAt());
            assertThat(unchangedVersion.getApprovalThreshold()).isEqualTo(60);
            assertThat(unchangedVersion.getRetries()).isEqualTo(2);
        }
    }

    @Test
    void creationAndPublishedEditingFollowPar13WithoutRevalidatingHistoricalVersions() throws Exception {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(1));
        String creation = """
                {"title":"Title","type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(creation))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("retries"))
                .andExpect(jsonPath("$.violations[0].message").value("retries debe estar entre 0 y 1, vino 2"));
        assertThat(challenges.count()).isZero();
        assertThat(versions.count()).isZero();

        when(parameters.current()).thenReturn(CourseParametersFixtures.global(5));
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR")
                        .content(creation.replace("\"retries\":2", "\"retries\":4")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.retries").value(4))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(current(id).getRetries()).isEqualTo(4);
        material(id, "material");
        publish(id).andExpect(status().isOk());

        String update = """
                {"title":"Title","difficulty":"MEDIUM",
                 "retries":5,"approval_threshold":60,"base_version":1}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.retries").value(5));
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(1));
        edit(id, 70, 2).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("retries"));

        assertThat(challenges.findById(id).orElseThrow().getCurrentVersion()).isEqualTo(2);
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id))
                .extracting(ChallengeVersionEntity::getRetries).containsExactly(5, 4);
        http.perform(user(get(BASE + "/" + id + "/versiones"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].retries").value(5))
                .andExpect(jsonPath("$[1].retries").value(4));
    }

    @Test
    void unavailableCoursesDefaultsRejectCreationAndEditingWith503WithoutWrites() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        publish(id).andExpect(status().isOk());
        ChallengeVersionEntity initial = current(id);
        when(parameters.current()).thenThrow(new CourseServiceUnavailableException());

        String creation = """
                {"title":"New","type":"PRACTICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(creation))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
        edit(id, 70, 1).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));

        assertThat(challenges.count()).isEqualTo(1);
        assertThat(versions.count()).isEqualTo(1);
        assertThat(current(id).getId()).isEqualTo(initial.getId());
        assertThat(current(id).getApprovalThreshold()).isEqualTo(initial.getApprovalThreshold());
        assertThat(challenges.findById(id).orElseThrow().getCurrentVersion()).isEqualTo(1);
    }

    @Test
    void publicationRollbackDoesNotLeaveHttpConfirmationOrMaterial() throws Exception {
        UUID id = create("THEORETICAL");
        ChallengeVersionEntity row = current(id);
        row.setContentReference(" ");
        versions.saveAndFlush(row);
        publish(id).andExpect(status().isConflict());
        assertThat(receipts.existsById(id)).isFalse();
        assertThat(current(id).getContentReference()).isEqualTo(" ");
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
    }

    @Test
    void firstContentReceiptsAreIdempotentAndDoNotPublish() throws Exception {
        UUID id = create("PRACTICAL");
        UUID event = UUID.randomUUID();
        publish(id).andExpect(status().isConflict());
        ChallengeVersionEntity unconfirmed = current(id);
        unconfirmed.setContentReference("unconfirmed-material");
        versions.saveAndFlush(unconfirmed);
        publish(id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/incomplete-challenge"))
                .andExpect(jsonPath("$.detail").value("The challenge is incomplete and cannot be published."))
                .andExpect(jsonPath("$.params.reason").value("PRACTICAL_CONTENT_NOT_CONFIRMED"));
        assertThat(receipts.findById(id)).isEmpty();
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
        assertThat(current(id).getContentReference()).isEqualTo("unconfirmed-material");
        unconfirmed.setContentReference(null);
        versions.saveAndFlush(unconfirmed);
        record(event, id, ChallengeType.PRACTICAL);
        record(event, id, ChallengeType.PRACTICAL);
        assertThat(current(id).getContentReference()).isEqualTo(id.toString());
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
        assertThatThrownBy(() -> record(UUID.randomUUID(), id, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> record(event, id, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);
        publish(id).andExpect(status().isOk());
        record(event, id, ChallengeType.PRACTICAL);
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
    }

    @Test
    void latePracticalContentForPublishedChallengeRecordsReceiptWithoutChangingStatus() throws Exception {
        UUID id = create("PRACTICAL");
        UUID event = UUID.randomUUID();
        ChallengeEntity challenge = challenges.findById(id).orElseThrow();
        challenge.setStatus(ChallengeStatus.PUBLISHED);
        challenges.saveAndFlush(challenge);
        int version = challenge.getCurrentVersion();

        record(event, id, ChallengeType.PRACTICAL);
        record(event, id, ChallengeType.PRACTICAL);

        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenges.findById(id).orElseThrow().getCurrentVersion()).isEqualTo(version);
    }

    @Test
    void contentReceiptRejectsNullIdentityAndMissingChallengeWithoutWrites() throws Exception {
        UUID id = create("PRACTICAL");
        UUID event = UUID.randomUUID();
        assertThatThrownBy(() -> record(null, id, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid content event");
        assertThatThrownBy(() -> record(event, null, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid content event");
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> record(event, missing, ChallengeType.PRACTICAL))
                .isInstanceOf(ChallengeNotFoundException.class);
        assertThat(receipts.count()).isZero();
        assertThat(current(id).getContentReference()).isNull();
    }

    @Test
    void lateTheoreticalEventAttachesWithoutOverwritingManualMaterial() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "manual");
        publish(id).andExpect(status().isOk());
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isNull();
        UUID event = UUID.randomUUID();
        record(event, id, ChallengeType.THEORETICAL);
        assertThat(current(id).getContentReference()).isEqualTo("manual");
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
    }

    @Test
    void concurrentPublishedEditsCommitOneFullNextVersion() throws Exception {
        UUID id = create("THEORETICAL");
        publish(id).andExpect(status().isOk());
        List<Integer> outcomes = race(() -> edit(id, 70, 1).andReturn().getResponse().getStatus(),
                () -> edit(id, 80, 1).andReturn().getResponse().getStatus());
        reset(versions);
        assertThat(outcomes).containsExactlyInAnyOrder(200, 409);
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(2);
        assertThat(current(id).getVersionNumber()).isEqualTo(2);
        assertThat(current(id).getApprovalThreshold()).isIn(70, 80);
        assertThat(versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow().getApprovalThreshold()).isEqualTo(60);
    }

    @Test
    void concurrentDraftEditsRejectTheStaleEditorWithoutCreatingVersions() throws Exception {
        UUID id = create("THEORETICAL");
        // The winner renumbers the single snapshot, so the loser holding base_version 1 gets a 409
        // instead of silently overwriting the winner (G09 sheet row: draft edits must warn).
        assertThat(race(() -> edit(id, 70, 1).andReturn().getResponse().getStatus(),
                () -> edit(id, 80, 1).andReturn().getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        reset(versions);
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);
        assertThat(current(id).getApprovalThreshold()).isIn(70, 80);
    }

    @Test
    void publicationWaitsForDraftEditingAndCannotBeOverwrittenByIt() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        ChallengeVersionEntity initialVersion = current(id);
        CountDownLatch editReadDraft = new CountDownLatch(1);
        CountDownLatch releaseEdit = new CountDownLatch(1);
        pauseFirstVersionRead(id, editReadDraft, releaseEdit);

        try (var pool = Executors.newFixedThreadPool(2)) {
            try {
                Future<MvcResult> edit = pool.submit(() -> ChallengeScenarios.this.edit(id, 70, 1).andReturn());
                assertThat(editReadDraft.await(10, TimeUnit.SECONDS)).isTrue();
                Future<MvcResult> publication = pool.submit(() -> publish(id).andReturn());
                awaitBlockedChallengeWrite();
                releaseEdit.countDown();

                assertThat(edit.get(20, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
                MvcResult published = publication.get(20, TimeUnit.SECONDS);
                assertThat(published.getResponse().getStatus()).isEqualTo(200);
                assertThat(JsonPath.<String>read(published.getResponse().getContentAsString(), "$.status"))
                        .isEqualTo("PUBLISHED");
                assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
                assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);
                ChallengeVersionEntity version = current(id);
                assertThat(version.getId()).isEqualTo(initialVersion.getId());
                assertThat(version.getApprovalThreshold()).isEqualTo(70);
                assertThat(version.getContentReference()).isEqualTo("material");
            } finally {
                releaseEdit.countDown();
                reset(versions);
            }
        }
    }

    @Test
    void editingAfterConcurrentPublicationCreatesANewSnapshotWithoutRestoringDraft() throws Exception {
        UUID id = create("THEORETICAL");
        material(id, "material");
        CountDownLatch publicationReadDraft = new CountDownLatch(1);
        CountDownLatch releasePublication = new CountDownLatch(1);
        pauseFirstVersionRead(id, publicationReadDraft, releasePublication);

        try (var pool = Executors.newFixedThreadPool(2)) {
            try {
                Future<MvcResult> publication = pool.submit(() -> publish(id).andReturn());
                assertThat(publicationReadDraft.await(10, TimeUnit.SECONDS)).isTrue();
                Future<MvcResult> edit = pool.submit(() -> ChallengeScenarios.this.edit(id, 70, 1).andReturn());
                awaitBlockedChallengeWrite();
                releasePublication.countDown();

                assertThat(publication.get(20, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
                MvcResult edited = edit.get(20, TimeUnit.SECONDS);
                assertThat(edited.getResponse().getStatus()).isEqualTo(200);
                assertThat(JsonPath.<String>read(edited.getResponse().getContentAsString(), "$.status"))
                        .isEqualTo("PUBLISHED");
                ChallengeEntity challenge = challenges.findById(id).orElseThrow();
                assertThat(challenge.getStatus().name()).isEqualTo("PUBLISHED");
                assertThat(challenge.getCurrentVersion()).isEqualTo(2);
                assertThat(versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow().getApprovalThreshold())
                        .isEqualTo(60);
                assertThat(current(id).getApprovalThreshold()).isEqualTo(70);
            } finally {
                releasePublication.countDown();
                reset(versions);
            }
        }
    }

    @Test
    void confirmationPublicationRaceRetainsTheEventAndPublishedState() throws Exception {
        UUID id = create("THEORETICAL");
        UUID event = UUID.randomUUID();
        assertThat(race(
                () -> { record(event, id, ChallengeType.THEORETICAL); return 200; },
                () -> publish(id).andReturn().getResponse().getStatus())).containsExactly(200, 200);
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
        assertThat(current(id).getContentReference()).isEqualTo(id.toString());
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
        assertThat(receipts.count()).isEqualTo(1);
        assertThat(versions.findByChallengeIdOrderByVersionNumberDesc(id)).hasSize(1);
    }

    /**
     * Verifies that first content confirmation publishes the draft immediately through the
     * lifecycle transition, even before its opening date, and that repeating it changes nothing.
     */
    @Test
    @DisplayName("Content confirmation publishes the draft before its opening date and stays idempotent")
    void contentConfirmationPublishesDraftImmediately() throws Exception {
        UUID id = createOpening("PRACTICAL", OPENS_AT);
        UUID event = UUID.randomUUID();

        record(event, id, ChallengeType.PRACTICAL);

        assertThat(lifecycle.publishConfirmedDraft(id)).isTrue();
        ChallengeEntity published = challenges.findById(id).orElseThrow();
        assertThat(published.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(published.getOpensAt()).isEqualTo(LocalDateTime.parse(OPENS_AT));
        assertThat(lifecycle.publishConfirmedDraft(id)).isFalse();
    }

    @Test
    void draftWithoutAutoPublishWaitsForItsAuthorWhileContentAndSweepSkipIt() throws Exception {
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"auto_publish":false}
                """)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.auto_publish").value(false))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        material(id, "material");
        record(UUID.randomUUID(), id, ChallengeType.THEORETICAL);

        assertThat(lifecycle.publishConfirmedDraft(id)).isFalse();
        assertThat(openingSweep.publishDue()).isZero();
        ChallengeEntity draft = challenges.findById(id).orElseThrow();
        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        assertThat(draft.isAutoPublish()).isFalse();
        // The sweep does not even pick it up, so it never backs off either.
        assertThat(draft.getOpeningRetryAt()).isNull();

        publish(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.auto_publish").value(false));
    }

    @Test
    void practicalDraftWithoutAutoPublishIgnoresContentPersistedEventAndSweepButPublishesByHand() throws Exception {
        doReturn(true).when(practical).contentExists(any(), any());
        UUID id = createPractical(false);
        material(id, "material");

        practicalContentPersisted(id);
        assertThat(openingSweep.publishDue()).isZero();

        ChallengeEntity draft = challenges.findById(id).orElseThrow();
        assertThat(draft.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        assertThat(receipts.count()).as("the event itself was processed").isEqualTo(1);
        assertThat(draft.getOpeningRetryAt()).isNull();
        publish(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Test
    void practicalDraftWithDefaultAutoPublishIsPublishedByContentPersistedEvent() throws Exception {
        doReturn(true).when(practical).contentExists(any(), any());
        UUID id = createPractical(null);
        material(id, "material");

        practicalContentPersisted(id);

        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
    }

    private UUID createPractical(Boolean autoPublish) throws Exception {
        String flag = autoPublish == null ? "" : ",\"auto_publish\":" + autoPublish;
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(
                "{\"title\":\"Title\",\"description\":null,\"type\":\"PRACTICAL\",\"difficulty\":\"MEDIUM\","
                        + "\"retries\":2,\"approval_threshold\":60" + flag + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    /** Delivers PRACTICAL_CONTENT_PERSISTED through the real Kafka listener entry point. */
    private void practicalContentPersisted(UUID challengeId) {
        ChallengeEventListener listener = new ChallengeEventListener(
                new ChallengeEventEnvelopes(new ObjectMapper(), ChallengeEventProducers.of(
                        List.of(ChallengeEventEnvelopes.DEFAULT_PRACTICAL.split(",")),
                        List.of(ChallengeEventEnvelopes.DEFAULT_THEORETICAL.split(","))),
                        new EventOrganizationGuard(challenges, attempts)),
                contentConfirmation, lifecycle, mock(AttemptFactTransitions.class),
                mock(PracticalAttemptFactReader.class), mock(TheoreticalAttemptFactReader.class),
                new SimpleMeterRegistry());
        listener.onMessage("{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\","
                + "\"event_version\":1,\"producer\":\"practical-challenge-service\","
                + "\"timestamp\":\"2026-01-01T00:00:00Z\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION + "\",\"payload\":{\"challenge_id\":\"" + challengeId + "\"}}");
    }

    @Test
    void idempotentCreationReplaysTheSameAutoPublishAndRejectsAnotherOne() throws Exception {
        String body = """
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"auto_publish":%s}
                """;
        String first = http.perform(user(post(BASE), OWNER, "PROFESSOR").header("Idempotency-Key", "imp-key-0001")
                .content(body.formatted("false"))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String replay = http.perform(user(post(BASE), OWNER, "PROFESSOR").header("Idempotency-Key", "imp-key-0001")
                .content(body.formatted("false"))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(replay, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(JsonPath.<Boolean>read(replay, "$.auto_publish")).isFalse();
        http.perform(user(post(BASE), OWNER, "PROFESSOR").header("Idempotency-Key", "imp-key-0001")
                .content(body.formatted("true"))).andExpect(status().isConflict());
        assertThat(challenges.count()).isEqualTo(1);
    }

    @Test
    void omittedOrTrueAutoPublishKeepsPublishingOnContentConfirmationAndSweep() throws Exception {
        UUID omitted = create("THEORETICAL");
        material(omitted, "material");
        record(UUID.randomUUID(), omitted, ChallengeType.THEORETICAL);
        assertThat(lifecycle.publishConfirmedDraft(omitted)).isTrue();

        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"type":"THEORETICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"auto_publish":true}
                """)).andExpect(status().isCreated()).andExpect(jsonPath("$.auto_publish").value(true))
                .andReturn().getResponse().getContentAsString();
        UUID explicit = UUID.fromString(JsonPath.read(response, "$.id"));
        material(explicit, "material");

        assertThat(openingSweep.publishDue()).isEqualTo(1);
        assertThat(challenges.findById(omitted).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenges.findById(explicit).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
    }

    @Test
    void duplicatePlatformEventRollsBackDraftMaterialAndReceipt() throws Exception {
        UUID first = create("PRACTICAL");
        UUID second = create("PRACTICAL");
        UUID event = UUID.randomUUID();
        record(event, first, ChallengeType.PRACTICAL);
        assertThatThrownBy(() -> record(event, second, ChallengeType.PRACTICAL))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(receipts.findById(second)).isEmpty();
        assertThat(current(second).getContentReference()).isNull();
        assertThat(challenges.findById(second).orElseThrow().getUpdatedAt()).isNull();
        assertThat(receipts.findById(first).orElseThrow().getEventId()).isEqualTo(event);
    }

    @Test
    void missingOrUnavailableTheoreticalContentDoesNotCommitConfirmation() throws Exception {
        UUID id = create("THEORETICAL");
        doReturn(false).when(theoretical).contentExists(any(), any());
        publish(id).andExpect(status().isConflict());
        assertThat(receipts.findById(id)).isEmpty();
        assertThat(current(id).getContentReference()).isNull();
        doThrow(new TheoreticalAttemptProvisioningException(
                "THEORETICAL_CONTENT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Unavailable"))
                .when(theoretical).contentExists(any(), any());
        publish(id).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
        assertThat(receipts.findById(id)).isEmpty();
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
    }

    /**
     * Verifies that when PRACTICAL_CONTENT_PERSISTED was lost, HTTP fallback to Tema 05
     * confirms content on publication, records a receipt with null eventId, and later
     * late Kafka events attach their eventId cleanly without conflict.
     */
    @Test
    @DisplayName("Lost practical content event confirms via HTTP fallback and publishes successfully")
    void lostPracticalContentEventConfirmsViaHttpFallbackAndPublishes() throws Exception {
        UUID id = create("PRACTICAL");
        doReturn(true).when(practical).contentExists(id, TestOrganizations.TEST_ORGANIZATION);

        publish(id).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(receipts.findById(id)).isPresent();
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isNull();

        UUID lateEvent = UUID.randomUUID();
        record(lateEvent, id, ChallengeType.PRACTICAL);

        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(lateEvent);
        assertThat(challenges.findById(id).orElseThrow().getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
    }

    /**
     * Verifies that when practical content is missing or Tema 05 is unavailable,
     * publication fails with 409 Conflict or 503 Service Unavailable, and no receipt is committed.
     */
    @Test
    @DisplayName("Missing or unavailable practical content rejects publication and preserves draft")
    void missingOrUnavailablePracticalContentDoesNotCommitConfirmation() throws Exception {
        UUID id = create("PRACTICAL");
        doReturn(false).when(practical).contentExists(id, TestOrganizations.TEST_ORGANIZATION);
        publish(id).andExpect(status().isConflict());
        assertThat(receipts.findById(id)).isEmpty();

        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_CONTENT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Unavailable"))
                .when(practical).contentExists(id, TestOrganizations.TEST_ORGANIZATION);
        publish(id).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
        assertThat(receipts.findById(id)).isEmpty();
        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
    }

    @Test
    void createValidationExposesExactFieldsValuesAndRetainsEmptyPages() throws Exception {
        String valid = """
                {"title":"Title","type":"PRACTICAL","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """;
        Object[][] invalidCases = {
            {"type", valid.replace("\"type\":\"PRACTICAL\"", "\"type\":\"PRACTIC\""), "PRACTIC",
                    "type inválido: PRACTIC"},
            {"type", valid.replace("\"type\":\"PRACTICAL\"", "\"type\":\"RECOVERY\""), "RECOVERY",
                    "type inválido: RECOVERY"},
            {"difficulty", valid.replace("\"difficulty\":\"MEDIUM\"", "\"difficulty\":\"medium\""), "medium",
                    "difficulty inválido: medium"},
            {"retries", valid.replace("\"retries\":2", "\"retries\":4"), "4",
                    "retries debe estar entre 0 y 3, vino 4"},
            {"approval_threshold", valid.replace("\"approval_threshold\":60", "\"approval_threshold\":101"), "101",
                    "approval_threshold debe estar entre 0 y 100, vino 101"}
        };
        for (Object[] invalid : invalidCases) {
            http.perform(user(post(BASE), OWNER, "PROFESSOR").content((String) invalid[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.violations[0].field").value(invalid[0]))
                    .andExpect(jsonPath("$.violations[0].message").value(invalid[3]))
                    .andExpect(jsonPath("$.violations[0].code").value((Object) null))
                    .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
        }
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(valid.replace("\"title\":\"Title\",", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.violations[0].field").value("title"))
                .andExpect(jsonPath("$.violations[0].code").value("NotBlank"))
                .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
        assertThat(challenges.count()).isZero();
        http.perform(user(get(BASE).param("size", "100"), OWNER, "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.total_pages").value(0));
        http.perform(service(get(BASE), "other.scope")).andExpect(status().isForbidden());
        http.perform(user(get(BASE).param("status", "PUBLICADO"), OWNER, "PROFESSOR"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-request"));
        http.perform(user(get(BASE).param("search", "recursion").param("mandatoryOnly", "true")
                        .param("hasContent", "false"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.total_elements").value(0));
        http.perform(user(get(BASE).param("search", "x".repeat(101)), OWNER, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.violations[0].field").value("search"));
        http.perform(user(get(BASE).param("hasContent", "maybe"), OWNER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    private String jsonTimestamp(LocalDateTime value) {
        return value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
    }

    private AttemptEntity listedAttempt(UUID challengeId, UUID challengeVersionId, UUID attemptId,
            AttemptStatus status, LocalDateTime startedAt, LocalDateTime submittedAt,
            LocalDateTime completedAt, String closureReason) {
        UUID studentId = UUID.randomUUID();
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).studentId(studentId).challengeId(challengeId)
                .challengeVersionId(challengeVersionId).courseCohortId(UUID.randomUUID()).attemptNumber(1)
                .status(status).authorizationRef("authorization-" + attemptId).startedAt(startedAt)
                .submittedAt(submittedAt).completedAt(completedAt).closureReason(closureReason)
                .createdBy(studentId).createdAt(startedAt).build();
    }

    private void pauseFirstVersionRead(UUID id, CountDownLatch read, CountDownLatch release) {
        AtomicBoolean first = new AtomicBoolean();
        reset(versions);
        doAnswer(invocation -> {
            Object value = mockingDetails(versions).getMockCreationSettings().getDefaultAnswer().answer(invocation);
            if (first.compareAndSet(false, true)) {
                read.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting to release the challenge writer");
                }
            }
            return value;
        }).when(versions).findByChallengeIdAndVersionNumber(id, 1);
    }

    private void awaitBlockedChallengeWrite() {
        await().atMost(5, TimeUnit.SECONDS).until(() -> jdbc.queryForObject("""
                SELECT COUNT(*) FROM pg_stat_activity
                WHERE datname = current_database() AND wait_event_type = 'Lock'
                  AND query LIKE '%challenge%'
                """, Long.class) > 0);
    }

    private <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(10, TimeUnit.SECONDS); return first.call(); });
            var b = pool.submit(() -> { start.await(10, TimeUnit.SECONDS); return second.call(); });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }

    UUID create(String type) throws Exception {
        String body = """
                {"title":"Title","description":null,"type":"%s","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """.formatted(type);
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Map<String, Object> fields = JsonPath.read(response, "$");
        assertThat(fields).containsOnlyKeys("id", "author_id", "type", "status", "incomplete", "current_version",
                "title", "description", "difficulty", "mandatory", "retries", "approval_threshold", "due_date",
                "content_reference", "created_at", "settings", "opens_at", "auto_publish", "course_cohort_id",
                "can_read_content", "can_edit_content");
        assertThat(JsonPath.<Boolean>read(response, "$.auto_publish")).isTrue();
        assertThat(JsonPath.<Map<String, Object>>read(response, "$.settings")).hasSize(24)
                .containsEntry("correction_release", "ON_PASS")
                .containsEntry("tutor_mode", "SOCRATIC_TUTOR")
                .containsEntry("assessment_ai_ceiling", "SOCRATIC_TUTOR")
                .containsEntry("xp_semantics", "FLAT")
                .containsEntry("late_policy", "ACCEPT").containsEntry("max_score", 100)
                .containsEntry("grading_mode", "AUTOMATIC").containsEntry("items_allowed", false);
        assertThat(fields).containsEntry("author_id", OWNER.toString()).containsEntry("type", type)
                .containsEntry("status", "DRAFT").containsEntry("incomplete", true)
                .containsEntry("current_version", 1).containsEntry("title", "Title")
                .containsEntry("description", null).containsEntry("difficulty", "MEDIUM")
                .containsEntry("mandatory", null).containsEntry("retries", 2)
                .containsEntry("approval_threshold", 60).containsEntry("due_date", null)
                .containsEntry("content_reference", null);
        assertThat(fields.get("created_at")).isInstanceOf(String.class);
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    ChallengeVersionEntity current(UUID id) {
        return versions.findByChallengeIdAndVersionNumber(id, challenges.findById(id).orElseThrow().getCurrentVersion())
                .orElseThrow();
    }

    /** Attaches material to a draft the way confirmed content does, without an authoring endpoint. */
    void material(UUID id, String reference) {
        ChallengeVersionEntity row = current(id);
        row.setContentReference(reference);
        versions.saveAndFlush(row);
    }

    ResultActions edit(UUID id, int threshold, int baseVersion) throws Exception {
        return editAs(id, OWNER, "PROFESSOR", threshold, baseVersion);
    }

    ResultActions editAs(UUID id, UUID editor, String role, int threshold, int baseVersion) throws Exception {
        return http.perform(user(put(BASE + "/" + id), editor, role).content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":%d,"base_version":%d}
                """.formatted(threshold, baseVersion)));
    }

    // ---------------------------------------------------------------- opening date

    static final String OPENS_AT = "2050-01-01T08:00:00";

    private UUID createOpening(String type, String opensAt) throws Exception {
        String body = """
                {"title":"Title","description":null,"type":"%s","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60}
                """.formatted(type);
        String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
        if (opensAt != null) {
            // The creation no longer schedules the challenge: the opening date is edited.
            http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                    {"title":"Title","description":null,"difficulty":"MEDIUM",
                     "retries":2,"approval_threshold":60,"opens_at":"%s","base_version":1}
                    """.formatted(opensAt)))
                    .andExpect(status().isOk());
        }
        return id;
    }

    private ResultActions publishWith(UUID id, String opening) throws Exception {
        return http.perform(user(patch(BASE + "/" + id + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"PUBLISHED\",\"opening\":" + opening + "}"));
    }

    @Test
    void openingDateIsStoredOnTheIdentityAndReturnedWithoutCreatingVersions() throws Exception {
        UUID id = createOpening("THEORETICAL", OPENS_AT);

        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isEqualTo(LocalDateTime.parse(OPENS_AT));
        // The opening edit renumbers the single snapshot (no version row is created).
        assertThat(challenges.findById(id).orElseThrow().getCurrentVersion()).isEqualTo(2);
    }

    @Test
    void challengeWithoutOpeningDateOpensWhenPublishedAndAPastDateMeansTheSame() throws Exception {
        UUID none = createOpening("THEORETICAL", null);
        UUID past = createOpening("THEORETICAL", "2020-01-01T00:00:00");

        assertThat(challenges.findById(none).orElseThrow().getOpensAt()).isNull();
        assertThat(challenges.findById(past).orElseThrow().getOpensAt()).isNull();
    }

    @Test
    void openingDateWithoutADeadlineIsAcceptedAndStored() throws Exception {
        long before = challenges.count();
        for (String opensAt : new String[] {DUE_DATE, "2099-12-31T23:59:30"}) {
            String response = http.perform(user(post(BASE), OWNER, "PROFESSOR").content("""
                    {"title":"Title","description":null,"type":"PRACTICAL","difficulty":"MEDIUM",
                     "retries":2,"approval_threshold":60}
                    """))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.opens_at").value((Object) null))
                    .andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
            http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                    {"title":"Title","description":null,"difficulty":"MEDIUM",
                     "retries":2,"approval_threshold":60,"opens_at":"%s","base_version":1}
                    """.formatted(opensAt)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.opens_at").value(opensAt));
            assertThat(challenges.findById(id).orElseThrow().getOpensAt())
                    .isEqualTo(LocalDateTime.parse(opensAt));
        }
        assertThat(challenges.count()).isEqualTo(before + 2);
    }

    @Test
    void publishingBeforeTheOpeningDateOpensItNowByDefault() throws Exception {
        UUID id = createOpening("THEORETICAL", OPENS_AT);
        material(id, "material");

        publish(id).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        LocalDateTime opensAt = challenges.findById(id).orElseThrow().getOpensAt();
        assertThat(opensAt).isNotNull().isBeforeOrEqualTo(LocalDateTime.now());
    }

    @Test
    void publishingCanKeepTheOpeningDate() throws Exception {
        UUID id = createOpening("THEORETICAL", OPENS_AT);
        material(id, "material");

        publishWith(id, "\"SCHEDULED\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.opens_at").value(OPENS_AT));

        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isEqualTo(LocalDateTime.parse(OPENS_AT));
    }

    @Test
    void keepingTheOpeningDateNeedsAFutureOneAndAKnownMode() throws Exception {
        UUID id = createOpening("THEORETICAL", null);
        material(id, "material");

        publishWith(id, "\"SCHEDULED\"").andExpect(status().isBadRequest());
        publishWith(id, "\"LATER\"").andExpect(status().isBadRequest());

        assertThat(challenges.findById(id).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
    }

    @Test
    void authorReadsTheOpeningDateAndOthersCannot() throws Exception {
        UUID scheduled = createOpening("THEORETICAL", OPENS_AT);
        UUID open = createOpening("THEORETICAL", null);

        http.perform(user(get(BASE + "/" + scheduled + "/opening"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opens_at").value(OPENS_AT));
        http.perform(user(get(BASE + "/" + open + "/opening"), OWNER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opens_at").doesNotExist());
        http.perform(user(get(BASE + "/" + scheduled + "/opening"), UUID.randomUUID(), "PROFESSOR"))
                .andExpect(status().isForbidden());
        http.perform(user(get(BASE + "/" + scheduled + "/opening"), UUID.randomUUID(), "STUDENT"))
                .andExpect(status().isForbidden());
        http.perform(user(get(BASE + "/" + UUID.randomUUID() + "/opening"), OWNER, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void editingMovesTheOpeningDateAndRenumbersTheDraftWithoutANewVersion() throws Exception {
        UUID id = createOpening("THEORETICAL", null);
        String update = """
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"opens_at":%s,"base_version":%d}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR")
                .content(update.formatted("\"" + OPENS_AT + "\"", 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(2))
                .andExpect(jsonPath("$.opens_at").value(OPENS_AT));
        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isEqualTo(LocalDateTime.parse(OPENS_AT));

        // The opening edit renumbered the single snapshot: the same editor retrying with the
        // base it still holds gets409 instead of overwriting the date silently.
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR")
                .content(update.formatted("\"" + OPENS_AT + "\"", 1)))
                .andExpect(status().isConflict());

        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR")
                .content(update.formatted("null", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current_version").value(3));
        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isNull();
    }

    @Test
    void anAlreadyOpenPublishedChallengeCannotBeClosedAgainByAnOpeningDate() throws Exception {
        UUID id = createOpening("THEORETICAL", null);
        material(id, "material");
        publish(id).andExpect(status().isOk());

        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content("""
                {"title":"Title","description":null,"difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"opens_at":"%s","base_version":1}
                """.formatted(OPENS_AT)))
                .andExpect(status().isBadRequest());

        assertThat(challenges.findById(id).orElseThrow().getOpensAt()).isNull();
    }

    @Test
    void notReadyDueDraftsDoNotStarveAReadyOneBehindThem() throws Exception {
        LocalDateTime longAgo = LocalDateTime.now().minusDays(2);
        int notReady = ChallengeOpeningSweep.BATCH + 5;
        for (int i = 0; i < notReady; i++) {
            UUID id = createOpening("PRACTICAL", OPENS_AT);
            jdbc.update("UPDATE challenge SET opens_at = ? WHERE id = ?", longAgo.plusSeconds(i), id);
        }
        UUID ready = createOpening("THEORETICAL", OPENS_AT);
        material(ready, "material");
        jdbc.update("UPDATE challenge SET opens_at = ? WHERE id = ?", LocalDateTime.now().minusMinutes(1), ready);

        // The first batch is all not-ready drafts: they back off instead of being taken again.
        assertThat(openingSweep.publishDue()).isZero();
        assertThat(challenges.findById(ready).orElseThrow().getStatus().name()).isEqualTo("DRAFT");

        // The next run reaches the rest, including the ready one.
        assertThat(openingSweep.publishDue()).isEqualTo(1);
        assertThat(challenges.findById(ready).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
        // Their opening date is untouched: only the retry moved.
        Long moved = jdbc.queryForObject(
                "SELECT count(*) FROM challenge WHERE status = 'DRAFT' AND opening_retry_at IS NOT NULL", Long.class);
        assertThat(moved).isEqualTo(notReady);
        assertThat(openingSweep.publishDue()).isZero();
    }

    @Test
    void sweepPublishesEveryDraftWithConfirmedContentWhateverItsOpeningDate() throws Exception {
        UUID open = createOpening("THEORETICAL", OPENS_AT);
        material(open, "material");
        UUID scheduled = createOpening("THEORETICAL", OPENS_AT);
        material(scheduled, "material");
        UUID withoutOpeningDate = createOpening("THEORETICAL", null);
        material(withoutOpeningDate, "material");
        UUID withoutContent = createOpening("PRACTICAL", OPENS_AT);
        LocalDateTime past = LocalDateTime.now().minusMinutes(1);
        jdbc.update("UPDATE challenge SET opens_at = ? WHERE id IN (?, ?)", past, open, withoutContent);

        int published = openingSweep.publishDue();

        assertThat(published).isEqualTo(3);
        assertThat(challenges.findById(open).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
        ChallengeEntity scheduledChallenge = challenges.findById(scheduled).orElseThrow();
        assertThat(scheduledChallenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(scheduledChallenge.getOpensAt()).isEqualTo(LocalDateTime.parse(OPENS_AT));
        // A draft with no opening date has no other trigger left, so the sweep reconciles it too.
        assertThat(challenges.findById(withoutOpeningDate).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
        // Without confirmed content it stays a draft and backs off instead of being retried at once.
        assertThat(challenges.findById(withoutContent).orElseThrow().getStatus().name()).isEqualTo("DRAFT");
        assertThat(challenges.findById(withoutContent).orElseThrow().getOpeningRetryAt()).isNotNull();

        record(UUID.randomUUID(), withoutContent, ChallengeType.PRACTICAL);
        jdbc.update("UPDATE challenge SET opening_retry_at = NULL WHERE id = ?", withoutContent);
        assertThat(openingSweep.publishDue()).isEqualTo(1);
        assertThat(challenges.findById(withoutContent).orElseThrow().getStatus().name()).isEqualTo("PUBLISHED");
        assertThat(openingSweep.publishDue()).isZero();
    }

    ResultActions publish(UUID id) throws Exception {
        return http.perform(user(patch(BASE + "/" + id + "/estado"), OWNER, "PROFESSOR")
                .content("{\"status\":\"PUBLISHED\"}"));
    }

    /** The Practical service identity that Motor admits to the practical authoring context. */
    private MockHttpServletRequestBuilder practicalService(MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .header(IdentityHeaders.SERVICE_SCOPES, "MS,challenges.catalog.read");
    }

    MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID).contentType("application/json");
    }
}
