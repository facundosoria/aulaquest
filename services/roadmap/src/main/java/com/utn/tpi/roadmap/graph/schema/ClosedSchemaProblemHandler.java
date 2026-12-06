package com.utn.tpi.roadmap.graph.schema;

import lombok.NoArgsConstructor;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Falla ante un campo desconocido sólo en las clases {@link ClosedSchema}.
 * El resto sigue ignorándolo: Spring Boot apaga FAIL_ON_UNKNOWN_PROPERTIES y
 * eso protege la lectura de respuestas de otros servicios.
 */
@NoArgsConstructor
public final class ClosedSchemaProblemHandler extends DeserializationProblemHandler {

    @Override
    public boolean handleUnknownProperty(DeserializationContext ctxt, JsonParser p,
                                         ValueDeserializer<?> deserializer, Object beanOrClass,
                                         String propertyName) {
        // Jackson consulta a los handlers antes de mirar FAIL_ON_UNKNOWN_PROPERTIES.
        // En los records todavía no hay instancia y llega la clase.
        Class<?> type = beanOrClass instanceof Class<?> raw ? raw : beanOrClass.getClass();
        if (type.isAnnotationPresent(ClosedSchema.class)) {
            throw UnrecognizedPropertyException.from(p, beanOrClass, propertyName,
                    deserializer.getKnownPropertyNames());
        }
        return false;
    }
}
