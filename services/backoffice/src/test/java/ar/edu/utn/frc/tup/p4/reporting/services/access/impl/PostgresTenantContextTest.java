package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportAccessProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the PostgreSQL report scope of the transaction (#311).
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PostgresTenantContextTest {

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query query;

    private ReportAccessProperties properties;

    private PostgresTenantContext tenantContext;

    @BeforeEach
    void setUp() {
        properties = new ReportAccessProperties();
        tenantContext = new PostgresTenantContext(entityManager, properties);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    private void givenTransactionAndQuery() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        when(entityManager.createNativeQuery(PostgresTenantContext.COURSE_AND_ROLE_SQL)).thenReturn(query);
        when(query.setParameter(anyInt(), any())).thenReturn(query);
    }

    @Test
    @DisplayName("A course scope sets that course and the RLS role for the transaction")
    void apply_courseScope_setsCourseAndRole() {
        // GIVEN
        givenTransactionAndQuery();

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verify(query).setParameter(1, "");
        verify(query).setParameter(2, "CURS-2W2");
        verify(query).setParameter(3, "backoffice_rls");
        verify(query).getSingleResult();
    }

    @Test
    @DisplayName("The platform scope sets the ALL marker")
    void apply_platformScope_setsAllMarker() {
        // GIVEN
        givenTransactionAndQuery();

        // WHEN
        tenantContext.apply(ReportScope.all());

        // THEN
        verify(query).setParameter(1, "");
        verify(query).setParameter(2, TenantContext.ALL_COURSES);
    }

    @Test
    @DisplayName("With an empty role only the course is set (owner without CREATEROLE)")
    void apply_emptyRole_setsOnlyTheCourse() {
        // GIVEN
        properties.setRlsRole(" ");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(entityManager.createNativeQuery(PostgresTenantContext.COURSE_SQL)).thenReturn(query);
        when(query.setParameter(anyInt(), any())).thenReturn(query);

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verify(query).setParameter(1, "");
        verify(query).setParameter(2, "CURS-2W2");
        verify(query).getSingleResult();
    }

    @Test
    @DisplayName("A read-only transaction without a role only sets the course")
    void apply_readOnlyWithoutRole_setsOnlyTheCourse() {
        // GIVEN a read-only transaction but no RLS role configured
        properties.setRlsRole(" ");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        when(entityManager.createNativeQuery(PostgresTenantContext.COURSE_SQL)).thenReturn(query);
        when(query.setParameter(anyInt(), any())).thenReturn(query);

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verify(query).setParameter(1, "");
        verify(query).setParameter(2, "CURS-2W2");
        verify(query).getSingleResult();
        verify(entityManager, never()).createNativeQuery(PostgresTenantContext.COURSE_AND_ROLE_SQL);
    }

    @Test
    @DisplayName("A transaction that also writes only sets the course: the read-only role would block its writes")
    void apply_writeTransaction_setsOnlyTheCourse() {
        // GIVEN: e.g. the HU09 export request, which saves its job in the same transaction
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        when(entityManager.createNativeQuery(PostgresTenantContext.COURSE_SQL)).thenReturn(query);
        when(query.setParameter(anyInt(), any())).thenReturn(query);

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verify(query).setParameter(1, "");
        verify(query).setParameter(2, "CURS-2W2");
        verify(query).getSingleResult();
        verify(entityManager, never()).createNativeQuery(PostgresTenantContext.COURSE_AND_ROLE_SQL);
    }

    @Test
    @DisplayName("Without a transaction the scope cannot be applied and it fails")
    void apply_noTransaction_throwsIllegalState() {
        // GIVEN
        ReportScope scope = ReportScope.ofCourse("CURS-2W2");

        // WHEN / THEN
        assertThrows(IllegalStateException.class, () -> tenantContext.apply(scope));
        verifyNoInteractions(entityManager);
    }

    @Test
    @DisplayName("A course named like the ALL marker is refused before reaching the database")
    void apply_courseNamedAll_throwsIllegalArgument() {
        // GIVEN
        TransactionSynchronizationManager.setActualTransactionActive(true);
        ReportScope scope = ReportScope.ofCourse("all");

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> tenantContext.apply(scope));
        verifyNoInteractions(entityManager);
    }

    @Test
    @DisplayName("With RLS disabled (H2) nothing is sent to the database")
    void apply_rlsDisabled_doesNothing() {
        // GIVEN
        properties.setRlsEnabled(false);

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verifyNoInteractions(entityManager);
    }

    @Test
    @DisplayName("The fail-closed membership never confirms a professor")
    void isMember_t02Disabled_returnsFalse() {
        // GIVEN
        FailClosedTeacherMembershipAdapter adapter = new FailClosedTeacherMembershipAdapter();

        // WHEN / THEN
        assertFalse(adapter.isMember("CURS-2W2", "prof-1", "11111111-1111-4111-8111-111111111111"));
    }

    @Test
    @DisplayName("A read-only transaction with a role uses the course-and-role SQL")
    void apply_readOnlyWithRole_usesCourseAndRoleSql() {
        // GIVEN
        givenTransactionAndQuery();

        // WHEN
        tenantContext.apply(ReportScope.all());

        // THEN
        verify(entityManager).createNativeQuery(PostgresTenantContext.COURSE_AND_ROLE_SQL);
        verify(entityManager, never()).createNativeQuery(PostgresTenantContext.COURSE_SQL);
    }

    @Test
    @DisplayName("A role with surrounding whitespace is trimmed before it is set")
    void apply_roleWithWhitespace_isTrimmed() {
        // GIVEN
        properties.setRlsRole("  backoffice_rls  ");
        givenTransactionAndQuery();

        // WHEN
        tenantContext.apply(ReportScope.ofCourse("CURS-2W2"));

        // THEN
        verify(query).setParameter(3, "backoffice_rls");
    }
}
