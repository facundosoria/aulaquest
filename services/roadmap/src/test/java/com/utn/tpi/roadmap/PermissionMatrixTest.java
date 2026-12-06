package com.utn.tpi.roadmap;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import com.utn.tpi.roadmap.support.ControllerPermissions;
import com.utn.tpi.roadmap.support.ControllerPermissions.Endpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La matriz rol → permiso de {@code permission-matrix.csv} (la misma que está en el vault, T-22.1) tiene que
 * coincidir con lo que declaran los controllers. Si se agrega un endpoint o se cambia un permiso o un rol,
 * este test falla hasta actualizar la matriz.
 */
class PermissionMatrixTest {

    private static final List<String> ROLES = List.of("ADMIN", "GESTOR", "PROFESSOR", "STUDENT");

    /** Permisos del catálogo de Roadmap en la plataforma; los scopes de servicio quedan afuera. */
    private static final Set<String> CATALOG = Set.of(
            "roadmap.avatar.read", "roadmap.avatar.write", "roadmap.badges.read", "roadmap.badges.write",
            "roadmap.challenge-pool.read", "roadmap.challenge-window.read", "roadmap.cohort-admin.read",
            "roadmap.cohort-progress.read", "roadmap.cohort.read", "roadmap.cohort.write",
            "roadmap.course-roadmaps.read", "roadmap.course-roadmaps.write", "roadmap.dashboard.read",
            "roadmap.graph-tools.read", "roadmap.graph.read", "roadmap.graph.write", "roadmap.maintenance.write",
            "roadmap.mentor.read", "roadmap.mentor.write", "roadmap.ranking.read",
            "roadmap.ranking-settings.write", "roadmap.student-progress.read",
            "roadmap.student-progress.write", "roadmap.students-progress.read", "roadmap.robot-skin.read",
            "roadmap.robot-skin.write");

    /** Endpoints que no usan {@code @RequirePermission} y por qué. */
    private static final Set<String> NOT_ANNOTATED = Set.of(
            "GET /public/ping", // público
            "GET /courses/{courseId}/students/{studentId}/badges", // permisos desde PlatformAccess
            "GET /courses/{courseId}/students/{studentId}/progress", // permisos desde el service
            "GET /roadmaps/{roadmapId}/students/{studentId}/progress"); // permisos desde el service

    /** El gate solo admite servicios; SecurityConfig valida el principal y el scope dedicado. */
    private static final Set<String> SERVICE_ONLY = Set.of(
            "GET /courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility",
            "GET /students/{studentId}/robot-skin",
            "PUT /students/{studentId}/robot-skin");

    /** Endpoints con {@code @PreAuthorize(Roles.PERSONS_ONLY)}: el permiso se resuelve en el service. */
    private static final Set<String> PRE_AUTHORIZED = Set.of(
            "GET /courses/{courseId}/students/{studentId}/xp-timeline", // permisos desde el service
            "GET /courses/{courseId}/students/{studentId}/xp-history"); // permisos desde el service

    @Test
    void controllersMatchTheMatrix() throws IOException {
        List<String> declared = ControllerPermissions.scan().stream().map(Endpoint::toCsv).sorted().toList();

        assertThat(declared).containsExactlyElementsOf(matrixLines().stream().sorted().toList());
    }

    @Test
    void everyPermissionBelongsToTheCatalog() {
        Set<String> used = ControllerPermissions.scan().stream().map(Endpoint::access)
                .filter(access -> access.startsWith("roadmap.")).collect(Collectors.toSet());

        assertThat(used).isEqualTo(CATALOG);
    }

    @Test
    void everyEndpointDeclaresItsAccessOrIsListedAsException() {
        List<String> unprotected = ControllerPermissions.scan().stream()
                .filter(endpoint -> ControllerPermissions.SECURITY_CONFIG.equals(endpoint.access()))
                .map(Endpoint::key).toList();

        assertThat(unprotected).containsExactlyInAnyOrderElementsOf(NOT_ANNOTATED);
    }

    @Test
    void everyPreAuthorizedEndpointIsListedAsException() {
        List<String> preAuthorized = ControllerPermissions.scan().stream()
                .filter(endpoint -> ControllerPermissions.PRE_AUTHORIZE.equals(endpoint.access()))
                .map(Endpoint::key).toList();

        assertThat(preAuthorized).containsExactlyInAnyOrderElementsOf(PRE_AUTHORIZED);
    }

    @Test
    void noControllerPreAuthorizeDecidesByRole() {
        assertThat(ControllerPermissions.roleBasedPreAuthorize()).isEmpty();
    }

    @Test
    void noAuthorizationHandlerIsFinal() {
        assertThat(ControllerPermissions.finalAuthorizationTargets()).isEmpty();
    }

