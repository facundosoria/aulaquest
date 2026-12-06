package ar.edu.utn.frc.tup.p4.wire;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmChangeSetRequest;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmRequestResponse;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentBatchReceiptResponse;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentReceiptVerdict;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockChallengeEnvironmentAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.DevSessionPingController.Pong;
import ar.edu.utn.frc.tup.p4.demo.DemoChallengeResponse;
import ar.edu.utn.frc.tup.p4.demo.DemoScenarioResponse;
import ar.edu.utn.frc.tup.p4.demo.DemoScenarioRunResponse;
import ar.edu.utn.frc.tup.p4.demo.DemoSessionResponse;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the HTTP wire convention: every multi-word component of an HTTP DTO
 * record, and every multi-word field of a class DTO, declares its snake_case
 * name explicitly with {@link JsonProperty}.
 *
 * <p>Only the HTTP DTO packages are scanned. Kafka payloads, Redis state and
 * the client DTOs of other services are deliberately out of scope: a global
 * Jackson naming strategy is forbidden for the same reason, it would rename
 * contracts that are not part of the HTTP wire.
 *
 * <p>Dev-only event payloads of
 * {@code DevSessionEventsController} only exist under the {@code dev} profile
 * with the mock enabled, and they are not a contract any consumer reads. The
 * {@code Pong} response remains an owned HTTP contract and is listed below.
 */
@SuppressWarnings({"PMD.CommentSize", "unchecked", "rawtypes"})
class SnakeCaseContractTest {

    /**
     * HTTP DTO packages of this service, scanned recursively.
     */
    private static final String[] HTTP_DTO_PACKAGES = {
            "ar.edu.utn.frc.tup.p4.dtos",
            "ar.edu.utn.frc.tup.p4.assessment.session.web.dto",
            "ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto",
            "ar.edu.utn.frc.tup.p4.tutor.web.dto",
            "ar.edu.utn.frc.tup.p4.workspace.web.dto",
            "ar.edu.utn.frc.tup.p4.inline.web.dto",
            "ar.edu.utn.frc.tup.p4.assessment.review.web.dto",
            "ar.edu.utn.frc.tup.p4.bugfix.web.dto",
            "ar.edu.utn.frc.tup.p4.refactoring.web.dto",
            "ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto",
            "ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto",
            "ar.edu.utn.frc.tup.p4.assessment.retest.web.dto",
            "ar.edu.utn.frc.tup.p4.authoring.web.dto",
            "ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto"
    };

    /**
     * HTTP response records of the demo package. The package also holds
     * filters, seeders and adapters, so it is listed class by class.
     */
    private static final Class<?>[] DEMO_HTTP_BODIES = {
            DemoChallengeResponse.class,
            DemoScenarioResponse.class,
            DemoScenarioRunResponse.class,
            DemoSessionResponse.class
    };

    /**
     * HTTP response records of the engine package, serialized inside
     * corrections and evidence. The package also holds the generator and the
     * enums, so it is listed class by class.
     */
    private static final Class<?>[] ENGINE_HTTP_BODIES = {
            FeedbackItem.class,
            ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome.class,
            ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome.class
    };

    /**
     * HTTP request and receipt records of the assessment telemetry contract.
     * The contract and ingestion packages also hold hashers, the JDBC adapter
     * and services, so they are listed class by class.
     */
    private static final Class<?>[] AUTHORING_HTTP_BODIES = {
            LlmChangeSetRequest.class,
            LlmRequestResponse.class,
            LlmStatusResponse.class,
            ChangeSet.class,
            ChangeSetOperation.class,
            SnapshotFile.class
    };

    private static final Class<?>[] ASSESSMENT_HTTP_BODIES = {
            AssessmentBatch.class,
            ClientEventEnvelope.class,
            AssessmentBatchReceiptResponse.class,
            AssessmentReceiptVerdict.class,
            Pong.class
    };

