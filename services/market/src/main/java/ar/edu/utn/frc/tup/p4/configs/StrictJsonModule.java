package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.validation.RejectUnknownProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.module.SimpleModule;

/**
 * Jackson module, registered by Spring Boot as a bean, that rejects unknown
 * properties only on types annotated with {@link RejectUnknownProperties}.
 *
 * <p>The application keeps ignoring unknown properties everywhere else. Jackson
 * 3 cannot enable the failure per class through {@code @JsonIgnoreProperties},
 * so a problem handler raises the standard {@link UnrecognizedPropertyException},
 * which the HTTP advice already reports as a 400 naming the property.</p>
 */
@Component
public class StrictJsonModule extends SimpleModule {

    /** Serialization identifier for this Jackson module. */
    private static final long serialVersionUID = 1L;

    /** Creates the module with a stable name. */
    public StrictJsonModule() {
        super("market-strict-json");
    }

    /**
     * Registers the unknown-property handler.
     *
     * @param context module setup context
     */
    @Override
    public void setupModule(SetupContext context) {
        super.setupModule(context);
        context.addHandler(new RejectUnknownPropertiesHandler());
    }

    /**
     * Raises {@link UnrecognizedPropertyException} for annotated types and lets
     * Jackson apply its default handling otherwise.
     */
    static final class RejectUnknownPropertiesHandler extends DeserializationProblemHandler {

        /**
         * Rejects the unknown property when its owner is annotated.
         *
         * @param context current deserialization context
         * @param parser parser positioned on the unknown property
         * @param deserializer deserializer of the owning type
         * @param beanOrClass instance or class being deserialized
         * @param propertyName unknown property name
         * @return false for types that are not annotated
         */
        @Override
        public boolean handleUnknownProperty(DeserializationContext context, JsonParser parser,
                                             ValueDeserializer<?> deserializer, Object beanOrClass,
                                             String propertyName) {
            Class<?> type = beanOrClass instanceof Class<?> raw ? raw : beanOrClass.getClass();
            if (type.isAnnotationPresent(RejectUnknownProperties.class)) {
                throw UnrecognizedPropertyException.from(parser, beanOrClass, propertyName,
                        deserializer.getKnownPropertyNames());
            }
            return false;
        }
    }
}
