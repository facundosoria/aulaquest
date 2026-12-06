package ar.edu.utn.frc.tup.p4.outbox.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.service.FailedOutboxEventsQuery;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.FailedEventPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Unit tests verifying HTTP controller endpoint delegations in {@link OutboxAdminController}.
 */
@ExtendWith(MockitoExtension.class)
class OutboxAdminControllerTest {

    @Mock
    private FailedOutboxEventsQuery failedOutboxEventsQuery;

    @Mock
    private OutboxPurgeService outboxPurgeService;

    /** Controller under test. */
    private OutboxAdminController controller;

    /** Initializes controller fixture before each test execution. */
    @BeforeEach
    void setUp() {
        controller = new OutboxAdminController(failedOutboxEventsQuery, outboxPurgeService);
    }

    /**
     * Verifies that GET /admin/outbox/failed delegates to FailedOutboxEventsQuery
     * and maps the returned Spring Data page into a FailedEventPageResponse DTO.
     */
    @Test
    @DisplayName("GET /failed returns 200 OK with paginated list of permanently failed events")
    void getFailedEventsReturnsPageResponse() {
        PageRequest pageable = PageRequest.of(0, 20);
        when(failedOutboxEventsQuery.findFailedEvents(TestOrganizations.TEST_ORGANIZATION, pageable))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        ResponseEntity<FailedEventPageResponse> response = controller.getFailedEvents(pageable, admin());

        // Verify HTTP 200 and presence of body
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();

        // Verify delegation to query service
        verify(failedOutboxEventsQuery).findFailedEvents(TestOrganizations.TEST_ORGANIZATION, pageable);
    }

    /**
     * Verifies that POST /admin/outbox/purge correctly extracts request parameters
     * (retention_days and max_batches) and forwards them to OutboxPurgeService.
     */
    @Test
    @DisplayName("POST /purge delegates custom retention days and max batches overrides to service")
    void purgeOutboxDelegatesToServiceWithParameters() {
        LocalDateTime cutoff = LocalDateTime.parse("2026-10-01T03:00:00");
        when(outboxPurgeService.purge(7, 10, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(new OutboxPurgeResponse(15, 3, cutoff, 120L));

        OutboxPurgeRequest request = new OutboxPurgeRequest(7, 10);
        ResponseEntity<OutboxPurgeResponse> response = controller.purgeOutbox(request, admin());

        // Verify response payload attributes
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().deletedCount()).isEqualTo(15);
        assertThat(response.getBody().batchesProcessed()).isEqualTo(3);
        assertThat(response.getBody().cutoffTimestamp()).isEqualTo(cutoff);
        assertThat(response.getBody().durationMs()).isEqualTo(120L);

        // Verify delegation with extracted parameters
        verify(outboxPurgeService).purge(7, 10, TestOrganizations.TEST_ORGANIZATION);
    }

    /**
     * Verifies that POST /admin/outbox/purge accepts a null or empty request body,
     * passing null overrides to trigger the system-configured default settings.
     */
    @Test
    @DisplayName("POST /purge accepts null request body and triggers default system settings")
    void purgeOutboxAcceptsNullRequest() {
        LocalDateTime cutoff = LocalDateTime.parse("2026-09-26T03:00:00");
        when(outboxPurgeService.purge(null, null, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(new OutboxPurgeResponse(0, 0, cutoff, 5L));

        ResponseEntity<OutboxPurgeResponse> response = controller.purgeOutbox(null, admin());

        // Verify response payload
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().deletedCount()).isZero();

        // Verify delegation with null parameter overrides
        verify(outboxPurgeService).purge(null, null, TestOrganizations.TEST_ORGANIZATION);
    }

    private static Authentication admin() {
        var authentication = new UsernamePasswordAuthenticationToken(
                UUID.randomUUID().toString(), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