    @Test
    void every_multi_word_record_component_declares_its_snake_case_wire_name() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));

        List<String> violations = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        int scanned = 0;
        for (String pkg : HTTP_DTO_PACKAGES) {
            for (BeanDefinition definition : scanner.findCandidateComponents(pkg)) {
                scanned += checkRecord(load(definition), violations, seen);
            }
        }
        for (Class<?> demoBody : DEMO_HTTP_BODIES) {
            scanned += checkRecord(demoBody, violations, seen);
        }
        for (Class<?> engineBody : ENGINE_HTTP_BODIES) {
            scanned += checkRecord(engineBody, violations, seen);
        }
        for (Class<?> assessmentBody : ASSESSMENT_HTTP_BODIES) {
            scanned += checkRecord(assessmentBody, violations, seen);
        }
        for (Class<?> authoringBody : AUTHORING_HTTP_BODIES) {
            scanned += checkRecord(authoringBody, violations, seen);
        }

        assertThat(scanned).as("scanned HTTP DTO records").isGreaterThan(15);
        assertThat(violations).as("record components without their snake_case wire name").isEmpty();
    }

    @Test
    void the_pool_variant_and_grading_recalculation_bodies_declare_snake_case_names() {
        List<String> violations = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        int scanned = checkRecord(ar.edu.utn.frc.tup.p4.dtos.GradingRecalculationViews.class, violations, seen)
                + checkRecord(ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantResponse.class, violations, seen);

        assertThat(scanned).as("scanned records").isGreaterThan(5);
        assertThat(violations).isEmpty();
    }

    @Test
    void every_multi_word_field_of_a_class_dto_declares_its_snake_case_wire_name() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Object.class));

        List<String> violations = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        int scanned = 0;
        for (String pkg : HTTP_DTO_PACKAGES) {
            for (BeanDefinition definition : scanner.findCandidateComponents(pkg)) {
                scanned += checkFields(load(definition), violations, seen);
            }
        }

        assertThat(scanned).as("scanned class DTOs").isGreaterThan(5);
        assertThat(violations).as("fields without their snake_case wire name").isEmpty();
    }

    @Test
    void the_stack_of_an_exchange_uses_the_con_400_snake_case_keys() {
        Map<String, Object> stack = new MockChallengeEnvironmentAdapter().stackOf(null);

        assertThat(stack).containsOnlyKeys("schema_version", "toolchains", "services", "ports", "network");
        List<Map<String, Object>> toolchains = (List<Map<String, Object>>) stack.get("toolchains");
        assertThat(toolchains).hasSize(2).allSatisfy(toolchain -> {
            assertThat(toolchain).containsOnlyKeys("alias", "image", "workdir", "kinds", "limits");
            assertThat((Map<String, Object>) toolchain.get("limits"))
                    .containsOnlyKeys("cpus", "memory_mb", "timeout_sec", "pids");
        });
        assertThat(stack.get("services")).isEqualTo(List.of());
        List<Map<String, Object>> ports = (List<Map<String, Object>>) stack.get("ports");
        assertThat(ports).hasSize(1).allSatisfy(port -> assertThat(port)
                .containsOnlyKeys("name", "container_port", "host_port", "protocol", "toolchain"));
        assertThat((Map<String, Object>) stack.get("network")).containsOnlyKeys("egress", "hosts");
    }

    private static Class<?> load(BeanDefinition definition) throws ClassNotFoundException {
        return Class.forName(definition.getBeanClassName());
    }

    private static int checkRecord(Class<?> type, List<String> violations, Set<Class<?>> seen) {
        if (!seen.add(type)) {
            return 0;
        }
        int scanned = 0;
        if (type.isRecord()) {
            scanned++;
            for (RecordComponent component : type.getRecordComponents()) {
                check(type, component.getName(), component.getAccessor().getAnnotation(JsonProperty.class), violations);
            }
        }
        for (Class<?> nested : type.getDeclaredClasses()) {
            scanned += checkRecord(nested, violations, seen);
        }
        return scanned;
    }

    private static int checkFields(Class<?> type, List<String> violations, Set<Class<?>> seen) {
        if (!seen.add(type)) {
            return 0;
        }
        int scanned = 0;
        if (!type.isRecord() && !type.isInterface() && !type.isEnum() && !type.isAnnotation()
                && !type.getSimpleName().endsWith("Test") && !type.getSimpleName().endsWith("Builder")) {
            scanned++;
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                    check(type, field.getName(), field.getAnnotation(JsonProperty.class), violations);
                }
            }
        }
        for (Class<?> nested : type.getDeclaredClasses()) {
            scanned += checkFields(nested, violations, seen);
        }
        return scanned;
    }

    private static void check(Class<?> type, String name, JsonProperty declared, List<String> violations) {
        String expected = toSnakeCase(name);
        if (expected.equals(name)) {
            return;
        }
        if (declared == null || !expected.equals(declared.value())) {
            violations.add(type.getSimpleName() + "." + name
                    + " -> expected @JsonProperty(\"" + expected + "\")");
        }
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
