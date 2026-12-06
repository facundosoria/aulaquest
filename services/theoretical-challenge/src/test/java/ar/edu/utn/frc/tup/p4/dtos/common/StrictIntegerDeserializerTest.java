package ar.edu.utn.frc.tup.p4.dtos.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU107-CA1 - HU71: el lector estricto solo acepta un entero JSON que entre en un {@code int}.
 */
class StrictIntegerDeserializerTest {

    /** El valor con el que el manejador del contexto resuelve el token inesperado. */
    private static final int RECOVERED = 42;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("HU107-CA1 · HU71 · un entero JSON se lee tal cual")
    void readsAnInteger() {
        assertThat(mapper.readValue("{\"scale\": 10}", Holder.class).scale()).isEqualTo(10);
    }

    @Test
    @DisplayName("HU107-CA1 · HU71 · un booleano, un arreglo, un string, un decimal o un desborde son un error de tipo")
    void rejectsEverythingThatIsNotAnInt() {
        for (final String raw : new String[] {"true", "[]", "\"10\"", "10.5", "3000000000"}) {
            assertThatThrownBy(() -> mapper.readValue("{\"scale\": " + raw + "}", Holder.class))
                    .as(raw)
                    .isInstanceOf(MismatchedInputException.class);
        }
    }

    @Test
    @DisplayName("HU107-CA1 · HU71 · un token que no es un entero se le entrega al contexto, que decide que devolver")
    void delegatesUnexpectedTokenToTheContext() {
        final List<JsonToken> seen = new ArrayList<>();
        final JsonMapper lenient = JsonMapper.builder().addHandler(new DeserializationProblemHandler() {
            @Override
            public Object handleUnexpectedToken(final DeserializationContext context, final JavaType targetType,
                                                final JsonToken token, final JsonParser parser, final String failureMsg) {
                seen.add(token);
                return RECOVERED;
            }
        }).build();

        assertThat(lenient.readValue("{\"scale\": true}", Holder.class).scale()).isEqualTo(RECOVERED);
        assertThat(seen).containsExactly(JsonToken.VALUE_TRUE);
    }

    /**
     * Cuerpo minimo que usa el lector como el pedido real.
     *
     * @param scale el entero leido
     */
    record Holder(@JsonDeserialize(using = StrictIntegerDeserializer.class) Integer scale) {
    }
}
