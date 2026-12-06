package ar.edu.utn.frc.tup.p4.dtos.common;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

/**
 * Lee un {@link Integer} solo de un entero JSON que entre en un {@code int}.
 *
 * <p>El lector por defecto de Jackson es tolerante: trunca {@code 10.5} a {@code 10}
 * y convierte el string {@code "10"} en {@code 10}, incluso con
 * {@code @JsonFormat(lenient = FALSE)}. En un campo cuyos valores validos son una
 * lista corta, como la escala de nota (HU71), truncar convierte un valor invalido en
 * uno valido sin que nadie lo note. Con este lector, cualquier valor que no sea un
 * entero (un decimal, un exponente, un string, un booleano, un desborde) es un error de
 * tipo y el pedido recibe el 400 de siempre. Un {@code null} de JSON nunca llega
 * aca: Jackson lo convierte en {@code null} por su cuenta.</p>
 */
public final class StrictIntegerDeserializer extends StdScalarDeserializer<Integer> {

    /** Crea el lector; Jackson lo instancia a traves de {@code @JsonDeserialize}. */
    public StrictIntegerDeserializer() {
        super(Integer.class);
    }

    @Override
    public Integer deserialize(final JsonParser parser, final DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_NUMBER_INT
                && parser.getNumberType() == JsonParser.NumberType.INT) {
            return parser.getIntValue();
        }
        return (Integer) context.handleUnexpectedToken(Integer.class, parser);
    }
}
