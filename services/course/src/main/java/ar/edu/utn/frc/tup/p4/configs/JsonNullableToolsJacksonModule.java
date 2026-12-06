package ar.edu.utn.frc.tup.p4.configs;

import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Bridges OpenApi Tools JsonNullable with Jackson 3 used by Spring Boot 4.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings({"PMD.CommentSize", "PMD.MissingSerialVersionUID",
        "PMD.ConstructorCallsOverridableMethod", "PMD.AvoidUncheckedExceptionsInSignatures",
        "PMD.AvoidDuplicateLiterals"})
public class JsonNullableToolsJacksonModule extends SimpleModule {

    private static final long serialVersionUID = 1L;

    /**
     * Initializes the Jackson 3 module with JsonNullable handlers.
     */
    @SuppressWarnings("unchecked")
    public JsonNullableToolsJacksonModule() {
        super("JsonNullableToolsJacksonModule");
        addSerializer((Class<JsonNullable<?>>) (Class<?>) JsonNullable.class, new JsonNullableSerializer());
        addDeserializer((Class<JsonNullable<?>>) (Class<?>) JsonNullable.class, new JsonNullableDeserializer());
    }

    /**
     * Registers this module into Spring Boot's JsonMapper builder.
     * @return customizer
     */
    @Bean
    public JsonMapperBuilderCustomizer jsonNullableToolsJacksonCustomizer() {
        return builder -> builder.addModule(this);
    }

    /** Serializer for JsonNullable instances. */
    @SuppressWarnings("PMD.AvoidUncheckedExceptionsInSignatures")
    private static final class JsonNullableSerializer extends ValueSerializer<JsonNullable<?>> {
        @Override
        public boolean isEmpty(SerializationContext ctxt, JsonNullable<?> value) {
            return value == null || !value.isPresent();
        }

        @Override
        public void serialize(JsonNullable<?> value, JsonGenerator gen, SerializationContext ctxt) throws JacksonException {
            if (value == null || !value.isPresent()) {
                gen.writeNull();
            } else {
                Object content = value.get();
                if (content == null) {
                    gen.writeNull();
                } else {
                    ctxt.writeValue(gen, content);
                }
            }
        }
    }

    /** Contextual deserializer for JsonNullable instances. */
    @SuppressWarnings("PMD.AvoidUncheckedExceptionsInSignatures")
    private static class JsonNullableDeserializer extends ValueDeserializer<JsonNullable<?>> {
        /** The wrapped target type. */
        private final JavaType valueType;
        /** The deserializer for the inner value. */
        private final ValueDeserializer<Object> valueDeserializer;

        JsonNullableDeserializer() {
            this(null, null);
        }

        @SuppressWarnings("unchecked")
        JsonNullableDeserializer(JavaType type, ValueDeserializer<?> deserializer) {
            this.valueType = type;
            this.valueDeserializer = (ValueDeserializer<Object>) deserializer;
        }

        @Override
        public ValueDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
            JavaType contentType = null;
            if (property != null) {
                JavaType propType = property.getType();
                if (propType != null && propType.containedTypeCount() > 0) {
                    contentType = propType.containedType(0);
                }
            }
            if (contentType == null && valueType != null) {
                contentType = valueType;
            }
            if (contentType == null) {
                contentType = ctxt.constructType(Object.class);
            }

            if (property != null && ("authoring_enabled".equals(property.getName())
                    || "authoringEnabled".equals(property.getName()))) {
                return new StrictBooleanJsonNullableDeserializer();
            }

            ValueDeserializer<Object> deser = ctxt.findContextualValueDeserializer(contentType, property);
            return new JsonNullableDeserializer(contentType, deser);
        }

        @Override
        public JsonNullable<?> deserialize(JsonParser parser, DeserializationContext ctxt) throws JacksonException {
            JsonToken token = parser.currentToken();
            if (token == null) {
                token = parser.nextToken();
            }
            if (token == JsonToken.VALUE_NULL) {
                return JsonNullable.of(null);
            }
            Object result = (valueDeserializer != null)
                    ? valueDeserializer.deserialize(parser, ctxt)
                    : parser.readValueAs(Object.class);
            return JsonNullable.of(result);
        }

        @Override
        public Object getNullValue(DeserializationContext ctxt) {
            return JsonNullable.of(null);
        }

        @Override
        public Object getAbsentValue(DeserializationContext ctxt) {
            return JsonNullable.undefined();
        }

        @Override
        public Object getEmptyValue(DeserializationContext ctxt) {
            return JsonNullable.undefined();
        }
    }

    /** Strict boolean deserializer preventing string to boolean coercion. */
    @SuppressWarnings("PMD.AvoidUncheckedExceptionsInSignatures")
    private static final class StrictBooleanJsonNullableDeserializer extends ValueDeserializer<JsonNullable<Boolean>> {
        @Override
        public JsonNullable<Boolean> deserialize(JsonParser parser, DeserializationContext ctxt) throws JacksonException {
            JsonToken token = parser.currentToken();
            if (token == null) {
                token = parser.nextToken();
            }
            if (token == JsonToken.VALUE_TRUE) {
                return JsonNullable.of(Boolean.TRUE);
            }
            if (token == JsonToken.VALUE_FALSE) {
                return JsonNullable.of(Boolean.FALSE);
            }
            if (token == JsonToken.VALUE_NULL) {
                return JsonNullable.of(null);
            }
            return ctxt.reportInputMismatch(Boolean.class, "authoring_enabled must be a JSON boolean");
        }

        @Override
        public Object getNullValue(DeserializationContext ctxt) {
            return JsonNullable.of(null);
        }

        @Override
        public Object getAbsentValue(DeserializationContext ctxt) {
            return JsonNullable.undefined();
        }

        @Override
        public Object getEmptyValue(DeserializationContext ctxt) {
            return JsonNullable.undefined();
        }
    }
}
