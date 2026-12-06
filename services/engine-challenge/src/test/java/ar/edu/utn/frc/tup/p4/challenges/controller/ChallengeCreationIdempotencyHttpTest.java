package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ChallengeCreationIdempotencyHttpTest {
    private ChallengeLifecycle lifecycle;
    private ChallengeController controller;
    private Authentication authentication;
    private ChallengeCreateRequest request;
    private ChallengeResponse response;

    @BeforeEach
    void setUp() {
        lifecycle = mock(ChallengeLifecycle.class);
        controller = new ChallengeController(lifecycle, mock(ChallengeEditing.class), mock(ChallengeAttemptQueries.class),
                mock(ChallengeReads.class), mock(ChallengePreview.class), mock(ChallengeAuthoringParameters.class));
        authentication = mock(Authentication.class);
        UUID user = UUID.randomUUID();
        when(authentication.getName()).thenReturn(user.toString());
        when(authentication.getDetails()).thenReturn(GatewayPrincipal.user(UUID.randomUUID()));
        request = new ChallengeCreateRequest("Title", null, "THEORETICAL", "BASIC", 1, 50, null, null, null, null);
        response = mock(ChallengeResponse.class);
        when(lifecycle.create(eq(request), any(), any())).thenReturn(response);
    }

    @Test
    void absentHeaderIsPassedAsNullAndReturnsCreated() {
        assertThat(controller.create(request, null, authentication).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(lifecycle).create(eq(request), any(), isNull());
    }

    @Test
    void presentHeaderIsPassedThroughAndReturnsCreated() {
        assertThat(controller.create(request, "key-1234", authentication).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(lifecycle).create(eq(request), any(), eq("key-1234"));
    }

    @Test
    void conflictMapsToTheExpectedProblemCode() {
        ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory factory =
                new ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory(mock(tools.jackson.databind.ObjectMapper.class));
        var handler = new ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler(factory);
        var requestContext = mock(jakarta.servlet.http.HttpServletRequest.class);
        when(requestContext.getRequestURI()).thenReturn("/api/challenge");
        var result = handler.handleIdempotencyConflict(new IdempotencyKeyConflictException(), requestContext);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(result.getBody().getProperties()).containsEntry("code", "ENGINE_IDEMPOTENCY_KEY_REUSED");
    }
}
