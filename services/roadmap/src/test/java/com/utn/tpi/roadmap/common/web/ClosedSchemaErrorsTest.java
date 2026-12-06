package com.utn.tpi.roadmap.common.web;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.graph.schema.ClosedSchemaModule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Traducción de los errores de lectura del esquema cerrado (HT-18, T-18.7) a
 * errores de negocio con código propio.
 */
class ClosedSchemaErrorsTest {

    /** Lector igual al de Spring, con el esquema cerrado. */
    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .addModule(new ClosedSchemaModule())
            .build();

    @Nested
    class FreeField {

        @Test
        void becomesPropertyUnknownNamingTheField() {
            ApiException error = translate("{\"name\":\"Fundamentos\",\"color\":\"rojo\"}", SectionPatch.class)
                    .orElseThrow();

            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getMessageKey()).isEqualTo("schema.property-unknown");
            assertThat(error.getArgs()).containsExactly("color");
        }

        @Test
        void minXpOnClosedDtosIsAnUnknownProperty() {
            for (Class<?> body : new Class<?>[] {NodePatch.class, NodeRequest.class,
                    SectionPatch.class, SectionRequest.class}) {
                String fields = body == NodeRequest.class
                        ? "\"type\":\"CONTENT\",\"name\":\"Nodo\",\"sort_order\":1,\"mandatory\":true,"
                        : body == SectionRequest.class ? "\"name\":\"Unidad\",\"sort_order\":1," : "";
                ApiException error = translate("{" + fields + "\"min_xp\":50}", body).orElseThrow();
                assertThat(error.getMessageKey()).isEqualTo("schema.property-unknown");
                assertThat(error.getArgs()).containsExactly("min_xp");
            }
        }

        @Test
        void keepsAFieldNameAtTheEchoLimit() {
            String name = "x".repeat(ClosedSchemaErrors.MAX_ECHO_LENGTH);

            ApiException error = translate("{\"" + name + "\":1}", SectionPatch.class).orElseThrow();

            assertThat(error.getArgs()).containsExactly(name);
        }

        @Test
        void cutsAFieldNameOverTheEchoLimit() {
            String name = "x".repeat(ClosedSchemaErrors.MAX_ECHO_LENGTH + 1);

            ApiException error = translate("{\"" + name + "\":1}", SectionPatch.class).orElseThrow();

            assertThat((String) error.getArgs()[0]).hasSize(ClosedSchemaErrors.MAX_ECHO_LENGTH);
        }

