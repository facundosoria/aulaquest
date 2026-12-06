package ar.edu.utn.frc.tup.p4.common;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReadyEventPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the HTTP wire convention (SkillHub snake-case-wire-java): every
 * multi-word property of an HTTP DTO declares its snake_case name with
 * {@code @JsonProperty}. The DTOs are Lombok classes, not records, so the
 * guard reads fields and getters. Kafka payloads, internal types and the
 * clients of other services share these packages and are excluded by name:
 * their contracts are not part of the HTTP convention and keep camelCase.
 */
@Tag("unit")
class SnakeCaseContractTest {

    /** Packages that hold the HTTP request and response bodies. */
    private static final String[] HTTP_DTO_PACKAGES = {
            "ar.edu.utn.frc.tup.p4.administration.dtos",
            "ar.edu.utn.frc.tup.p4.reporting.dtos",
            "ar.edu.utn.frc.tup.p4.common.dtos"
    };

    /** HTTP bodies outside the DTO packages: the error contract of the course. */
    private static final List<Class<?>> OTHER_HTTP_BODIES = List.of(ErrorApi.class);

    /** Kafka packages inside the DTO packages: envelopes, payloads and audit events. */
    private static final List<String> KAFKA_PACKAGES = List.of(
            "ar.edu.utn.frc.tup.p4.administration.dtos.audit",
            "ar.edu.utn.frc.tup.p4.administration.dtos.events",
            "ar.edu.utn.frc.tup.p4.reporting.dtos.events");

    /** Internal types and external client bodies that declare no wire name. */
    private static final Set<Class<?>> NOT_WIRE_BODIES = Set.of(
            // Query parameters of GET /audit, not a body.
            AuditQueryDto.class,
            // Internal in-memory values, never serialized to the wire.
            CohortRosterDto.class,
            ExportDownloadDto.class,
            ExportReportMeta.class,
            ExportReportMeta.Organization.class,
            ExportTable.class,
            PdfTableLayout.class,
            OutboxEventRequestDto.class);

    /** Floor of scanned classes: well below the real count, far above zero. */
    private static final int MIN_SCANNED = 25;

    @Test
    @DisplayName("Every multi-word property of an HTTP DTO declares its snake_case wire name")
    void httpDtos_multiWordProperties_declareTheirSnakeCaseName() {
        // GIVEN: the HTTP DTO classes, without Kafka, clients or internal types
        List<Class<?>> dtos = httpDtoClasses();
        List<String> violations = new ArrayList<>();

        // WHEN
        for (Class<?> type : dtos) {
            checkFields(type, violations);
            checkComputedGetters(type, violations);
        }

        // THEN
        assertTrue(dtos.size() > MIN_SCANNED, "scanned HTTP DTO classes: " + dtos.size());
        assertEquals(List.of(), violations);
    }

    @Test
    @DisplayName("Every multi-word property of a Kafka DTO declares its snake_case wire name")
    void kafkaDtos_multiWordProperties_declareTheirSnakeCaseName() {
        // GIVEN: the Kafka DTO classes, envelopes and payloads
        List<Class<?>> dtos = kafkaDtoClasses();
        List<String> violations = new ArrayList<>();

        // WHEN
        for (Class<?> type : dtos) {
            checkFields(type, violations);
            checkComputedGetters(type, violations);
        }

        // THEN
        assertTrue(dtos.size() >= 6, "scanned Kafka DTO classes: " + dtos.size());
        assertEquals(List.of(), violations);
    }

    @Test
    @DisplayName("Internal types and other services' bodies keep their camelCase names")
    void excludedTypes_fields_declareNoWireName() {
        // GIVEN: non-wire bodies and internal types
        List<String> renamed = new ArrayList<>();

        // WHEN
        for (Class<?> type : NOT_WIRE_BODIES) {
            for (Field field : type.getDeclaredFields()) {
                if (field.isAnnotationPresent(JsonProperty.class)) {
                    renamed.add(type.getSimpleName() + "." + field.getName());
                }
            }
        }

        // THEN
        assertEquals(List.of(), renamed);
    }

