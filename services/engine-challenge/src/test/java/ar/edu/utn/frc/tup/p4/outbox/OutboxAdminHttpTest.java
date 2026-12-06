package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventSummary;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.mockito.ArgumentCaptor;

/** HTTP contract tests for the new outbox administration route. */
@SpringBootTest(classes = OutboxAdminHttpTest.WebSlice.class, properties = "app.outbox.publisher-enabled=false")
@AutoConfigureMockMvc
class OutboxAdminHttpTest {
    private static final String ADMIN_FAILED_PATH = "/api/engine-challenge/admin/outbox/failed";
    private static final String ADMIN_PURGE_PATH = "/api/engine-challenge/admin/outbox/purge";
    private static final UUID ADMIN_USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID EVENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID AGGREGATE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Autowired
    private MockMvc http;

    @MockitoBean
    private OutboxEventRepository events;

    @MockitoBean
    private OutboxPurgeService outboxPurgeService;

    /**
     * Verifies that an administrator can retrieve a paginated view of failed outbox events,
     * confirming default page number (0), default page size (20), descending sort on createdAt,
     * and snake_case JSON field mapping in the response.
     */
    @Test
    void adminReadsTheFailedEventPageAndUsesTheLegacyDefaults() throws Exception {
        // Arrange: prepare a failed event fixture with retry count and error diagnostics
        OutboxEventSummary failedEvent = new OutboxEventSummary(
                EVENT_ID,
                AGGREGATE_ID,
                "CHALLENGE_COMPLETED",
                OutboxEventStatus.PENDING,
                5,
                "Kafka connection timeout after 5 retries",
                LocalDateTime.of(2026, 9, 20, 18, 30),
                LocalDateTime.of(2026, 9, 20, 18, 35),
                null);
        PageRequest defaultPage = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        when(events.findStuckSummaries(any(), eq(OutboxPublisher.ALERT_THRESHOLD), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(failedEvent), defaultPage, 1));

        // Act & Assert: perform GET with ADMIN role headers and verify response payload
        http.perform(asAdmin(get(ADMIN_FAILED_PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(EVENT_ID.toString()))
                .andExpect(jsonPath("$.content[0].aggregate_id").value(AGGREGATE_ID.toString()))
                .andExpect(jsonPath("$.content[0].event_type").value("CHALLENGE_COMPLETED"))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[0].attempt_count").value(5))
                .andExpect(jsonPath("$.content[0].last_error").value("Kafka connection timeout after 5 retries"))
                .andExpect(jsonPath("$.content[0].created_at").exists())
                .andExpect(jsonPath("$.content[0].publish_at").exists())
                .andExpect(jsonPath("$.content[0].publishing_started_at").doesNotExist())
                .andExpect(jsonPath("$.total_elements").value(1));

        // Verify the repository query received the expected Pageable parameters
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(events).findStuckSummaries(any(), eq(OutboxPublisher.ALERT_THRESHOLD), any(), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort()).isEqualTo(defaultPage.getSort());
    }

    /**
     * Verifies that requests to the failed events endpoint without authentication headers
     * are rejected with 401 Unauthorized problem details.
     */
    @Test
    void routeRequiresAnAuthenticatedUser() throws Exception {
        http.perform(get(ADMIN_FAILED_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.title").value("Not authenticated"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value(ADMIN_FAILED_PATH));
    }

    /**
     * Verifies that authenticated non-admin users (e.g. STUDENT) are rejected with
     * 403 Forbidden problem details when attempting to inspect failed events.
     */
    @Test
    void routeRequiresTheAdminRole() throws Exception {
        http.perform(asUser(get(ADMIN_FAILED_PATH), "STUDENT")
                        .header(IdentityHeaders.REQUEST_ID, "req-outbox-guard"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(jsonPath("$.title").value("Access denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail")
                        .value("You do not have permission for this operation."))
                .andExpect(jsonPath("$.request_id").value("req-outbox-guard"));
    }

    /**
     * Verifies that when no outbox events are in FAILED status, the endpoint returns
     * an empty page structure with total_elements equal to 0.
     */
    @Test
    void returnsAnEmptyPageWhenNoEventsHaveFailed() throws Exception {
        when(events.findStuckSummaries(any(), eq(OutboxPublisher.ALERT_THRESHOLD), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        http.perform(asAdmin(get(ADMIN_FAILED_PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    /**
     * Verifies that an administrator can trigger an on-demand outbox purge with explicit
     * retention days and batch limits, returning the expected summary metrics.
     */
    @Test
    void adminCanTriggerOutboxPurge() throws Exception {
        LocalDateTime cutoff = LocalDateTime.of(2026, 9, 26, 3, 0);
        when(outboxPurgeService.purge(eq(14), eq(50), eq(TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(new OutboxPurgeResponse(12, 2, cutoff, 85L));

        http.perform(asAdmin(post(ADMIN_PURGE_PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"retention_days\":14,\"max_batches\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted_count").value(12))
                .andExpect(jsonPath("$.batches_processed").value(2))
                .andExpect(jsonPath("$.duration_ms").value(85));

        verify(outboxPurgeService).purge(eq(14), eq(50), eq(TestOrganizations.TEST_ORGANIZATION));
    }

    /**
     * Verifies that triggering the purge endpoint with an empty HTTP request body
     * successfully passes null parameters to the service to utilize configured system defaults.
     */
    @Test
    void adminCanTriggerOutboxPurgeWithEmptyBody() throws Exception {
        LocalDateTime cutoff = LocalDateTime.of(2026, 9, 26, 3, 0);
        when(outboxPurgeService.purge(null, null, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(new OutboxPurgeResponse(0, 0, cutoff, 10L));

        http.perform(asAdmin(post(ADMIN_PURGE_PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted_count").value(0))
                .andExpect(jsonPath("$.batches_processed").value(0));

        verify(outboxPurgeService).purge(null, null, TestOrganizations.TEST_ORGANIZATION);
    }

    /**
     * Verifies that a purge request with negative retention days fails Bean Validation
     * with 400 Bad Request problem details.
     */
    @Test
    void purgeRejectsNegativeRetentionDays() throws Exception {
        http.perform(asAdmin(post(ADMIN_PURGE_PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"retention_days\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    /**
     * Verifies that a purge request with zero max_batches fails Bean Validation
     * with 400 Bad Request problem details.
     */
    @Test
    void purgeRejectsZeroMaxBatches() throws Exception {
        http.perform(asAdmin(post(ADMIN_PURGE_PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"max_batches\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    /**
     * Verifies that unauthenticated calls to the purge endpoint return 401 Unauthorized.
     */
    @Test
    void purgeRouteRequiresAnAuthenticatedUser() throws Exception {
        http.perform(post(ADMIN_PURGE_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"));
    }

    /**
     * Verifies that non-admin callers to the purge endpoint return 403 Forbidden.
     */
    @Test
    void purgeRouteRequiresTheAdminRole() throws Exception {
        http.perform(asUser(post(ADMIN_PURGE_PATH), "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return asUser(request, "ADMIN");
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ADMIN_USER_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({OutboxConfiguration.class, ClockConfig.class, SecurityConfig.class, GatewayIdentityFilter.class,
            CorrectionSignatureFilter.class, ProblemDetailsFactory.class, GlobalExceptionHandler.class, EngineAuthzProblemFactory.class})
    static class WebSlice {
    }
}
