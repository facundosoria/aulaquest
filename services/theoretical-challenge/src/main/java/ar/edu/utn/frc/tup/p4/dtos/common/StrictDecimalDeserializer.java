package ar.edu.utn.frc.tup.p4.dtos.common;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

import java.math.BigDecimal;

/**
 * H-11: lee un {@link BigDecimal} solo de un numero JSON.
 *
 * <p>El lector por defecto de Jackson convierte el string {@code "80"} en {@code 80}, y eso deja pasar una nota
 * que el contrato no admite como texto. Con este lector, cualquier valor que no sea un numero (un string, un
 * booleano, un objeto) es un error de tipo y el pedido recibe el 400. Un numero fuera de rango o con mas decimales
 * no es un error de tipo: lo separan las validaciones del campo, con su propio mensaje. Un {@code null} de JSON nunca
 * llega aca: Jackson lo convierte en {@code null} por su cuenta.</p>
 */
public final class StrictDecimalDeserializer extends StdScalarDeserializer<BigDecimal> {

    /** Crea el lector; Jackson lo instancia a traves de {@code @JsonDeserialize}. */
    public StrictDecimalDeserializer() {
        super(BigDecimal.class);
    }

    @Override
    public BigDecimal deserialize(final JsonParser parser, final DeserializationContext context) {
        final JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_NUMBER_INT || token == JsonToken.VALUE_NUMBER_FLOAT) {
            return parser.getDecimalValue();
        }
        return (BigDecimal) context.handleUnexpectedToken(BigDecimal.class, parser);
    }
}
