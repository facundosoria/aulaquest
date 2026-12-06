package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.service.NodeCountedAttemptQuery;
import ar.edu.utn.frc.tup.p4.shared.api.progress.NodeCountedAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.NodeAttemptState;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests covering request delegation and identity extraction in {@link NodeAttemptController}.
 */
class NodeAttemptControllerTest {

    private NodeCountedAttemptQuery query;
    private NodeAttemptController controller;

    private final UUID userId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        query = mock(NodeCountedAttemptQuery.class);
        controller = new NodeAttemptController(query);
    }

    @Test
    @DisplayName("getOwnNodeCountedAttempt extracts identity and delegates to use case")
    void getOwnNodeCountedAttemptDelegatesProperly() {
        Authentication auth = organized(new UsernamePasswordAuthenticationToken(
                userId.toString(), "n/a", List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));

        NodeCountedAttemptResponse expected = new NodeCountedAttemptResponse(
                userId, courseId, nodeId, challengeId, NodeAttemptState.NO_ATTEMPTS,
                null, null, null, null, 0, 1, 100, null);

        when(query.read(eq(userId), eq(List.of("ROLE_STUDENT")), any(), eq(courseId), eq(nodeId), eq(challengeId), eq(null)))
                .thenReturn(expected);

        ResponseEntity<NodeCountedAttemptResponse> response = controller.getOwnNodeCountedAttempt(
                courseId, nodeId, challengeId, auth);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isEqualTo(expected);
    }

    @Test
    @DisplayName("getStudentNodeCountedAttempt extracts identity and delegates target student")
    void getStudentNodeCountedAttemptDelegatesTargetStudent() {
        Authentication auth = organized(new UsernamePasswordAuthenticationToken(
                userId.toString(), "n/a", List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))));

        NodeCountedAttemptResponse expected = new NodeCountedAttemptResponse(
                studentId, courseId, nodeId, challengeId, NodeAttemptState.NO_ATTEMPTS,
                null, null, null, null, 1, 0, 100, null);

        when(query.read(eq(userId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(nodeId), eq(challengeId), eq(studentId)))
                .thenReturn(expected);

        ResponseEntity<NodeCountedAttemptResponse> response = controller.getStudentNodeCountedAttempt(
                courseId, studentId, nodeId, challengeId, auth);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isEqualTo(expected);
    }

    @Test
    @DisplayName("extractUserId throws InvalidIdentityException when authentication name is not a valid UUID")
    void extractUserIdFailsOnInvalidName() {
        Authentication invalidAuth = new UsernamePasswordAuthenticationToken("not-a-uuid", "n/a");

        assertThatThrownBy(() -> controller.getOwnNodeCountedAttempt(courseId, nodeId, challengeId, invalidAuth))
                .isInstanceOf(InvalidIdentityException.class);
    }

    private static Authentication organized(AbstractAuthenticationToken authentication) {
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
