package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.support.AbstractRealClientsIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.courses.CourseCatalogSimulator;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Permisos por rol de la comunidad de una cohorte (HU-C1.1-T6) con tpi-course
 * simulado a nivel HTTP. A diferencia de {@code CohortCommunityEndpointIT}, acá
 * no se mockea {@code CohortMembershipPort}: la membresía y los datos de la
 * cohorte viajan por el camino real de {@code CourseClient} (RestClient, token
 * de servicio, caché y mapeo de errores), así que cada rol se valida de punta a
 * punta contra el curso simulado.
 *
 * <p>El rol de plataforma llega por las cabeceras del gateway (solo ADMIN y
 * GESTOR resuelven sin consultar el curso) y el rol de cohorte lo aporta la
 * membresía de tpi-course; el caso GESTOR de cohorte usa un usuario cuyo rol de
 * plataforma NO es GESTOR justamente para probar ese camino.
 */
@SuppressWarnings("PMD.CommentSize")
class CohortPermissionsSimulatedCourseIT extends AbstractRealClientsIntegrationTest {

    /** Audiencia que tpi-course espera en el token de servicio. */
    private static final String COURSE_AUDIENCE = "course-service";

    /** Scope necesario para leer la membresía de un curso. */
    private static final String ENROLLMENT_SCOPE = "course.enrollment.read";

    /** Token de servicio que devuelve el UsersClient mockeado. */
    private static final String SERVICE_TOKEN = "simulated-course-service-token";

    /** Prefijo de los problem+json del servicio. */
    private static final String PROBLEM = "https://tpi.utn.frc/errors/";

    /** Detalle del 403 de quien no tiene acceso a la comunidad. */
    private static final String NO_ACCESS_DETAIL = "No tenés acceso a esta comunidad";

    /** tpi-course simulado, compartido por toda la clase. */
    private static final CourseCatalogSimulator SIMULATOR = new CourseCatalogSimulator();

    static {
        SIMULATOR.start();
    }

    /**
     * Redirige el gateway de la aplicación al simulador.
     *
     * @param registry registro de propiedades dinámicas de Spring
     */
    @DynamicPropertySource
    static void configureGatewayUrl(final DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", SIMULATOR::baseUrl);
    }

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    private final UUID userId = UUID.randomUUID();
    private final UUID courseBaseId = UUID.randomUUID();
    private UUID cohortId;

    @AfterAll
    static void stopSimulator() {
        SIMULATOR.stop();
    }

