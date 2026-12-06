package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class CourseGroupAccessTest {

    private final CourseMembershipProjectionRepository memberships =
            mock(CourseMembershipProjectionRepository.class);
    private final CourseGroupAccess access = new CourseGroupAccess(memberships);
    private final UUID courseId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @Test
    void anActiveStudentMayReadButNotConfigure() {
        membership(ParticipantRole.STUDENT, true);
        Authentication caller = caller("ROLE_STUDENT");

        assertDoesNotThrow(() -> access.requireMember(courseId, userId, caller));
        assertThrows(ApiException.class, () -> access.requireProfessor(courseId, userId, caller));
    }

    @Test
    void anActiveProfessorMayDoBoth() {
        membership(ParticipantRole.PROFESSOR, true);
        Authentication caller = caller("ROLE_PROFESSOR");

        assertDoesNotThrow(() -> access.requireMember(courseId, userId, caller));
        assertDoesNotThrow(() -> access.requireProfessor(courseId, userId, caller));
    }

    @Test
    void someoneNotEnrolledInTheCourseIsRejected() {
        when(memberships.findByCourseIdAndUserId(courseId, userId)).thenReturn(Optional.empty());
        Authentication caller = caller("ROLE_PROFESSOR");

        assertThrows(ApiException.class, () -> access.requireMember(courseId, userId, caller));
        assertThrows(ApiException.class, () -> access.requireProfessor(courseId, userId, caller));
    }

    @Test
    void anInactiveMembershipDoesNotCount() {
        membership(ParticipantRole.PROFESSOR, false);
        Authentication caller = caller("ROLE_PROFESSOR");

        assertThrows(ApiException.class, () -> access.requireMember(courseId, userId, caller));
        assertThrows(ApiException.class, () -> access.requireProfessor(courseId, userId, caller));
    }

    @Test
    void anAdministratorPassesWithoutAMembership() {
        when(memberships.findByCourseIdAndUserId(courseId, userId)).thenReturn(Optional.empty());
        Authentication caller = caller("ROLE_ADMIN");

        assertDoesNotThrow(() -> access.requireMember(courseId, userId, caller));
        assertDoesNotThrow(() -> access.requireProfessor(courseId, userId, caller));
    }

    private void membership(final ParticipantRole role, final boolean active) {
        CourseMembershipProjection projection = mock(CourseMembershipProjection.class);
        when(projection.getRole()).thenReturn(role);
        when(projection.isActive()).thenReturn(active);
        when(memberships.findByCourseIdAndUserId(courseId, userId)).thenReturn(Optional.of(projection));
    }

    private static Authentication caller(final String role) {
        return UsernamePasswordAuthenticationToken.authenticated(
                "caller", null, List.of(new SimpleGrantedAuthority(role)));
    }
}
