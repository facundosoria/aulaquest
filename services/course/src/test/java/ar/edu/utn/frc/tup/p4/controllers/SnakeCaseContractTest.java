package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseCohortRequestDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the HTTP wire convention: every multi-word field of an HTTP DTO declares
 * its snake_case name explicitly. The DTOs are classes generated from swagger.yaml,
 * so the check reads fields instead of record components. Kafka event payloads live
 * in the {@code events} package and are deliberately NOT scanned.
 */
class SnakeCaseContractTest {

    /** HTTP DTO packages; keep event payloads out. */
    private static final String[] HTTP_DTO_PACKAGES = {
            "ar.edu.utn.frc.tup.p4.dtos"
    };

    @Test
    void every_multi_word_http_dto_field_declares_its_snake_case_wire_name() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter((reader, factory) -> !reader.getClassMetadata().getClassName().contains("Test"));

        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (String pkg : HTTP_DTO_PACKAGES) {
            for (BeanDefinition definition : scanner.findCandidateComponents(pkg)) {
                Class<?> type = Class.forName(definition.getBeanClassName());
                if (type.isEnum()) {
                    continue;
                }
                scanned++;
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    String expected = toSnakeCase(field.getName());
                    if (expected.equals(field.getName())) {
                        continue;
                    }
                    JsonProperty declared = field.getAnnotation(JsonProperty.class);
                    if (declared == null || !expected.equals(declared.value())) {
                        violations.add(type.getSimpleName() + "." + field.getName()
                                + " -> expected @JsonProperty(\"" + expected + "\")");
                    }
                }
            }
        }

        assertThat(scanned).as("scanned DTO classes").isGreaterThan(40);
        assertThat(violations).isEmpty();
    }

    @Test
    void dtos_serialize_and_deserialize_with_snake_case_names() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.registerModule(new JsonNullableModule());
        UUID baseId = UUID.randomUUID();

        String json = mapper.writeValueAsString(new CourseCohortResponseDto()
                .courseBaseId(baseId).startDate(LocalDate.of(2026, 3, 1))
                .aiEnabled(true).authoringEnabled(true));
        assertThat(json).contains("\"course_base_id\":\"" + baseId + "\"")
                .contains("\"start_date\"").doesNotContain("courseBaseId").doesNotContain("startDate")
                .contains("\"ai_enabled\":true").contains("\"authoring_enabled\":true")
                .doesNotContain("authoringEnabled");

        CreateCourseCohortRequestDto request = mapper.readValue(
                "{\"course_base_id\":\"" + baseId + "\",\"start_date\":\"2026-03-01\",\"end_date\":\"2026-07-01\"}",
                CreateCourseCohortRequestDto.class);
        assertThat(request.getCourseBaseId()).isEqualTo(baseId);
        assertThat(request.getEndDate()).isEqualTo(LocalDate.of(2026, 7, 1));

        UpdateCourseCohortRequestDto update = mapper.readValue(
                "{\"authoring_enabled\":true}", UpdateCourseCohortRequestDto.class);
        assertThat(update.getAuthoringEnabled().get()).isTrue();
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
