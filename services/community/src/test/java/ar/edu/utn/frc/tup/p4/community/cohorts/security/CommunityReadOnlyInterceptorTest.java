package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.HandlerMapping;

@ExtendWith(MockitoExtension.class)
class CommunityReadOnlyInterceptorTest {

    @Mock
    private CohortPermissionService permissionService;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    private CommunityReadOnlyInterceptor interceptor;

    private final UUID cohortId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        interceptor = new CommunityReadOnlyInterceptor(permissionService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
    @DisplayName("Allows non-mutating HTTP methods without querying read-only status")
    void preHandle_nonMutatingMethod_returnsTrueWithoutChecking(final String method) {
        when(request.getMethod()).thenReturn(method);

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("Checks read-only status for mutating HTTP methods when cohortId is present")
    void preHandle_mutatingMethodWithCohortId_checksStatusAndAllowsWhenActive(final String method) {
        when(request.getMethod()).thenReturn(method);
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("cohortId", cohortId.toString()));
        doNothing().when(permissionService).checkCommunityNotReadOnly(cohortId);

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService).checkCommunityNotReadOnly(cohortId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("Throws CommunityException 409 when mutating request targets a READ_ONLY community")
    void preHandle_mutatingMethodInReadOnlyCommunity_throwsConflict(final String method) {
        when(request.getMethod()).thenReturn(method);
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("cohortId", cohortId.toString()));
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(cohortId);

        assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
                .isInstanceOf(CommunityException.class)
                .hasMessage("La comunidad es de solo lectura");

        verify(permissionService).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Allows mutating request through if no cohortId variable is in the path")
    void preHandle_mutatingMethodWithoutCohortId_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("otherId", UUID.randomUUID().toString()));

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles missing URI template variables attribute gracefully")
    void preHandle_noUriVariables_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(null);

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles invalid UUID in cohortId path variable gracefully")
    void preHandle_invalidCohortIdFormat_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("cohortId", "invalid-uuid"));

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles blank cohortId path variable gracefully")
    void preHandle_blankCohortId_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("cohortId", "   "));

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles non-string cohortId in attributes map gracefully")
    void preHandle_nonStringCohortId_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn(Map.of("cohortId", 12345));

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles null HTTP method gracefully without checking")
    void preHandle_nullMethod_returnsTrue() {
        when(request.getMethod()).thenReturn(null);

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Handles non-map URI template variables attribute gracefully")
    void preHandle_nonMapUriVariables_returnsTrue() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                .thenReturn("not-a-map");

        final boolean result = interceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
        verify(permissionService, never()).checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("Exposes expected path variable constant name")
    void cohortIdVariable_constantMatchesExpected() {
        assertThat(CommunityReadOnlyInterceptor.COHORT_ID_VARIABLE).isEqualTo("cohortId");
    }
}


