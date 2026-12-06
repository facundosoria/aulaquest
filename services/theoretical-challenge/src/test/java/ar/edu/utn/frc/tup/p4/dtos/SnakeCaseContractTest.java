package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los cuerpos HTTP viajan en snake_case y el codigo sigue en camelCase: cada campo
 * de varias palabras declara su nombre de wire con {@code @JsonProperty}
 * (skill snake-case-wire-java).
 *
 * <p>Tambien se escanean el sobre y los payloads de Kafka ({@code events}): el mismo
 * criterio, en el mismo record. No hay estrategia global de Jackson a proposito,
 * porque el mismo mapper serializa el outbox y los borradores guardados.</p>
 *
 * <p>Lo que hay adentro de un {@code JsonNode} ({@code payload}, {@code criterion},
 * {@code response}) tampoco entra: es el dato de la pregunta, se guarda con claves
 * snake_case canonicas ({@code ItemPayloadNormalizer}) y se devuelve tal cual, con las
 * que agrega la vista del alumno ({@code multiple_answers}). El interceptor del front
 * convierte esas claves en los dos sentidos.</p>
 */
class SnakeCaseContractTest {

    private static final String HTTP_DTO_PACKAGE = "ar.edu.utn.frc.tup.p4.dtos";

    private static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");

    @Test
    void everyHttpDtoFieldTravelsInSnakeCase() throws ClassNotFoundException {
        final ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false) {
                    @Override
                    protected boolean isCandidateComponent(final AnnotatedBeanDefinition definition) {
                        return definition.getMetadata().isIndependent() && !definition.getMetadata().isInterface();
                    }
                };
        scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*")));
        // Los tests comparten paquete en el classpath de test y no son DTOs; los
        // builders de Lombok tampoco viajan por el wire.
        scanner.addExcludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*Test(\\$.*)?")));
        scanner.addExcludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*\\$\\w+Builder")));

        int scanned = 0;
        final List<String> violations = new ArrayList<>();
        for (final BeanDefinition definition : scanner.findCandidateComponents(HTTP_DTO_PACKAGE)) {
            scanned++;
            final Class<?> type = Class.forName(definition.getBeanClassName());
            for (final Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                        || field.isAnnotationPresent(JsonIgnore.class)) {
                    continue;
                }
                final String expected = toSnakeCase(field.getName());
                final JsonProperty declared = field.getAnnotation(JsonProperty.class);
                final String wire = declared == null || declared.value().isEmpty() ? field.getName() : declared.value();
                if (!SNAKE_CASE.matcher(wire).matches() || !expected.equals(wire)) {
                    violations.add(type.getSimpleName() + "." + field.getName()
                            + " -> expected @JsonProperty(\"" + expected + "\")");
                }
            }
        }

        assertThat(scanned).as("scanned HTTP DTOs").isGreaterThan(20);
        assertThat(violations).isEmpty();
    }

    @Test
    void everyKafkaEnvelopeFieldTravelsInSnakeCase() throws ClassNotFoundException {
        final ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false) {
                    @Override
                    protected boolean isCandidateComponent(final AnnotatedBeanDefinition definition) {
                        return definition.getMetadata().isIndependent() && !definition.getMetadata().isInterface();
                    }
                };
        scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*")));

        final List<String> scannedNames = new ArrayList<>();
        final List<String> violations = new ArrayList<>();
        for (final BeanDefinition definition : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4.events")) {
            final Class<?> type = Class.forName(definition.getBeanClassName());
            final String simple = type.getSimpleName();
            if (!"EventEnvelope".equals(simple) && !simple.endsWith("Payload")) {
                continue;
            }
            scannedNames.add(simple);
            for (final Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                        || field.isAnnotationPresent(JsonIgnore.class)) {
                    continue;
                }
                final String expected = toSnakeCase(field.getName());
                final JsonProperty declared = field.getAnnotation(JsonProperty.class);
                final String wire = declared == null || declared.value().isEmpty() ? field.getName() : declared.value();
                if (!SNAKE_CASE.matcher(wire).matches() || !expected.equals(wire)) {
                    violations.add(type.getSimpleName() + "." + field.getName()
                            + " -> expected @JsonProperty(\"" + expected + "\")");
                }
            }
        }

        // Lista explicita: un record nuevo de Kafka sin el sufijo Payload no entra solo, y eso se nota aca.
        assertThat(scannedNames).as("Kafka records escaneados").containsExactlyInAnyOrder(
                "EventEnvelope", "AttemptFinalizedPayload", "ChallengeCorrectedPayload",
                "TheoreticalContentPersistedPayload", "GradeRectifiedPayload",
                // HU96: los avisos al profesor en notifications.events, acordados con Tema 11.
                "CorrectionDueSoonPayload", "CorrectionHandedToAiPayload", "CorrectionWithoutSuggestionPayload",
                // HU117: el contacto del profesor con el alumno, pedido al Tema 11 en el mismo acuerdo.
                "IntegrityReviewRequestedPayload");
        assertThat(violations).isEmpty();
    }

    @Test
    void toSnakeCaseSplitsOnEachUppercaseBoundary() {
        assertThat(toSnakeCase("theoreticalChallengeId")).isEqualTo("theoretical_challenge_id");
        assertThat(toSnakeCase("totalElements")).isEqualTo("total_elements");
        assertThat(toSnakeCase("payload")).isEqualTo("payload");
    }

    private static String toSnakeCase(final String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