    @BeforeEach
    void setUpCourses() {
        SIMULATOR.reset();
        when(serviceTokenProvider.token(COURSE_AUDIENCE, List.of(ENROLLMENT_SCOPE), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        cohortId = UUID.randomUUID();
        SIMULATOR.stubActiveCohort(cohortId, courseBaseId);
    }

    @Test
    @DisplayName("Alumno: el rol llega por HTTP y la comunidad se da de alta en la primera visita")
    void studentRoleIsResolvedThroughTheSimulatedCourse() throws Exception {
        SIMULATOR.stubMembership(cohortId, userId, "STUDENT");

        meAs("STUDENT").andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(userId.toString()))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.cohort_role").value("STUDENT"))
                .andExpect(jsonPath("$.is_cohort_moderator").value(false))
                .andExpect(jsonPath("$.is_read_only").value(false))
                .andExpect(jsonPath("$.permissions.can_create_posts").value(true))
                .andExpect(jsonPath("$.permissions.can_edit_tags_and_titles").value(false))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(false));

        assertThat(provisionedName()).isEqualTo(CourseCatalogSimulator.DEFAULT_COURSE_BASE_NAME);
        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId)).isEqualTo(1);
        assertThat(SIMULATOR.getCohortRequestCount(cohortId)).isEqualTo(1);

        final CourseCatalogSimulator.RecordedRequest membershipCall = membershipCall();
        assertThat(membershipCall.path()).isEqualTo("/api/course/course-cohorts/" + cohortId + "/membership");
        assertThat(membershipCall.query()).contains("user_id=" + userId);
        assertThat(membershipCall.authorization()).isEqualTo("Bearer " + SERVICE_TOKEN);
    }

    @Test
    @DisplayName("Docente: la membresía del curso habilita la matriz completa de moderación")
    void professorRoleGetsTheFullMatrix() throws Exception {
        SIMULATOR.stubMembership(cohortId, userId, "PROFESSOR");

        meAs("PROFESSOR").andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("PROFESSOR"))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true))
                .andExpect(jsonPath("$.permissions.can_validate_officially").value(true))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true));

        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Docente read-only: ve la auditoría pero no modera")
    void readOnlyProfessorCanViewAuditButCannotModerate() throws Exception {
        SIMULATOR.stubMembership(cohortId, userId, "PROFESSOR_READ_ONLY");

        meAs("PROFESSOR_READ_ONLY").andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("PROFESSOR_READ_ONLY"))
                .andExpect(jsonPath("$.permissions.can_create_posts").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(false))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(false))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(false));
    }

    @Test
    @DisplayName("Gestor de cohorte: el rol viaja en la membresía, no en el rol de plataforma")
    void cohortManagerRoleComesFromTheCourseMembership() throws Exception {
        // El rol de plataforma del usuario no es GESTOR: el GESTOR lo aporta el curso.
        SIMULATOR.stubMembership(cohortId, userId, "GESTOR");

        meAs("STUDENT").andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("GESTOR"))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true))
                .andExpect(jsonPath("$.permissions.can_validate_officially").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true));

        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Gestor de plataforma: resuelve el rol sin consultar la membresía del curso")
    void platformManagerSkipsTheCourseMembership() throws Exception {
        // Sin stub de membresía: si consultara el curso recibiría 404 y no 200.
        meAs("GESTOR").andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("GESTOR"))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true));

        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId)).isZero();
        assertThat(SIMULATOR.getCohortRequestCount(cohortId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Admin de plataforma: rol ADMIN y matriz completa sin consultar la membresía")
    void platformAdminGetsTheFullMatrixWithoutMembershipLookup() throws Exception {
        meAs("ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("ADMIN"))
                .andExpect(jsonPath("$.is_cohort_moderator").value(false))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true));

        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId)).isZero();
    }

    @Test
    @DisplayName("No miembro: 403 en ambos endpoints, sin alta y sin consultar los datos del curso")
    void nonMemberIsForbiddenOnBothEndpointsAndProvisionsNothing() throws Exception {
        SIMULATOR.stubNonMember(cohortId, userId);

        meAs("STUDENT").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(PROBLEM + "access-denied"))
                .andExpect(jsonPath("$.detail").value(NO_ACCESS_DETAIL));
        mvc.perform(get(communityPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(PROBLEM + "access-denied"));

        assertThat(countCommunities()).isZero();
        assertThat(SIMULATOR.getCohortRequestCount(cohortId)).isZero();
        assertThat(SIMULATOR.getMembershipRequestCount(cohortId, userId))
                .as("la caché de membresía evita la segunda consulta al curso")
                .isEqualTo(1);
    }

    private ResultActions meAs(final String... roles) throws Exception {
        return mvc.perform(get(mePath()).with(IdentityRequests.asUser(userId, roles)));
    }

    private String communityPath() {
        return "/api/community/cohorts/" + cohortId;
    }

    private String mePath() {
        return communityPath() + "/me";
    }

    private String provisionedName() {
        return jdbc.queryForObject("SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, cohortId);
    }

    private int countCommunities() {
        return jdbc.queryForObject("SELECT count(*) FROM cohort_communities", Integer.class);
    }

    private CourseCatalogSimulator.RecordedRequest membershipCall() {
        return SIMULATOR.getRecordedRequests().stream()
                .filter(request -> request.path().endsWith("/membership"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("El servicio no consultó la membresía al curso"));
    }
}
