package com.utn.tpi.roadmap.dtos;

import lombok.NoArgsConstructor;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Acepta exclusivamente números enteros JSON en el mínimo de XP. */
@NoArgsConstructor
public final class StrictMinXpDeserializer extends ValueDeserializer<Long> {

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return context.reportInputMismatch(Long.class, "min_xp debe ser un entero JSON");
        }
        try {
            return parser.getLongValue();
        } catch (InputCoercionException ex) {
            return context.reportInputMismatch(Long.class, "min_xp debe ser un entero JSON");
        }
    }
}
