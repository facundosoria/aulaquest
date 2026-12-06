package com.utn.tpi.roadmap.graph.schema;

import org.springframework.stereotype.Component;
import tools.jackson.databind.module.SimpleModule;

/**
 * Registra {@link ClosedSchemaProblemHandler} en el JsonMapper de Spring MVC.
 * Spring Boot suma todo bean JacksonModule, también en los @WebMvcTest.
 */
@Component
public final class ClosedSchemaModule extends SimpleModule {

    private static final long serialVersionUID = 1L;

    /**
     * Módulo con nombre propio, para que Jackson no lo registre dos veces.
     */
    public ClosedSchemaModule() {
        super("closed-schema");
    }

    @Override
    public void setupModule(SetupContext context) {
        super.setupModule(context);
        context.addHandler(new ClosedSchemaProblemHandler());
    }
}