        @Test
        void isFoundEvenWhenWrappedTwice() {
            JacksonException cause = readError("{\"color\":\"rojo\"}", SectionPatch.class);
            HttpMessageNotReadableException wrapped = unreadable(new IllegalStateException(cause));

            assertThat(ClosedSchemaErrors.translate(wrapped))
                    .map(ApiException::getMessageKey)
                    .contains("schema.property-unknown");
        }
    }

    @Nested
    class NodeTypeOutsideTheCatalog {

        @Test
        void becomesNodeTypeUnknownWithTheRejectedValue() {
            ApiException error = translate("{\"type\":\"BOSS\"}", NodePatch.class).orElseThrow();

            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getMessageKey()).isEqualTo("node.type-unknown");
            assertThat(error.getArgs()[0]).isEqualTo("BOSS");
        }

        @Test
        void listsTheTypesTheProfessorCanCreate() {
            ApiException error = translate("{\"type\":\"BOSS\"}", NodePatch.class).orElseThrow();

            assertThat((String) error.getArgs()[1])
                    .contains("CONTENT", "THEORETICAL_CHALLENGE", "PRACTICAL_CHALLENGE", "EXAM")
                    .doesNotContain("START", "END");
        }

        @Test
        void isCaseSensitive() {
            assertThat(translate("{\"type\":\"exam\"}", NodePatch.class))
                    .map(ApiException::getMessageKey)
                    .contains("node.type-unknown");
        }

        @Test
        void cutsAVeryLongValue() {
            String value = "T".repeat(ClosedSchemaErrors.MAX_ECHO_LENGTH * 3);

            ApiException error = translate("{\"type\":\"" + value + "\"}", NodePatch.class).orElseThrow();

            assertThat((String) error.getArgs()[0]).hasSize(ClosedSchemaErrors.MAX_ECHO_LENGTH);
        }
    }

    @Nested
    class OtherReadErrors {

        @Test
        void anotherEnumKeepsTheGenericError() {
            assertThat(translate("{\"lives_policy\":\"IMPOSSIBLE\"}", NodePatch.class)).isEmpty();
        }

        @Test
        void brokenJsonKeepsTheGenericError() {
            assertThat(translate("{\"name\":", SectionPatch.class)).isEmpty();
        }

        @Test
        void malformedMinXpKeepsTheGenericError() {
            assertThat(translate("{\"op\":\"AND\",\"min_xp\":tru}", RuleDto.class)).isEmpty();
        }

        @Test
        void invalidMinXpAndOverflowHaveTheRuleError() {
            for (String value : new String[] {"\"50\"", "1.5", "true", "99999999999999999999999999999999"}) {
                assertThat(translate("{\"min_xp\":" + value + "}", RuleDto.class))
                        .map(ApiException::getMessageKey).contains("rule.min-xp-invalid");
            }
        }

        @Test
        void anErrorWithoutCauseKeepsTheGenericError() {
            assertThat(ClosedSchemaErrors.translate(unreadable(null))).isEmpty();
        }
    }

    @Nested
    class LayoutErrors {

        @Test
        void invalidFormatBecomesUnprocessableEntity() {
            ApiException error = translate("{\"regions\":[{\"region_id\":\"not-a-uuid\"}]}",
                    com.utn.tpi.roadmap.layout.LayoutDocument.class).orElseThrow();
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(error.getMessageKey()).isEqualTo("layout.invalid");
            assertThat(error.getArgs()).containsExactly("document", "tipo de dato inválido");
        }

        @Test
        void mismatchedInputBecomesUnprocessableEntity() {
            ApiException error = translate("{\"regions\":\"not-an-array\"}",
                    com.utn.tpi.roadmap.layout.LayoutDocument.class).orElseThrow();
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(error.getMessageKey()).isEqualTo("layout.invalid");
        }

        @Test
        void brokenJsonForLayoutKeepsGenericError() {
            assertThat(translate("{\"regions\":[",
                    com.utn.tpi.roadmap.layout.LayoutDocument.class)).isEmpty();
        }

        @Test
        void unknownPropertyInLayoutDocumentProducesBadRequest() {
            ApiException error = translate("{\"regions\":[{\"region_id\":\"00000000-0000-0000-0000-000000000001\","
                    + "\"offsetx\":10}]}", com.utn.tpi.roadmap.layout.LayoutDocument.class).orElseThrow();
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getMessageKey()).isEqualTo("schema.property-unknown");
            assertThat(error.getArgs()).containsExactly("offsetx");
        }

        @Test
        void unknownPropertyAtRootInLayoutDocumentProducesBadRequest() {
            ApiException error = translate("{\"offsetx\":10,\"regions\":[]}",
                    com.utn.tpi.roadmap.layout.LayoutDocument.class).orElseThrow();
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getMessageKey()).isEqualTo("schema.property-unknown");
            assertThat(error.getArgs()).containsExactly("offsetx");
        }
    }

    private Optional<ApiException> translate(String json, Class<?> body) {
        return ClosedSchemaErrors.translate(unreadable(readError(json, body)));
    }

    private JacksonException readError(String json, Class<?> body) {
        try {
            mapper.readValue(json, body);
        } catch (JacksonException error) {
            return error;
        }
        return fail("Se esperaba un error de lectura para " + json);
    }

    private static HttpMessageNotReadableException unreadable(Throwable cause) {
        return new HttpMessageNotReadableException("cuerpo ilegible", cause, new MockHttpInputMessage(new byte[0]));
    }
}
