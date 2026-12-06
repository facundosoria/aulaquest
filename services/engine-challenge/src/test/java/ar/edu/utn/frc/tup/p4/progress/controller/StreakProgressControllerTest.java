package ar.edu.utn.frc.tup.p4.progress.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.service.StreakProgressQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StreakProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

@ExtendWith(MockitoExtension.class)
class StreakProgressControllerTest {

    @Mock
    private StreakProgressQueries streakProgressQueries;

    @InjectMocks
    private StreakProgressController controller;

    private UUID studentId;
    private UUID courseId;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        courseId = UUID.randomUUID();
    }

    @Test
    void delegatesWithTheSessionStudentAndOrganization() {
        StreakProgressResponse expected = new StreakProgressResponse(
                new StreakProgressResponse.DailyGoal(true, 2, 3, false, 50, 100),
                new StreakProgressResponse.Daily(true, "ANY_PASSED", 7, 3, false, 5, 10, 20, 40),
                new StreakProgressResponse.Challenges(true, 4, 3, 1, 5, 5, 10));
        when(streakProgressQueries.getStreakProgress(
                TestOrganizations.TEST_ORGANIZATION, courseId, studentId)).thenReturn(expected);

        ResponseEntity<StreakProgressResponse> response =
                controller.getMyStreakProgress(courseId, organizationOf(studentId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(streakProgressQueries).getStreakProgress(
                TestOrganizations.TEST_ORGANIZATION, courseId, studentId);
    }

    @Test
    void rejectsANonUuidSessionIdentity() {
        Authentication authentication = organizationOf("not-a-uuid");

        assertThatThrownBy(() -> controller.getMyStreakProgress(courseId, authentication))
                .isInstanceOf(InvalidIdentityException.class);
    }

    @Test
    void rejectsAMissingSessionIdentity() {
        assertThatThrownBy(() -> controller.getMyStreakProgress(courseId, null))
                .isInstanceOf(InvalidIdentityException.class);
    }

    private static Authentication organizationOf(UUID userId) {
        return organizationOf(userId.toString());
    }

    private static Authentication organizationOf(String name) {
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken(name, "credentials", "ROLE_STUDENT");
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
