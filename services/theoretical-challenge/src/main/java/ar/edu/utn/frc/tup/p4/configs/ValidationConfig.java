package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.hibernate.validator.HibernateValidatorConfiguration;
import org.hibernate.validator.spi.nodenameprovider.JavaBeanProperty;
import org.hibernate.validator.spi.nodenameprovider.Property;
import org.hibernate.validator.spi.nodenameprovider.PropertyNodeNameProvider;
import org.springframework.boot.validation.autoconfigure.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.Field;

/**
 * Los errores de validacion nombran los campos como estan en el JSON.
 *
 * <p>El JSON va en snake_case y Java en camelCase: el campo que en Java es
 * {@code itemVersionId} en el JSON es {@code item_version_id}. Sin esto, un 400
 * le diria al cliente que corrija {@code items[0].itemVersionId}, un campo que el
 * no mando ni conoce.</p>
 */
@Configuration(proxyBeanMethods = false)
public class ValidationConfig {

    /**
     * Le pasa a Hibernate Validator los nombres de {@code @JsonProperty}.
     *
     * @return el customizer que Spring Boot aplica al armar el validador
     */
    @Bean
    public ValidationConfigurationCustomizer jsonFieldNames() {
        return configuration -> {
            if (configuration instanceof HibernateValidatorConfiguration hibernate) {
                hibernate.propertyNodeNameProvider(new JsonNames());
            }
        };
    }

    /** El nombre de {@code @JsonProperty} si lo hay, y el de Java si no. */
    static final class JsonNames implements PropertyNodeNameProvider {

        @Override
        public String getName(final Property property) {
            if (property instanceof JavaBeanProperty bean) {
                try {
                    final Field field = bean.getDeclaringClass().getDeclaredField(bean.getName());
                    final JsonProperty json = field.getAnnotation(JsonProperty.class);
                    if (json != null && !json.value().isEmpty()) {
                        return json.value();
                    }
                } catch (NoSuchFieldException ignored) {
                    // Un getter sin campo detras, como isOrderUnique: se queda con su nombre.
                }
            }
            return property.getName();
        }
    }
}
