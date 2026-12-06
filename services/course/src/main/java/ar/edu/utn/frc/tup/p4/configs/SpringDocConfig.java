package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Doc configuration class.
 */
@Configuration
public class SpringDocConfig {

    /** Name used by generated API security requirements for the access cookie. */
    private static final String COOKIE_AUTH = "CookieAuth";

    /** Name used by generated API security requirements for principal type. */
    private static final String GATEWAY_PRINCIPAL_TYPE = "GatewayPrincipalType";

    /** Name used by generated API security requirements for user identifier. */
    private static final String GATEWAY_USER_ID = "GatewayUserId";

    /** Name used by generated API security requirements for user roles. */
    private static final String GATEWAY_USER_ROLES = "GatewayUserRoles";

    /** Name used by generated API security requirements for service identifier. */
    private static final String GATEWAY_SERVICE_ID = "GatewayServiceId";

    /** Name used by generated API security requirements for service scopes. */
    private static final String GATEWAY_SERVICE_SCOPES = "GatewayServiceScopes";

    /**
     * The app name mapped from application config.
     */
    @Value("${app.url}") private String url;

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

        Server server = new Server()
                .url(url)
                .description(appDescription);

        return new OpenAPI()
                .components(securityComponents())
                .info(info)
                .addServersItem(server);
    }

    private static Components securityComponents() {
        return new Components()
                .addSecuritySchemes(COOKIE_AUTH,
                        apiKey(SecurityScheme.In.COOKIE, "fu_at",
                                "HttpOnly access-token cookie validated by the API Gateway."))
                .addSecuritySchemes(GATEWAY_PRINCIPAL_TYPE,
                        apiKey(SecurityScheme.In.HEADER,
                                IdentityHeaders.PRINCIPAL_TYPE,
                                "Principal type: user or service."))
                .addSecuritySchemes(GATEWAY_USER_ID,
                        apiKey(SecurityScheme.In.HEADER,
                                IdentityHeaders.USER_ID,
                                "Authenticated user UUID."))
                .addSecuritySchemes(GATEWAY_USER_ROLES,
                        apiKey(SecurityScheme.In.HEADER,
                                IdentityHeaders.USER_ROLES,
                                "Comma-separated user roles, for example GESTOR."))
                .addSecuritySchemes(GATEWAY_SERVICE_ID,
                        apiKey(SecurityScheme.In.HEADER,
                                IdentityHeaders.SERVICE_ID,
                                "Authenticated service identifier."))
                .addSecuritySchemes(GATEWAY_SERVICE_SCOPES,
                        apiKey(SecurityScheme.In.HEADER,
                                IdentityHeaders.SERVICE_SCOPES,
                                "Comma-separated service scopes."));
    }

    private static SecurityScheme apiKey(SecurityScheme.In location, String name,
                                         String description) {
        return new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(location)
                .name(name)
                .description(description);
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

    /**
     * Publishes the {@code JsonNullable} properties of the DTOs as nullable.
     * @return the converter that adds {@code null} to their schema type
     */
    @Bean
    public JsonNullableModelConverter jsonNullableModelConverter() {
        return new JsonNullableModelConverter();
    }
}
