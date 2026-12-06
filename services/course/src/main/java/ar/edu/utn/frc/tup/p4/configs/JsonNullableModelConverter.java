package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.type.TypeFactory;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.jackson.nullable.JsonNullable;

import java.lang.reflect.Field;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Preserves {@link JsonNullable} nullability in generated OpenAPI 3.1 schemas.
 * Springdoc unwraps the wrapper, so this converter adds {@code null} to the
 * schema type or wraps a reference in {@code anyOf} to match the API contract.
 */
public final class JsonNullableModelConverter implements ModelConverter {

    /** JSON Schema type name of the null value. */
    private static final String NULL_TYPE = "null";

    /** Prefix of the references to component schemas. */
    private static final String SCHEMA_REF_PREFIX = "#/components/schemas/";

    /** Creates the stateless schema converter. */
    @SuppressWarnings("PMD.UnnecessaryConstructor")
    public JsonNullableModelConverter() {
        // Required by Springdoc's ModelConverter registration.
    }

    @Override
    public Schema resolve(AnnotatedType type, ModelConverterContext context,
                          Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema schema = chain.next().resolve(type, context, chain);
        if (schema != null && type.getType() != null) {
            Class<?> rawClass = TypeFactory.defaultInstance().constructType(type.getType()).getRawClass();
            markNullableProperties(rawClass, model(schema, context));
        }
        return schema;
    }

    private static Schema model(Schema schema, ModelConverterContext context) {
        String ref = schema.get$ref();
        if (ref == null) {
            return schema;
        }
        String name = ref.startsWith(SCHEMA_REF_PREFIX) ? ref.substring(SCHEMA_REF_PREFIX.length()) : ref;
        return context.getDefinedModels().get(name);
    }

    @SuppressWarnings("unchecked")
    private static void markNullableProperties(Class<?> rawClass, Schema model) {
        if (!hasProperties(model)) {
            return;
        }
        Map<String, Schema> properties = model.getProperties();
        for (Class<?> current = rawClass; current != null && current != Object.class;
             current = current.getSuperclass()) {
            markFieldsNullable(current, properties);
        }
    }

    private static boolean hasProperties(Schema model) {
        return model != null && model.getProperties() != null;
    }

    private static void markFieldsNullable(Class<?> type, Map<String, Schema> properties) {
        for (Field field : type.getDeclaredFields()) {
            if (JsonNullable.class.equals(field.getType())) {
                markPropertyNullable(field, properties);
            }
        }
    }

    private static void markPropertyNullable(Field field, Map<String, Schema> properties) {
        JsonProperty jsonProperty = field.getAnnotation(JsonProperty.class);
        String name = jsonProperty != null && !jsonProperty.value().isEmpty()
                ? jsonProperty.value() : field.getName();
        Schema property = properties.get(name);
        if (property != null) {
            properties.put(name, nullable(property));
        }
    }

    private static Schema nullable(Schema schema) {
        if (schema.get$ref() != null) {
            Schema wrapper = new JsonSchema();
            wrapper.setAnyOf(List.of(new JsonSchema().$ref(schema.get$ref()),
                    new JsonSchema().types(Set.of(NULL_TYPE))));
            wrapper.setDescription(schema.getDescription());
            return wrapper;
        }
        if (schema.getAnyOf() != null || schema.getOneOf() != null) {
            return schema;
        }
        Set<String> types = new LinkedHashSet<>();
        if (schema.getTypes() != null) {
            types.addAll(schema.getTypes());
        } else if (schema.getType() != null) {
            types.add(schema.getType());
        }
        if (!types.isEmpty()) {
            types.add(NULL_TYPE);
            schema.setTypes(types);
            schema.setType(null);
        }
        return schema;
    }
}
