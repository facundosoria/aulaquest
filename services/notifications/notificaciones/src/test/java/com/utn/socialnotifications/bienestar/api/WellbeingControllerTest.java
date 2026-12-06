package com.utn.socialnotifications.bienestar.api;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.bienestar.service.WellbeingAttendanceService;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import com.utn.socialnotifications.support.RequestIdentityScope;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class WellbeingControllerTest {

    @Test
    void doesNotAskCoursesForAttendanceBeforeCheckingMembership() {
        final WellbeingReadService readService = mock(WellbeingReadService.class);
        final WellbeingAttendanceService attendance = mock(WellbeingAttendanceService.class);
        final WellbeingController controller = new WellbeingController(readService, attendance,
                mock(OrganizationResourceGuard.class), mock(OrganizationContext.class));
        final UUID courseId = UUID.randomUUID();
        final UUID studentId = UUID.randomUUID();
        final GatewayPrincipal principal = new GatewayPrincipal("user", studentId.toString());
        doThrow(new AccessDeniedException("not a member"))
                .when(readService).requireMembership(studentId, courseId);

        assertThrows(AccessDeniedException.class, () -> RequestIdentityScope.withPerson(studentId, "STUDENT",
                () -> controller.me(courseId, principal)));

        verify(readService).requireMembership(studentId, courseId);
        verifyNoInteractions(attendance);
    }
}
