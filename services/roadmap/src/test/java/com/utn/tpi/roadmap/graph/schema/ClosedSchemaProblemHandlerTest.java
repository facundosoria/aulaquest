package com.utn.tpi.roadmap.graph.schema;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.graph.testing.ClosedSchemaFixtures;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Esquema cerrado (HT-18, T-18.7): un campo libre falla sólo en las clases
 * marcadas; el resto de los cuerpos lo sigue ignorando como hasta ahora.
 */
class ClosedSchemaProblemHandlerTest {

    /** Mismo arreglo que Spring Boot: campos desconocidos ignorados salvo el handler. */
    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .addModule(new ClosedSchemaModule())
            .build();

    /** Cuerpo de prueba con esquema cerrado. */
    @ClosedSchema
    record ClosedSample(String name) {
    }

    /** Cuerpo de prueba sin marca: conserva la tolerancia de hoy. */
    record OpenSample(String name) {
    }

    /**
     * Cuerpo válido de cada pedido del editor con esquema cerrado.
     * @return pares clase y JSON
     */
    static Stream<Arguments> closedBodies() {
        return Stream.of(
                Arguments.of(NodeRequest.class, ClosedSchemaFixtures.NODE_REQUEST),
                Arguments.of(NodePatch.class, ClosedSchemaFixtures.NODE_PATCH),
                Arguments.of(SectionRequest.class, ClosedSchemaFixtures.SECTION_REQUEST),
                Arguments.of(SectionPatch.class, ClosedSchemaFixtures.SECTION_PATCH));
    }

    private static String rejectedField(Throwable error) {
        return ((UnrecognizedPropertyException) error).getPropertyName();
    }

    @Nested
    class ClassMarkedAsClosed {

        @Test
        void readsABodyWithOnlyKnownFields() {
            ClosedSample sample = mapper.readValue("{\"name\":\"Variables\"}", ClosedSample.class);

            assertThat(sample.name()).isEqualTo("Variables");
        }

        @Test
        void rejectsAFreeFieldNamingIt() {
            assertThatThrownBy(() -> mapper.readValue("{\"name\":\"X\",\"color\":\"rojo\"}", ClosedSample.class))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .satisfies(error -> assertThat(rejectedField(error)).isEqualTo("color"));
        }

        @Test
        void rejectsAFreeFieldEvenWhenItIsAnObject() {
            assertThatThrownBy(() -> mapper.readValue("{\"metadata\":{\"level\":3}}", ClosedSample.class))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .satisfies(error -> assertThat(rejectedField(error)).isEqualTo("metadata"));
        }

        @Test
        void rejectsAFreeFieldThatComesFirst() {
            assertThatThrownBy(() -> mapper.readValue("{\"tags\":[],\"name\":\"X\"}", ClosedSample.class))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .satisfies(error -> assertThat(rejectedField(error)).isEqualTo("tags"));
        }
    }

    @Nested
    class ClassWithoutTheMark {

        @Test
        void ignoresAFreeFieldAsBefore() {
            OpenSample sample = mapper.readValue("{\"name\":\"X\",\"color\":\"rojo\"}", OpenSample.class);

            assertThat(sample.name()).isEqualTo("X");
        }
    }

    @Nested
    class EditorBodies {

        @ParameterizedTest
        @MethodSource("com.utn.tpi.roadmap.graph.schema.ClosedSchemaProblemHandlerTest#closedBodies")
        void acceptTheirValidBody(Class<?> body, String json) {
            assertThat(mapper.readValue(json, body)).isNotNull();
        }

        @ParameterizedTest
        @MethodSource("com.utn.tpi.roadmap.graph.schema.ClosedSchemaProblemHandlerTest#closedBodies")
        void rejectAKeyValueField(Class<?> body, String json) {
            String withFreeField = ClosedSchemaFixtures.withField(json, "custom_fields", "{\"nivel\":\"alto\"}");

            assertThatThrownBy(() -> mapper.readValue(withFreeField, body))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .satisfies(error -> assertThat(rejectedField(error)).isEqualTo("custom_fields"));
        }

        @Test
        void treatACamelCaseNameAsAFreeField() {
            String camelCase = "{\"name\":\"Fundamentos\",\"sortOrder\":1}";

            assertThatThrownBy(() -> mapper.readValue(camelCase, SectionRequest.class))
                    .isInstanceOf(UnrecognizedPropertyException.class)
                    .satisfies(error -> assertThat(rejectedField(error)).isEqualTo("sortOrder"));
        }
    }
}
