package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Deserializador estricto de timestamps ISO-8601 con offset (Z o ±hh:mm),
 * normalizado a un {@link Instant} UTC (Decisión D-HU3-04).
 * Rechaza números epoch, fechas sin offset y valores que no sean String.
 */
public final class StrictTimestampDeserializer extends JsonDeserializer<Instant> implements ContextualDeserializer {

    /** Nombre de la propiedad deserializada. */
    private final String fieldName;

    /** Constructor por defecto para Jackson. */
    public StrictTimestampDeserializer() {
        this(null);
    }

    /**
     * Constructor con nombre de campo contextual.
     * @param propertyName nombre de la propiedad
     */
    public StrictTimestampDeserializer(String propertyName) {
        this.fieldName = propertyName;
    }

    @Override
    public JsonDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
        String name = property != null ? property.getName() : null;
        return new StrictTimestampDeserializer(name);
    }

    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        String field = resolveFieldName(parser);
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            throw new InvalidTimestampException(field, parser.getText());
        }
        String text = parser.getText();
        try {
            OffsetDateTime offsetDateTime = OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            return offsetDateTime.toInstant();
        } catch (DateTimeParseException ex) {
            throw new InvalidTimestampException(field, text, ex);
        }
    }

    private String resolveFieldName(JsonParser parser) throws IOException {
        if (fieldName != null) {
            return fieldName;
        }
        String currentName = parser.currentName();
        return currentName != null ? currentName : "timestamp";
    }
}