    @Test
    @DisplayName("The Jackson 3 mapper of Spring MVC writes and reads the snake_case names")
    void jackson3_httpDtos_roundTripWithSnakeCaseNames() {
        // GIVEN: the same Jackson 3 mapper family Spring MVC uses for bodies
        JsonMapper mapper = JsonMapper.builder().build();
        ParameterResponseDto response = ParameterResponseDto.builder()
                .key("PAR-13").value(3).valueType("INTEGER").build();
        String request = """
                {"indicator": "FAILURE_RATE", "course_id": "C-1", "min_value": 1.5, "max_value": 9}""";

        // WHEN
        String written = mapper.writeValueAsString(response);
        AlertThresholdRequestDto read = mapper.readValue(request, AlertThresholdRequestDto.class);

        // THEN
        assertTrue(written.contains("\"value_type\":\"INTEGER\""), written);
        assertFalse(written.contains("valueType"), written);
        assertEquals("C-1", read.getCourseId());
        assertEquals(0, new BigDecimal("1.5").compareTo(read.getMinValue()));
        assertEquals(0, new BigDecimal("9").compareTo(read.getMaxValue()));
        assertNull(read.getEnabled());

        String withExplicitFalse = """
                {"indicator": "FAILURE_RATE", "course_id": "C-1", "enabled": false}""";
        AlertThresholdRequestDto readDisabled = mapper.readValue(withExplicitFalse, AlertThresholdRequestDto.class);
        assertFalse(readDisabled.getEnabled());
    }

    @Test
    @DisplayName("The snake_case helper splits on each lower-to-upper boundary")
    void toSnakeCase_camelCaseNames_insertUnderscores() {
        // GIVEN / WHEN / THEN
        assertEquals("value_type", toSnakeCase("valueType"));
        assertEquals("minutes_since_last_event", toSnakeCase("minutesSinceLastEvent"));
        assertEquals("as_of", toSnakeCase("asOf"));
        assertEquals("status", toSnakeCase("status"));
    }

    // Checks the instance fields: Lombok getters inherit the field annotation.
    private static void checkFields(Class<?> type, List<String> violations) {
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                    || field.isAnnotationPresent(JsonIgnore.class)) {
                continue;
            }
            check(type, field.getName(), field.getAnnotation(JsonProperty.class), violations);
        }
    }

    // A getter with no backing field (a computed property) is serialized too.
    private static void checkComputedGetters(Class<?> type, List<String> violations) {
        for (Method method : type.getDeclaredMethods()) {
            String property = propertyOf(method);
            if (property == null || hasField(type, property)
                    || method.isAnnotationPresent(JsonIgnore.class)) {
                continue;
            }
            check(type, property, method.getAnnotation(JsonProperty.class), violations);
        }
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

    private static String propertyOf(Method method) {
        if (!Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers())
                || method.getParameterCount() > 0 || method.getReturnType() == void.class) {
            return null;
        }
        String name = method.getName();
        int prefix;
        if (name.startsWith("get") && name.length() > 3) {
            prefix = 3;
        } else if (name.startsWith("is") && name.length() > 2) {
            prefix = 2;
        } else {
            return null;
        }
        if ("getClass".equals(name)) {
            return null;
        }
        return Character.toLowerCase(name.charAt(prefix)) + name.substring(prefix + 1);
    }

    private static boolean hasField(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredFields()).anyMatch(field -> field.getName().equals(name));
    }

    private static List<Class<?>> httpDtoClasses() {
        List<Class<?>> classes = new ArrayList<>(OTHER_HTTP_BODIES);
        for (String httpPackage : HTTP_DTO_PACKAGES) {
            for (Class<?> type : scan(httpPackage)) {
                if (!NOT_WIRE_BODIES.contains(type) && !inKafkaPackage(type)) {
                    classes.add(type);
                }
            }
        }
        return classes;
    }

    private static List<Class<?>> kafkaDtoClasses() {
        List<Class<?>> classes = new ArrayList<>();
        classes.add(ExportReadyEventPayload.class);
        for (String kafkaPackage : KAFKA_PACKAGES) {
            for (Class<?> type : scan(kafkaPackage)) {
                if (!NOT_WIRE_BODIES.contains(type)) {
                    classes.add(type);
                }
            }
        }
        return classes;
    }

    private static boolean inKafkaPackage(Class<?> type) {
        String name = type.getPackageName();
        return KAFKA_PACKAGES.stream().anyMatch(kafka -> name.equals(kafka) || name.startsWith(kafka + "."));
    }

    // Top-level production classes only: no enums, interfaces, Lombok
    // builders (nested) or test classes that share the package.
    private static List<Class<?>> scan(String basePackage) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false) {
                    @Override
                    protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                        return definition.getMetadata().isIndependent();
                    }
                };
        scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*")));
        List<Class<?>> classes = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents(basePackage)) {
            Class<?> type = load(definition.getBeanClassName());
            if (type.getEnclosingClass() == null && !type.isEnum() && !type.isInterface()
                    && !type.isAnnotation() && !isTestClass(type)) {
                classes.add(type);
            }
        }
        return classes;
    }

    private static boolean isTestClass(Class<?> type) {
        CodeSource source = type.getProtectionDomain().getCodeSource();
        return source != null && source.getLocation().toString().contains("test-classes");
    }

    private static Class<?> load(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Cannot load scanned class " + className, e);
        }
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
