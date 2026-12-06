package com.utn.tpi.roadmap.security;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Graph editor permission takes precedence over the student self-service permission. */
class CohortOwnershipGuardTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void onlyStudentMayBypassOwnership(boolean graphEditor) {
        UUID user = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        CohortOwnershipClient courses = mock(CohortOwnershipClient.class);
        PlatformAccess access = mock(PlatformAccess.class);
        when(access.isGraphEditor()).thenReturn(graphEditor);
        when(access.isStudentSelf()).thenReturn(true);
        CohortOwnershipGuard guard = new CohortOwnershipGuard(courses, access);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());

        if (graphEditor) {
            assertThatThrownBy(() -> guard.requireProfessorOwner(cohort, authentication))
                    .isInstanceOf(ApiException.class);
            verify(courses).isOwner(user, cohort);
        } else {
            guard.requireProfessorOwner(cohort, authentication);
            verify(courses, never()).isOwner(user, cohort);
        }
    }
}
