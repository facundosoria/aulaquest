package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.servers.Server;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Spring Doc configuration class.
 */
@Configuration
public class SpringDocConfig {

    /** Name of the schema that documents the problem {@code code} values. */
    static final String ERROR_CODE_SCHEMA = "EngineErrorCode";

    /**
     * The app name mapped from application config.
     */
    @Value("${app.url:}") private String url;

    /**
     * The developer name mapped from application config.
     */
    @Value("${app.dev-name}")private String devName;

    /**
     * The developer email mapped from application config.
     */
    @Value("${app.dev-email}")private String devEmail;

    /**
     * The open api bean.
     * @param appName the name of this app to be added in Open API
     * @param appDescription the description to be added in Open API
     * @param appVersion the version to be added in Open API
     * @return the open api configuration.
     */
    @Bean
    public OpenAPI openApi(@Value("${app.name}") String appName,
                            @Value("${app.desc}") String appDescription,
                            @Value("${app.version}") String appVersion) {
        Info info = new Info()
                .title(appName)
                .version(appVersion)
                .description(appDescription)
                .contact(
                        new Contact()
                                .name(devName)
                                .email(devEmail));

        OpenAPI openApi = new OpenAPI()
                .components(new Components().addSchemas(ERROR_CODE_SCHEMA, errorCodeSchema()))
                .info(info);
        if (StringUtils.hasText(url)) {
            openApi.addServersItem(new Server().url(url).description(appDescription));
        }
        return openApi;
    }

    /**
     * Every value the {@code code} member of a problem response can take (issue #270).
     * @return enum schema of the engine error codes
     */
    static StringSchema errorCodeSchema() {
        StringSchema schema = new StringSchema();
        schema.setDescription("Stable code of every problem+json response; the frontend chooses its text by it. "
                + "Engine business codes carry the ENGINE_ prefix; validated Practical provider and preflight codes "
                + "retain their PRACTICAL_ names, and the validated Theoretical audience refusal keeps "
                + "CHALLENGE_NOT_AVAILABLE_FOR_STUDENT. VALIDATION_* codes appear inside errors[].");
        Arrays.stream(EngineErrorCode.values()).map(Enum::name).forEach(schema::addEnumItem);
        return schema;
    }

    /**
     * The Model Resolver bean.
     * @param objectMapper The object mapper
     * @return the modelResolver to use in Open API
     */
    @Bean
    public ModelResolver modelResolver(ObjectMapper objectMapper) {
        return new ModelResolver(objectMapper);
    }
}
