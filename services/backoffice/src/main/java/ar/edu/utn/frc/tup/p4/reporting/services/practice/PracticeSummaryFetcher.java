package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.reporting.configs.t05.PracticeClient;
import ar.edu.utn.frc.tup.p4.reporting.configs.t05.PracticeClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.configs.t05.T05ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.practice.PracticeSummaryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Reads the attempt summary of one course from practical-challenge-service
 * (T05), with a token that asserts the organization of the course. A 401 or
 * 403 or an outage would repeat for every course, so it stops the refresh; a
 * missing course or an incoherent answer only skips that course.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = PracticeClientConfig.ENABLED_PROPERTY, havingValue = "true")
public class PracticeSummaryFetcher {

    /** Status of an answer that carries the counters of the course. */
    private static final String STATUS_AVAILABLE = "AVAILABLE";

    /** Status of the answer for a course Practicals has no attempts for. */
    private static final String STATUS_NO_DATA = "NO_DATA";

    /** Client of practical-challenge-service and the token provider. */
    private final PracticeClient client;

    /** Audience, scope and path of the read. */
    private final T05ClientProperties properties;

    /**
     * Reads the summary of a course.
     *
     * @param courseId course cohort
     * @param organizationId organization the course is registered under
     * @return what the read ended in
     */
    public PracticeSummaryFetch fetch(String courseId, UUID organizationId) {
        String scope = properties.getSummaryScope();
        try {
            String token = client.tokens().tokenForOrganization(properties.getAudience(), scope, organizationId);
            PracticeSummaryResponse body = client.http().get()
                    .uri(properties.getSummaryPath(), courseId)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(PracticeSummaryResponse.class);
            return interpret(courseId, body);
        } catch (HttpClientErrorException rejected) {
            if (rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                // A rejected token is not reused for the next course of this organization.
                client.tokens().invalidateForOrganization(properties.getAudience(), scope, organizationId);
            }
            log.warn("Practicals answered {} to the attempt summary of a course (scope {})",
                    rejected.getStatusCode().value(), scope);
            return isRejectedService(rejected) ? PracticeSummaryFetch.stop() : PracticeSummaryFetch.skip();
        } catch (RestClientException unavailable) {
            log.warn("Practicals is unavailable for the attempt summaries: {}",
                    unavailable.getClass().getSimpleName());
            return PracticeSummaryFetch.stop();
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for the attempt summaries of Practicals");
            return PracticeSummaryFetch.stop();
        }
    }

    // NO_DATA is only what Practicals says it is. An empty body, a missing
    // status or counter, or a status this client does not know is an answer it
    // cannot trust: the course is skipped and its last stored counts stay.
    private static PracticeSummaryFetch interpret(String courseId, PracticeSummaryResponse body) {
        String status = body == null ? null : body.getStatus();
        if (STATUS_NO_DATA.equals(status)) {
            return PracticeSummaryFetch.noData();
        }
        if (!STATUS_AVAILABLE.equals(status)) {
            log.warn("Practicals sent an empty or unknown attempt summary for course {}: skipped", courseId);
            return PracticeSummaryFetch.skip();
        }
        PracticeSummaryResponse.Attempts attempts = body.getAttempts();
        if (attempts == null || !isCoherent(attempts)) {
            log.warn("Practicals sent incomplete or incoherent attempt counters for course {}: skipped", courseId);
            return PracticeSummaryFetch.skip();
        }
        return PracticeSummaryFetch.found(attempts);
    }

    // The same rule as the check of the table: a late attempt is a submitted one.
    private static boolean isCoherent(PracticeSummaryResponse.Attempts attempts) {
        Integer total = attempts.getTotal();
        Integer submitted = attempts.getSubmitted();
        Integer late = attempts.getLate();
        return total != null && submitted != null && late != null
                && late >= 0 && late <= submitted && submitted <= total;
    }

    private static boolean isRejectedService(HttpClientErrorException rejected) {
        return rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)
                || rejected.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN);
    }
}
