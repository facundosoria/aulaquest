package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewPage;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.PermissionCheck;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.IntegrityReviewService;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Contrato de privacidad para la revisión docente (HU115, HU56). */
class IntegrityReviewAccessContractTest {
    @Test
    @DisplayName("HU115 - solo el permiso audit habilita la consulta entre autores")
    void organizationAuditPermissionControlsCrossAuthorVisibility() {
        final UUID organizationId = UUID.randomUUID();
        final GatewayPrincipal principal = new GatewayPrincipal("user", "professor", organizationId);
        final IntegrityReviewService reviews = mock(IntegrityReviewService.class);
        final OrganizationGuard organizations = mock(OrganizationGuard.class);
        final PermissionCheck permissionCheck = mock(PermissionCheck.class);
        when(organizations.callerOrganization(principal)).thenReturn(organizationId);
        when(permissionCheck.holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN)).thenReturn(false);
        final IntegrityReviewController controller = new IntegrityReviewController(
                reviews, organizations, permissionCheck);

        controller.list(principal, null, null, "OPEN", 0, 20);

        verify(permissionCheck).holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN);
        verify(reviews).list(organizationId, principal.id(), false, null, null, "OPEN", PageRequest.of(0, 20));
    }

    @Test
    @DisplayName("HU115 - ADMIN con permiso audit puede revisar otro autor de su organización")
    void organizationAuditPermissionAllowsAdminVisibility() {
        final UUID organizationId = UUID.randomUUID();
        final GatewayPrincipal principal = new GatewayPrincipal("user", "admin", organizationId);
        final IntegrityReviewService reviews = mock(IntegrityReviewService.class);
        final OrganizationGuard organizations = mock(OrganizationGuard.class);
        final PermissionCheck permissionCheck = mock(PermissionCheck.class);
        when(organizations.callerOrganization(principal)).thenReturn(organizationId);
        when(permissionCheck.holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN)).thenReturn(true);
        final IntegrityReviewController controller = new IntegrityReviewController(
                reviews, organizations, permissionCheck);

        controller.list(principal, null, null, "OPEN", 0, 20);

        verify(permissionCheck).holds(Permissions.INTEGRITY_AUDIT, Permissions.ADMIN);
        verify(reviews).list(organizationId, principal.id(), true, null, null, "OPEN", PageRequest.of(0, 20));
    }

    @Test
    @DisplayName("HU115 CA alumno: las lecturas admiten docentes del curso o ADMIN")
    void studentHasNoMethodAuthorization() {
        assertThat(Arrays.stream(IntegrityReviewController.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers())))
                .isNotEmpty()
                .allSatisfy(method -> {
                    assertThat(method.getAnnotation(PreAuthorize.class).value()).isEqualTo(Permissions.PERSON);
                    RequirePermission permission = method.getAnnotation(RequirePermission.class);
                    assertThat(permission.value()).isEqualTo(Permissions.INTEGRITY_READ);
                    assertThat(permission.legacyRoles()).containsExactlyInAnyOrder(Permissions.PROFESSOR,
                            Permissions.GESTOR, Permissions.ADMIN);
                });
    }

    @Test
    @DisplayName("HU115 CA nombre ante sospecha: lista y detalle exponen student_name sin el id del alumno")
    void integrityViewsExposeNameButNotStudentId() {
        assertThat(IntegrityReviewDetail.class.getRecordComponents())
                .extracting(component -> component.getName().toLowerCase())
                .contains("studentname")
                .doesNotContain("studentid", "alumnoid");
        assertThat(IntegrityReviewPage.IntegrityReviewRow.class.getRecordComponents())
                .extracting(component -> component.getName().toLowerCase())
                .contains("studentname")
                .doesNotContain("studentid", "alumnoid");
        assertThat(IntegrityReviewDetail.class.getRecordComponents())
                .filteredOn(component -> component.getName().equals("studentName"))
                .singleElement()
                .extracting(component -> component.getAccessor().getAnnotation(JsonProperty.class).value())
                .isEqualTo("student_name");
        assertThat(IntegrityReviewPage.IntegrityReviewRow.class.getRecordComponents())
                .filteredOn(component -> component.getName().equals("studentName"))
                .singleElement()
                .extracting(component -> component.getAccessor().getAnnotation(JsonProperty.class).value())
                .isEqualTo("student_name");
    }
}
