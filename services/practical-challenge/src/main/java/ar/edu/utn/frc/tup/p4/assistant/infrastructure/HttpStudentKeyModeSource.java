package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assistant.domain.StudentKeyModeSource;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * Reads the course student key mode through the gateway. Lookup failures remain unresolved.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
@SuppressWarnings("PMD.CommentSize")
public final class HttpStudentKeyModeSource implements StudentKeyModeSource {

    /** Cliente con el timeout corto de esta consulta. */
    private final RestClient http;

    /** Proveedor del token de servicio. */
    private final ServiceTokenClient tokens;

    /** Ajustes del endpoint. */
    private final AssistantProperties.Http properties;

    /**
     * Crea la fuente.
     * @param studentKeyRestClient cliente del gateway con el timeout de esta consulta
     * @param serviceTokenClient proveedor del token de servicio
     * @param assistantProperties ajustes del endpoint
     */
    public HttpStudentKeyModeSource(@Qualifier(AssistantHttpConfiguration.STUDENT_KEY_CLIENT_BEAN)
            RestClient studentKeyRestClient, ServiceTokenClient serviceTokenClient,
            AssistantProperties assistantProperties) {
        this.http = studentKeyRestClient;
        this.tokens = serviceTokenClient;
        this.properties = assistantProperties.http();
    }

    @Override
    public StudentKeyMode practiceMode(UUID organizationId, String courseCohortId) {
        if (organizationId == null || courseCohortId == null || courseCohortId.isBlank()) {
            return StudentKeyMode.SYSTEM_ONLY;
        }
        try {
            String path = UriComponentsBuilder.fromUriString(properties.studentKeyModePath())
                    .queryParam("course_id", courseCohortId).build().toUriString();
            String uri = CohortOrganizationResolver.withOrganization(path, organizationId);
            String token = tokens.token(properties.audience(), properties.scope(), organizationId);
            JsonNode answer = http.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            String value = answer == null ? null : answer.path("practice_mode").asString(null);
            if (value == null || value.isBlank()) {
                return StudentKeyMode.UNRESOLVED;
            }
            try {
                StudentKeyMode mode = StudentKeyMode.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
                return mode == StudentKeyMode.UNRESOLVED ? StudentKeyMode.UNRESOLVED : mode;
            } catch (IllegalArgumentException invalid) {
                return StudentKeyMode.UNRESOLVED;
            }
        } catch (HttpClientErrorException.NotFound absent) {
            return StudentKeyMode.SYSTEM_ONLY;
        } catch (RuntimeException failure) {
            log.warn("Student key mode lookup failed: {}", failure.getClass().getSimpleName());
            return StudentKeyMode.UNRESOLVED;
        }
    }
}