    @Test
    void platformOperationsAreAdminOnly() {
        List<Endpoint> operations = endpointsOnly().stream()
                .filter(endpoint -> "roadmap.maintenance.write".equals(endpoint.access())).toList();

        assertThat(operations).hasSize(5).allSatisfy(endpoint -> assertThat(endpoint.roles()).containsExactly("ADMIN"));
    }

    @Test
    void studentsNeverPassAStaffPermission() {
        List<String> staffOnly = List.of("roadmap.badges.read", "roadmap.badges.write", "roadmap.challenge-pool.read",
                "roadmap.challenge-window.read", "roadmap.cohort-admin.read", "roadmap.cohort.read",
                "roadmap.cohort.write", "roadmap.course-roadmaps.write", "roadmap.dashboard.read",
                "roadmap.graph-tools.read", "roadmap.graph.write", "roadmap.maintenance.write",
                "roadmap.mentor.write", "roadmap.students-progress.read");

        assertThat(ControllerPermissions.scan()).filteredOn(endpoint -> staffOnly.contains(endpoint.access()))
                .isNotEmpty().allSatisfy(endpoint -> assertThat(endpoint.roles()).doesNotContain("STUDENT"));
    }

    @Test
    void selfServicePermissionsAreOnlyForStudents() {
        List<String> selfService = List.of("roadmap.avatar.read", "roadmap.avatar.write",
                "roadmap.student-progress.read", "roadmap.student-progress.write");

        assertThat(ControllerPermissions.scan()).filteredOn(endpoint -> selfService.contains(endpoint.access()))
                .filteredOn(endpoint -> !SERVICE_ONLY.contains(endpoint.key()))
                .isNotEmpty().allSatisfy(endpoint -> assertThat(endpoint.roles()).contains("STUDENT")
                        .doesNotContain("PROFESSOR", "GESTOR"));
    }

    @ParameterizedTest(name = "{0} on {1}")
    @MethodSource("roleOnEveryEndpoint")
    void legacyRolesDecideWhoPasses(String role, Endpoint endpoint) throws IOException {
        boolean expected = matrixRolesOf(endpoint).contains(role);

        assertThat(LegacyAuthorization.headerRoles().allowed(identity(role), endpoint.roles().toArray(String[]::new)))
                .as("%s %s con %s", role, endpoint.key(), endpoint.access()).isEqualTo(expected);
    }

    /**
     * Una persona con un rol que no es de ninguna persona ({@code MS}) no pasa los {@code legacyRoles}. No modela
     * un service token: {@code authz-starter} 0.1.0 saltea {@code @RequirePermission} para los principales M2M
     * ({@code excluded=true}); a esos los frenan {@code SecurityConfig} y {@code @PreAuthorize(Roles.PERSONS_ONLY)}.
     */
    @ParameterizedTest(name = "unknown role on {0}")
    @MethodSource("userPermissionEndpoints")
    void unknownRoleNeverPassesAUserPermission(Endpoint endpoint) {
        assertThat(LegacyAuthorization.headerRoles().allowed(identity("MS"), endpoint.roles().toArray(String[]::new)))
                .isFalse();
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> roleOnEveryEndpoint() {
        return ROLES.stream().flatMap(role -> userPermissionEndpoints()
                .map(endpoint -> org.junit.jupiter.params.provider.Arguments.of(role, endpoint)));
    }

    private static List<Endpoint> endpointsOnly() {
        return ControllerPermissions.scan().stream()
                .filter(endpoint -> !ControllerPermissions.IN_CODE.equals(endpoint.http())).toList();
    }

    static Stream<Endpoint> userPermissionEndpoints() {
        return ControllerPermissions.scan().stream()
                .filter(endpoint -> endpoint.access().startsWith("roadmap."))
                .filter(endpoint -> !SERVICE_ONLY.contains(endpoint.key()));
    }

    /** Roles que la matriz del vault da a un endpoint o chequeo. */
    private static List<String> matrixRolesOf(Endpoint endpoint) throws IOException {
        String prefix = endpoint.http() + ";" + endpoint.path() + ";" + endpoint.handler() + ";";
        String line = matrixLines().stream().filter(candidate -> candidate.startsWith(prefix)).findFirst()
                .orElseThrow();
        String roles = line.substring(line.lastIndexOf(';') + 1);
        return Arrays.asList(roles.split("\\|"));
    }

    private static AuthzIdentity identity(String role) {
        return new AuthzIdentity(UUID.randomUUID(), UUID.randomUUID(), Set.of(role), false, true, null, null, null);
    }

    private static List<String> matrixLines() throws IOException {
        try (InputStream in = PermissionMatrixTest.class.getResourceAsStream("/permission-matrix.csv")) {
            assertThat(in).isNotNull();
            return Arrays.stream(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R"))
                    .skip(1).filter(line -> !line.isBlank()).toList();
        }
    }
}
