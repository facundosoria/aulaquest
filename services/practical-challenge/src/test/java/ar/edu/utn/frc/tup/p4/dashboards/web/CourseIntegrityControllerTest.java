package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseIntegrityService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.TestingAuthenticationToken;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The board audits one read per attempt it returns and needs the evidence permission. */
class CourseIntegrityControllerTest {

    private final CourseIntegrityService service = mock(CourseIntegrityService.class);
    private final EvidenceAccessAuditService audit = mock(EvidenceAccessAuditService.class);
    private final ClientIpResolver ip = mock(ClientIpResolver.class);
    private final CourseIntegrityController controller = new CourseIntegrityController(service, audit, ip);

    @Test
    void returnsThePageAndAuditsEveryAttemptItExposes() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(ip.resolve(request)).thenReturn("10.0.0.1");
        CourseIntegrityResponse body = new CourseIntegrityResponse("course-1", "challenge-1", Instant.now(), null,
                List.of(new CourseIntegrityResponse.Row("a-1", "s-1", true, 2, 0, 2, 0.5, "MEDIUM", "DONE", "ENVIRONMENT", null, null, null, null, null, null),
                        new CourseIntegrityResponse.Row("a-2", "s-2", false, 0, 1, 1, null, "NONE", "NOT_REGISTERED",
                                "LEGACY", null, null, null, null, null, null)));
        when(service.board("course-1", "challenge-1", null, 10, null, "prof-1")).thenReturn(body);

        ResponseEntity<CourseIntegrityResponse> response = controller.integrity("course-1", "challenge-1", null, 10,
                null, "prof-1", new TestingAuthenticationToken("prof-1", "n", "ROLE_PROFESSOR", "ROLE_PERSON"),
                request);

        assertThat(response.getBody()).isSameAs(body);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("private, no-store");
        ArgumentCaptor<EvidenceAccessAuditService.Read> reads = ArgumentCaptor.forClass(
                EvidenceAccessAuditService.Read.class);
        verify(audit, times(2)).granted(reads.capture());
        assertThat(reads.getAllValues()).extracting(EvidenceAccessAuditService.Read::attemptId)
                .containsExactly("a-1", "a-2");
        assertThat(reads.getAllValues()).extracting(EvidenceAccessAuditService.Read::action)
                .containsOnly("INTEGRITY_BOARD");
        assertThat(reads.getAllValues().get(0).actorRoles()).isEqualTo("ROLE_PROFESSOR");
        assertThat(reads.getAllValues().get(0).sourceIp()).isEqualTo("10.0.0.1");
    }

    @Test
    void theHandlerNeedsTheEvidencePermissionForProfessorsAndIsNeverFinal() throws Exception {
        assertThat(Modifier.isFinal(CourseIntegrityController.class.getModifiers())).isFalse();
        for (Method method : CourseIntegrityController.class.getDeclaredMethods()) {
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            if (permission != null) {
                assertThat(permission.value()).isEqualTo("practical-challenge.assessment-evidence.read");
                assertThat(permission.legacyRoles()).containsExactly("PROFESSOR");
                assertThat(Modifier.isFinal(method.getModifiers())).isFalse();
            }
        }
    }

    @Test
    void passesTheSearchToTheService() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        CourseIntegrityResponse body = new CourseIntegrityResponse("course-1", "challenge-1", Instant.now(), null,
                List.of());
        when(service.board("course-1", "challenge-1", "a-0", 10, "alpha", "prof-1")).thenReturn(body);

        ResponseEntity<CourseIntegrityResponse> response = controller.integrity("course-1", "challenge-1", "a-0", 10,
                "alpha", "prof-1", new TestingAuthenticationToken("prof-1", "n", "ROLE_PROFESSOR", "ROLE_PERSON"),
                request);

        assertThat(response.getBody()).isSameAs(body);
    }
}
