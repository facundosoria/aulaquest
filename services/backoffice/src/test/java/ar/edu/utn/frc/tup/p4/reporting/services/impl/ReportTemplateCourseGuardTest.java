package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Mutation authorization applies transaction-local scope as before. List
 * authorization uses the same access rules without a transaction or a
 * database scope change; the list applies its read scope separately.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ReportTemplateCourseGuardTest {

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private TenantContext tenantContext;

    private ReportTemplateCourseGuard guard;

    @BeforeEach
    void setUp() {
        guard = new ReportTemplateCourseGuard(reportScopeResolver, tenantContext);
    }

    @Test
    @DisplayName("List authorization suspends transactions and does not apply database scope")
    void authorizeUnapplied_course_resolvesWithoutTransactionOrScopeApplication() throws NoSuchMethodException {
        // GIVEN
        Transactional boundary = ReportTemplateCourseGuard.class.getMethod("authorizeUnapplied", String.class)
                .getAnnotation(Transactional.class);

        // WHEN
        guard.authorizeUnapplied("C-1");

        // THEN
        assertNotNull(boundary);
        assertEquals(Propagation.NOT_SUPPORTED, boundary.propagation());
        verify(reportScopeResolver).resolveUnapplied("C-1");
        verifyNoInteractions(tenantContext);
    }

    @Test
    @DisplayName("List authorization preserves null-course scope and propagates access denials")
    void authorizeUnapplied_platformScopeDenied_propagatesTheDenial() {
        // GIVEN
        AccessDeniedException denial = new AccessDeniedException("denied");
        doThrow(denial).when(reportScopeResolver).resolveUnapplied(null);

        // WHEN
        Executable authorizing = () -> guard.authorizeUnapplied(null);

        // THEN
        assertEquals(denial, assertThrows(AccessDeniedException.class, authorizing));
        verifyNoInteractions(tenantContext);
    }

    @Test
    @DisplayName("The check runs inside a read-only transaction")
    void transactional_guard_isReadOnly() {
        // GIVEN
        Class<ReportTemplateCourseGuard> type = ReportTemplateCourseGuard.class;

        // WHEN
        Transactional transactional = AnnotatedElementUtils.findMergedAnnotation(type, Transactional.class);

        // THEN
        assertNotNull(transactional, "The scope needs an active transaction (SET LOCAL)");
        assertTrue(transactional.readOnly());
    }

    @Test
    @DisplayName("A course is checked with the scope resolver")
    void authorize_course_asksTheScopeResolver() {
        // GIVEN: any course

        // WHEN
        guard.authorize("C-1");

        // THEN
        verify(reportScopeResolver).resolve("C-1");
    }

    @Test
    @DisplayName("The platform, which has no course, is checked as the platform scope")
    void authorize_noCourse_asksForThePlatformScope() {
        // GIVEN: a template of the platform

        // WHEN
        guard.authorize(null);

        // THEN
        verify(reportScopeResolver).resolve(null);
    }

    @Test
    @DisplayName("A denial of the resolver reaches the caller")
    void authorize_deniedCourse_propagatesTheDenial() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(reportScopeResolver).resolve("C-9");

        // WHEN
        Executable authorizing = () -> guard.authorize("C-9");

        // THEN
        assertThrows(AccessDeniedException.class, authorizing);
    }
}
