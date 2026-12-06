package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.SectionContentSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionNavigationSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionPresentationSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionStudentExperienceSettingsDto;
import lombok.NoArgsConstructor;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.Set;

/** Enforces the closed editorial contract without changing existing API payloads. */
@Configuration(proxyBeanMethods = false)
@NoArgsConstructor
public final class StrictSectionSettingsPayloadHandler extends DeserializationProblemHandler {

    /** Only these settings types reject unknown properties. */
    private static final Set<Class<?>> STRICT_TYPES = Set.of(
            SectionSettingsRequestDto.class, SectionContentSettingsDto.class,
            SectionPresentationSettingsDto.class, SectionNavigationSettingsDto.class,
            SectionStudentExperienceSettingsDto.class);

    /**
     * Registers this policy in the HTTP JSON mapper.
     * @return mapper customization
     */
    @Bean
    public JsonMapperBuilderCustomizer strictSectionSettingsCustomizer() {
        return builder -> builder.addHandler(this);
    }

    @Override
    public boolean handleUnknownProperty(DeserializationContext context, JsonParser parser,
                                         ValueDeserializer<?> deserializer, Object beanOrClass,
                                         String propertyName) {
        Class<?> type = beanOrClass instanceof Class<?> beanClass ? beanClass : beanOrClass.getClass();
        if (isStrict(type)) {
            throw UnrecognizedPropertyException.from(parser, beanOrClass, propertyName, null);
        }
        return false;
    }

    /**
     * Identifies types governed by the settings contract.
     * @param type deserialized type
     * @return whether unknown properties must fail
     */
    public static boolean isStrict(Class<?> type) {
        return type != null && STRICT_TYPES.contains(type);
    }
}
