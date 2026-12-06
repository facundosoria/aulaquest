package com.utn.tpi.roadmap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import org.junit.jupiter.api.Test;

class PlatformAccessTest {

    private final RoadmapAuthorizationService authorization = mock(RoadmapAuthorizationService.class);
    private final PlatformAccess access = new PlatformAccess(authorization);

    @Test
    void aUsersOutageReturns503InsteadOf500() {
        doThrow(new UsersUnavailableException()).when(authorization).requireCohortReader();

        org.assertj.core.api.Assertions.assertThatThrownBy(access::isPlatformStaff)
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void holderOfTheStaffPermissionIsPlatformStaff() {
        assertThat(access.isPlatformStaff()).isTrue();
    }

    @Test
    void callerWithoutTheStaffPermissionIsNotPlatformStaff() {
        doThrow(new PermissionDeniedException()).when(authorization).requireCohortReader();

        assertThat(access.isPlatformStaff()).isFalse();
    }

    @Test
    void holderOfTheAdminPermissionIsCohortAdmin() {
        assertThat(access.isCohortAdmin()).isTrue();
    }

    @Test
    void staffWithoutTheAdminPermissionIsNotCohortAdmin() {
        doThrow(new PermissionDeniedException()).when(authorization).requireCohortAdmin();

        assertThat(access.isCohortAdmin()).isFalse();
        assertThat(access.isPlatformStaff()).isTrue();
    }

    @Test
    void holderOfTheManagerPermissionIsCohortManager() {
        assertThat(access.isCohortManager()).isTrue();
    }

    @Test
    void callerWithoutTheManagerPermissionIsNotCohortManager() {
        doThrow(new PermissionDeniedException()).when(authorization).requireCohortManager();

        assertThat(access.isCohortManager()).isFalse();
    }

    @Test
    void holderOfTheGraphWritePermissionIsGraphEditor() {
        assertThat(access.isGraphEditor()).isTrue();
    }

    @Test
    void callerWithoutTheGraphWritePermissionIsNotGraphEditor() {
        doThrow(new PermissionDeniedException()).when(authorization).requireGraphWrite();

        assertThat(access.isGraphEditor()).isFalse();
    }

    @Test
    void holderOfTheSelfPermissionIsStudentSelf() {
        assertThat(access.isStudentSelf()).isTrue();
    }

    @Test
    void callerWithoutTheSelfPermissionIsNotStudentSelf() {
        doThrow(new PermissionDeniedException()).when(authorization).requireStudentProgressRead();

        assertThat(access.isStudentSelf()).isFalse();
    }

    @Test
    void holderOfTheStudentsProgressPermissionIsStudentsProgressReader() {
        assertThat(access.isStudentsProgressReader()).isTrue();
    }

    @Test
    void callerWithoutTheStudentsProgressPermissionIsNotStudentsProgressReader() {
        doThrow(new PermissionDeniedException()).when(authorization).requireStudentsProgressRead();

        assertThat(access.isStudentsProgressReader()).isFalse();
    }
}
