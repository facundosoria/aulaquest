package com.utn.tpi.roadmap.common.config;

import com.utn.tpi.roadmap.common.web.RoadmapErrorCode;
import com.utn.tpi.roadmap.common.web.ValidationErrorCode;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Contrato OpenAPI que exige el Gateway para dar de alta el micro.
 */
@Configuration
public class SpringDocConfig {

    /** Nombre del esquema de error de Spring en el OpenAPI. */
    private static final String PROBLEM_DETAIL_SCHEMA = "ProblemDetail";

    /**
     * Contrato OpenAPI.
     * @param name nombre del artefacto
     * @param description descripción del artefacto
     * @param version versión del pom
     * @return la definición OpenAPI
     */
    @Bean
    public OpenAPI openApi(@Value("${spring.application.name}") String name,
                           @Value("${app.desc}") String description,
                           @Value("${app.version}") String version) {
        return new OpenAPI().info(new Info().title(name).description(description).version(version));
    }

    /**
     * Completa el esquema {@code ProblemDetail} del contrato común: documenta
     * {@code code} y {@code errors[].code} como enums y agrega los miembros que
     * el servicio siempre emite ({@code params}, {@code errors}, {@code timestamp},
     * {@code trace_id}).
     * @return el customizer del contrato
     */
    @Bean
    public OpenApiCustomizer errorContractCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> problem = openApi.getComponents().getSchemas().get(PROBLEM_DETAIL_SCHEMA);
            if (problem == null) {
                return;
            }
            if (problem.getProperties() == null) {
                problem.setProperties(new LinkedHashMap<>());
            }
            problem.addProperty("code", new StringSchema()
                    .description("Identificador estable del error (enum de RoadmapErrorCode)")
                    ._enum(names(RoadmapErrorCode.values())));
            problem.addProperty("params", new ObjectSchema()
                    .description("Datos variables del mensaje, con nombre; {} si no aplica"));
            problem.addProperty("errors", errorArray());
            problem.addProperty("timestamp", new StringSchema().format("date-time")
                    .description("Momento del error, ISO-8601 en UTC"));
            problem.addProperty("trace_id", new StringSchema()
                    .description("traceId del gateway; se omite si no vino"));
        };
    }

    private static ArraySchema errorArray() {
        Schema<?> item = new ObjectSchema();
        item.addProperty("field", new StringSchema());
        item.addProperty("code", new StringSchema()._enum(names(ValidationErrorCode.values())));
        item.addProperty("params", new ObjectSchema().description("min/max/allowed del campo"));
        ArraySchema errors = new ArraySchema();
        errors.setItems(item);
        errors.setDescription("Errores de validación por campo; [] si no aplica");
        return errors;
    }

    private static <E extends Enum<E>> List<String> names(E... values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
