package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.configs.StrictJsonModule;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test helpers that speak the REST wire format of the service (snake_case).
 *
 * <p>Standalone MockMvc setups do not load Spring Boot's auto-configured Jackson mapper, and the
 * {@code ObjectMapper} bean of the application serves the Kafka and outbox payloads. There is no
 * global naming strategy: the HTTP DTOs carry explicit {@code @JsonProperty} names, so a plain
 * mapper is enough to mirror what the REST layer really sends and accepts.</p>
 */
public final class RestWire {

    private RestWire() {
    }

    /**
     * Message converter for {@code MockMvcBuilders.standaloneSetup(...).setMessageConverters(...)}.
     *
     * @return a Jackson 3 converter with no naming strategy
     */
    public static JacksonJsonHttpMessageConverter converter() {
        return new JacksonJsonHttpMessageConverter(JsonMapper.builder());
    }

    /**
     * Like {@link #converter()}, plus the application's {@link StrictJsonModule}, so DTOs marked
     * {@code @RejectUnknownProperties} reject unknown fields as they do in the running service.
     *
     * @return a Jackson 3 converter with no naming strategy and strict unknown-property handling
     */
    public static JacksonJsonHttpMessageConverter strictConverter() {
        return new JacksonJsonHttpMessageConverter(JsonMapper.builder().addModule(new StrictJsonModule()));
    }

    /**
     * Mapper to serialize request DTOs the way the frontend sends them.
     *
     * @return a Jackson 2 mapper with no naming strategy, with the classpath modules
     *     (e.g. JavaTimeModule) registered like the application's {@code ObjectMapper} bean
     */
    public static ObjectMapper requestMapper() {
        return new ObjectMapper().findAndRegisterModules();
    }
}
