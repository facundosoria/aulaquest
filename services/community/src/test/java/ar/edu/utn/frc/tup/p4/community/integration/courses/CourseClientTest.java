package ar.edu.utn.frc.tup.p4.community.integration.courses;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient.CohortMembership;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient.CourseCohort;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CourseClientTest {

    private static final String GATEWAY_URL = "http://gateway.test";
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String ORGANIZATION_QUERY = "&organization_id=" + TestOrganizations.ORGANIZATION_ID;
    private static final String COHORT_QUERY = "?organization_id=" + TestOrganizations.ORGANIZATION_ID;

    private RestClient.Builder restClientBuilder;
    private MockRestServiceServer mockServer;
    private ServiceTokenProvider serviceTokenProvider;
    private CourseClient courseClient;

    @BeforeEach
    void setUp() {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        restClientBuilder = RestClient.builder().baseUrl(GATEWAY_URL);
        mockServer = MockRestServiceServer.bindTo(restClientBuilder).build();
        serviceTokenProvider = mock(ServiceTokenProvider.class);
        courseClient = new CourseClient(restClientBuilder.build(), serviceTokenProvider, Duration.ofMinutes(3));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getMembership devuelve el rol cuando tpi-course confirma membresia activa")
    void getMembership_whenActiveRole_returnsMembershipWithRole() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer mock-jwt"))
                .andRespond(withSuccess("{"
                        + "\"course_cohort_id\":\"" + COHORT_ID + "\","
                        + "\"cohort_status\":\"ACTIVE\","
                        + "\"role\":\"STUDENT\","
                        + "\"can_read\":true,"
                        + "\"can_write\":true"
                        + "}", MediaType.APPLICATION_JSON));

        CohortMembership membership = courseClient.getMembership(COHORT_ID, USER_ID);

        assertEquals(COHORT_ID, membership.courseCohortId());
        assertEquals("ACTIVE", membership.cohortStatus());
        assertEquals("STUDENT", membership.role());
        assertEquals(Boolean.TRUE, membership.canRead());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership devuelve role null cuando el usuario no es miembro")
    void getMembership_whenNotMember_returnsMembershipWithNullRole() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess("{"
                        + "\"course_cohort_id\":\"" + COHORT_ID + "\","
                        + "\"cohort_status\":\"ACTIVE\","
                        + "\"role\":null,"
                        + "\"can_read\":false"
                        + "}", MediaType.APPLICATION_JSON));

        CohortMembership membership = courseClient.getMembership(COHORT_ID, USER_ID);

        assertNull(membership.role());
        assertEquals(Boolean.FALSE, membership.canRead());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership cachea la respuesta dentro del TTL (no consulta de nuevo al server)")
    void getMembership_withinTtl_usesCache() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess("{\"role\":\"PROFESSOR\",\"course_cohort_id\":\"" + COHORT_ID + "\"}",
                        MediaType.APPLICATION_JSON));

        CohortMembership first = courseClient.getMembership(COHORT_ID, USER_ID);
        CohortMembership second = courseClient.getMembership(COHORT_ID, USER_ID);

        assertEquals("PROFESSOR", first.role());
        assertEquals("PROFESSOR", second.role());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership no mezcla respuestas cacheadas de usuarios distintos")
    void getMembership_usesUserAsPartOfCacheKey() {
        final UUID otherUserId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                        + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"role\":\"PROFESSOR\"}", MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                        + "/membership?user_id=" + otherUserId + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"role\":\"STUDENT\"}", MediaType.APPLICATION_JSON));

        assertEquals("PROFESSOR", courseClient.getMembership(COHORT_ID, USER_ID).role());
        assertEquals("STUDENT", courseClient.getMembership(COHORT_ID, otherUserId).role());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership no mezcla respuestas cacheadas de cohortes distintas")
    void getMembership_usesCohortAsPartOfCacheKey() {
        final UUID otherCohortId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                        + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"role\":\"PROFESSOR\"}", MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + otherCohortId
                        + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"role\":\"STUDENT\"}", MediaType.APPLICATION_JSON));

        assertEquals("PROFESSOR", courseClient.getMembership(COHORT_ID, USER_ID).role());
        assertEquals("STUDENT", courseClient.getMembership(otherCohortId, USER_ID).role());
        mockServer.verify();
    }

    @Test
    @DisplayName("invalidateMembership fuerza una nueva consulta aunque este cacheada")
    void invalidateMembership_clearsCache() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess("{\"role\":\"GESTOR\"}", MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess("{\"role\":\"STUDENT\"}", MediaType.APPLICATION_JSON));

        assertEquals("GESTOR", courseClient.getMembership(COHORT_ID, USER_ID).role());
        courseClient.invalidateMembership(COHORT_ID, USER_ID);
        assertEquals("STUDENT", courseClient.getMembership(COHORT_ID, USER_ID).role());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership mapea 404 de tpi-course a CommunityException notFound")
    void getMembership_whenNotFound_throwsNotFound() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getMembership(COHORT_ID, USER_ID));
        assertEquals(ErrorTypes.NOT_FOUND, ex.getType());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership mapea 5xx a CommunityException serviceUnavailable con retry-after")
    void getMembership_whenServerError_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withServerError());

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getMembership(COHORT_ID, USER_ID));
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals(30, ex.getRetryAfterSeconds());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership no cachea un 5xx y permite reintentar")
    void getMembership_whenServerError_retriesNextTime() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");
        String uri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/membership?user_id=" + USER_ID + ORGANIZATION_QUERY;
        mockServer.expect(requestTo(uri)).andRespond(withServerError());
        mockServer.expect(requestTo(uri)).andRespond(withSuccess(
                "{\"role\":\"STUDENT\"}", MediaType.APPLICATION_JSON));

        assertThrows(CommunityException.class, () -> courseClient.getMembership(COHORT_ID, USER_ID));
        assertEquals("STUDENT", courseClient.getMembership(COHORT_ID, USER_ID).role());
        mockServer.verify();
    }

    @Test
    @DisplayName("getMembership mapea fallo al obtener token a serviceUnavailable")
    void getMembership_whenTokenFails_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new IllegalStateException("sin token"));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getMembership(COHORT_ID, USER_ID));
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    @DisplayName("getMembership mapea cualquier RuntimeException del proveedor de token a serviceUnavailable")
    void getMembership_whenProviderThrowsUnexpectedRuntimeException_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new IllegalArgumentException("secreto en blanco"));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getMembership(COHORT_ID, USER_ID));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    @DisplayName("getMembership mapea token vacio a serviceUnavailable sin hacer la consulta")
    void getMembership_whenTokenIsBlank_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("  ");

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getMembership(COHORT_ID, USER_ID));

        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    @DisplayName("getCohort devuelve datos basicos de la cohorte")
    void getCohort_whenOk_returnsCohort() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer mock-jwt"))
                .andRespond(withSuccess("{"
                        + "\"course_base_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                        + "\"course_base_name\":\"Programacion I\","
                        + "\"status\":\"ACTIVE\""
                        + "}", MediaType.APPLICATION_JSON));

        CourseCohort cohort = courseClient.getCohort(COHORT_ID);

        assertEquals(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"), cohort.courseBaseId());
        assertEquals("Programacion I", cohort.courseBaseName());
        assertEquals("ACTIVE", cohort.status());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort lee settings.display_name aunque course_base_name venga null")
    void getCohort_whenSettingsHaveDisplayName_exposesIt() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY))
                .andRespond(withSuccess("{"
                        + "\"course_base_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                        + "\"course_base_name\":null,"
                        + "\"status\":\"ACTIVE\","
                        + "\"settings\":{\"display_name\":\"Prueba NPS\",\"color\":\"#fff\"}"
                        + "}", MediaType.APPLICATION_JSON));

        CourseCohort cohort = courseClient.getCohort(COHORT_ID);

        assertNull(cohort.courseBaseName());
        assertEquals("Prueba NPS", cohort.displayName());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort devuelve displayName null cuando no hay settings")
    void getCohort_whenNoSettings_displayNameIsNull() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY))
                .andRespond(withSuccess("{"
                        + "\"course_base_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                        + "\"course_base_name\":\"Programacion I\","
                        + "\"status\":\"ACTIVE\""
                        + "}", MediaType.APPLICATION_JSON));

        assertNull(courseClient.getCohort(COHORT_ID).displayName());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort mapea 404 a notFound")
    void getCohort_whenNotFound_throwsNotFound() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getCohort(COHORT_ID));
        assertEquals(ErrorTypes.NOT_FOUND, ex.getType());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort mapea 5xx a serviceUnavailable")
    void getCohort_whenServerError_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withServerError());

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getCohort(COHORT_ID));
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(30, ex.getRetryAfterSeconds());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort mapea token vacío a serviceUnavailable")
    void getCohort_whenTokenIsBlank_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("");

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getCohort(COHORT_ID));

        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    @DisplayName("getCohort lanza serviceUnavailable cuando el cuerpo viene vacio")
    void getCohort_whenEmptyBody_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");

        String expectedUri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY;
        mockServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> courseClient.getCohort(COHORT_ID));
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort expone el color que el docente eligio en los settings de la cohorte")
    void getCohort_whenSettingsCarryAColor_exposesIt() {
        expectCohort("{\"color\":\"#3A86FF\",\"display_name\":\"Comision 3W3\"}");

        CourseCohort cohort = courseClient.getCohort(COHORT_ID);

        assertEquals("#3A86FF", cohort.color());
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort no falla si los settings no son un objeto: el alta no depende del color")
    void getCohort_whenSettingsAreNotAnObject_stillReturnsTheCohort() {
        expectCohort("[\"no\",\"es\",\"un\",\"objeto\"]");

        CourseCohort cohort = courseClient.getCohort(COHORT_ID);

        assertEquals("Programacion I", cohort.courseBaseName());
        assertNull(cohort.color());
        mockServer.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "blue", "#FFF", "#3A86FFAA", "3A86FF", "#GGGGGG", " #3A86FF"})
    @DisplayName("color ignora lo que no es un hexadecimal de 6 digitos")
    void color_whenNotAHexColor_isNull(final String raw) {
        CourseCohort cohort = new CourseCohort(UUID.randomUUID(), "Curso", "ACTIVE", Map.of("color", raw));

        assertNull(cohort.color());
    }

    @Test
    @DisplayName("color es nulo sin settings, sin la clave o con un valor que no es texto")
    void color_whenSettingsAreMissingOrNotText_isNull() {
        UUID courseBaseId = UUID.randomUUID();

        assertNull(new CourseCohort(courseBaseId, "Curso", "ACTIVE").color());
        assertNull(new CourseCohort(courseBaseId, "Curso", "ACTIVE", Map.of("otra", "#3A86FF")).color());
        assertNull(new CourseCohort(courseBaseId, "Curso", "ACTIVE", Map.of("color", 123)).color());
    }

    @Test
    @DisplayName("color acepta el hexadecimal en mayusculas o minusculas")
    void color_whenHexInLowerCase_isKept() {
        CourseCohort cohort = new CourseCohort(UUID.randomUUID(), "Curso", "ACTIVE", Map.of("color", "#3a86ff"));

        assertEquals("#3a86ff", cohort.color());
    }

    @Test
    @DisplayName("getCohortColor consulta a tpi-course una sola vez y reutiliza la caché")
    void getCohortColor_whenCalledTwice_asksCourseOnce() {
        expectCohort("{\"color\":\"#3A86FF\"}");

        assertEquals(Optional.of("#3A86FF"), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        assertEquals(Optional.of("#3A86FF"), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohortColor recuerda tambien que la cohorte no tiene color")
    void getCohortColor_whenCohortHasNoColor_returnsEmptyAndRemembersIt() {
        expectCohort("{}");

        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohortColor no falla si tpi-course esta caido y vuelve a intentar la proxima vez")
    void getCohortColor_whenCourseIsDown_returnsEmptyAndRetriesNextTime() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");
        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY))
                .andRespond(withServerError());
        expectCohort("{\"color\":\"#3A86FF\"}");

        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        assertEquals(Optional.of("#3A86FF"), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohortColor devuelve vacio cuando tpi-course no conoce la cohorte")
    void getCohortColor_whenCohortDoesNotExist_returnsEmpty() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");
        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohortColor no cachea un 404 y vuelve a consultar")
    void getCohortColor_whenCohortDoesNotExist_retriesNextTime() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");
        String uri = GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY;
        mockServer.expect(requestTo(uri)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        mockServer.expect(requestTo(uri)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohortColor devuelve vacio, sin llamar a tpi-course, cuando falta la organizacion")
    void getCohortColor_whenOrganizationIsMissing_returnsEmptyWithoutCallingCourse() {
        assertEquals(Optional.empty(), courseClient.getCohortColor(COHORT_ID, null));
        mockServer.verify();
    }

    @Test
    @DisplayName("getCohort deja el color en la caché: el alta no obliga a una segunda consulta")
    void getCohort_primesTheColorCache() {
        expectCohort("{\"color\":\"#E76F51\"}");

        courseClient.getCohort(COHORT_ID);

        assertEquals(Optional.of("#E76F51"), courseClient.getCohortColor(COHORT_ID, TestOrganizations.ORGANIZATION_ID));
        mockServer.verify();
    }

    @Test
    @DisplayName("constructor instantiates correctly")
    void constructor_instantiatesCorrectly() {
        CourseClient created = new CourseClient(restClientBuilder.build(), serviceTokenProvider, Duration.ofSeconds(60));
        assertNotNull(created);
    }

    /** Arma la respuesta de tpi-course para la cohorte con los settings indicados (JSON crudo). */
    private void expectCohort(final String settingsJson) {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("mock-jwt");
        mockServer.expect(requestTo(GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID + COHORT_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{"
                        + "\"course_base_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                        + "\"course_base_name\":\"Programacion I\","
                        + "\"status\":\"ACTIVE\","
                        + "\"settings\":" + settingsJson
                        + "}", MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("getActiveReportManagers junta profesores y gestores activos de todas las paginas")
    void getActiveReportManagers_collectsActiveStaffAcrossPages() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn("mock-jwt");
        UUID firstProfessor = UUID.randomUUID();
        UUID secondProfessor = UUID.randomUUID();
        UUID gestor = UUID.randomUUID();
        expectParticipants("PROFESSOR", 0, 2, participant(firstProfessor, "ACTIVE"),
                participant(UUID.randomUUID(), "WITHDRAWN"));
        expectParticipants("PROFESSOR", 1, 2, participant(secondProfessor, "ACTIVE"));
        expectParticipants("GESTOR", 0, 1, participant(gestor, "ACTIVE"), participant(firstProfessor, "ACTIVE"));

        Set<UUID> staff = courseClient.getActiveReportManagers(COHORT_ID, TestOrganizations.ORGANIZATION_ID);

        assertEquals(Set.of(firstProfessor, secondProfessor, gestor), staff);
        mockServer.verify();
    }

    @Test
    @DisplayName("getActiveReportManagers propaga 503 cuando tpi-course falla")
    void getActiveReportManagers_whenCourseFails_throwsServiceUnavailable() {
        when(serviceTokenProvider.token("course-service", List.of("course.enrollment.read"), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn("mock-jwt");
        mockServer.expect(requestTo(participantsUri("PROFESSOR", 0))).andRespond(withServerError());

        CommunityException thrown = assertThrows(CommunityException.class,
                () -> courseClient.getActiveReportManagers(COHORT_ID, TestOrganizations.ORGANIZATION_ID));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown.getStatus());
    }

    private void expectParticipants(final String role, final int page, final int totalPages,
                                    final String... participants) {
        mockServer.expect(requestTo(participantsUri(role, page)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer mock-jwt"))
                .andRespond(withSuccess("{\"content\":[" + String.join(",", participants) + "],"
                        + "\"total_pages\":" + totalPages + "}", MediaType.APPLICATION_JSON));
    }

    private static String participantsUri(final String role, final int page) {
        return GATEWAY_URL + "/api/course/course-cohorts/" + COHORT_ID
                + "/participants?organization_id=" + TestOrganizations.ORGANIZATION_ID
                + "&role=" + role + "&page=" + page + "&size=100";
    }

    private static String participant(final UUID userId, final String status) {
        return "{\"user_id\":\"" + userId + "\",\"status\":\"" + status + "\",\"email\":\"a@b.c\"}";
    }
}
