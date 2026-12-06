package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertCoursesUnavailable;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * US-7369 T03, storefront family: the course listing, the course offer detail and the legacy {@code /offers/{id}}
 * detail let a student in only with a {@code STUDENT} membership that may read the cohort. A non-member or a
 * {@code PENDING} enrollment ({@code role: null}), a {@code STUDENT} without {@code can_read}, a {@code GESTOR} and a
 * professor all get the existing {@code student-not-enrolled} error (a professor who sends its own
 * {@code PROFESSOR} role is stopped earlier by the role guard), a blank {@code X-User-Id} is rejected without
 * asking Cursos, and a Cursos outage answers {@code 503}. The cohort is {@code ACTIVE} in every case, so the market
 * check (US-7362) always passes and the membership decides.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7369 T03: la tienda solo se ve con membresía STUDENT y can_read")
class StorefrontStudentAccessAcceptanceTest {

    private static final String COURSE_ID = "COURSE_7369_STOREFRONT";
    private static final String STUDENT_ID = TestUsers.id("usr-student-7369");
    private static final String NOT_ENROLLED = "student-not-enrolled";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private RestClient client;

    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    static Stream<Arguments> rejectedMemberships() {
        return Stream.of(
                Arguments.of("no miembro o inscripción PENDING (role null)", null, false, false),
                Arguments.of("STUDENT sin can_read", MembershipRole.STUDENT, false, false),
                Arguments.of("GESTOR", MembershipRole.GESTOR, true, true),
                Arguments.of("PROFESSOR en una ruta de alumno", MembershipRole.PROFESSOR, true, true),
                Arguments.of("PROFESSOR_READ_ONLY en una ruta de alumno", MembershipRole.PROFESSOR_READ_ONLY,
                        true, false));
    }

    static Stream<Arguments> rejectedMembershipsPerRoute() {
        return Stream.of("/catalog", "/catalog/{offerId}", "/offers/{offerId}")
                .flatMap(route -> rejectedMemberships().map(membership -> {
                    Object[] values = membership.get();
                    return Arguments.of(route, values[0], values[1], values[2], values[3]);
                }));
    }

    @Test
    @DisplayName("Un STUDENT con can_read ve el listado, el detalle por curso y el detalle legacy (200)")
    void readableStudent_seesListingAndDetails() {
        Long offerId = persistOffer();
        givenMembership(STUDENT_ID, MembershipRole.STUDENT, true, false);

        ResponseEntity<String> listing = get(path("/catalog", offerId), student(STUDENT_ID));
        assertThat(listing.getStatusCode()).as("body %s", listing.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(listing).findValuesAsText("id")).contains(offerId.toString());

        ResponseEntity<String> detail = get(path("/catalog/{offerId}", offerId), student(STUDENT_ID));
        assertThat(detail.getStatusCode()).as("body %s", detail.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(detail).path("id").asLong()).isEqualTo(offerId);

        ResponseEntity<String> legacy = get(path("/offers/{offerId}", offerId), student(STUDENT_ID));
        assertThat(legacy.getStatusCode()).as("body %s", legacy.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(legacy).path("course_id").asText()).isEqualTo(COURSE_ID);
    }

    @ParameterizedTest(name = "{0} · {1}")
    @MethodSource("rejectedMembershipsPerRoute")
    @DisplayName("Una membresía que no es STUDENT con can_read recibe 403 student-not-enrolled")
    void membershipWithoutStudentRead_isRejected(String route, String label, MembershipRole role, boolean canRead,
                                                 Boolean canWrite) {
        Long offerId = persistOffer();
        String userId = TestUsers.id("usr-7369-rejected");
        givenMembership(userId, role, canRead, canWrite);

        assertProblem(get(path(route, offerId), student(userId)), HttpStatus.FORBIDDEN, NOT_ENROLLED);
    }

    @Test
    @DisplayName("Un profesor con su propio header PROFESSOR no ve el listado de alumno: 403 access-denied "
            + "sin consultar a Cursos")
    void professorWithProfessorHeader_isDeniedFromListingWithoutCallingCourses() {
        persistOffer();
        String professorId = TestUsers.id("prof-7369");
        givenMembership(professorId, MembershipRole.PROFESSOR, true, true);

        assertProblem(get(path("/catalog", null), user(professorId, "PROFESSOR")), HttpStatus.FORBIDDEN,
                "access-denied");

        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/catalog", "/catalog/{offerId}", "/offers/{offerId}"})
    @DisplayName("Un alumno con X-User-Id vacío se rechaza (401) sin consultar a Cursos")
    void blankUserId_isRejectedWithoutCallingCourses(String route) {
        Long offerId = persistOffer();

        for (String blank : List.of("", "  ")) {
            assertProblem(get(path(route, offerId), student(blank)), HttpStatus.UNAUTHORIZED, "not-authenticated");
        }

        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    @Test
    @DisplayName("Con Cursos caído para el alumno, el listado y los dos detalles responden 503")
    void coursesUnavailableForStudent_returns503() {
        Long offerId = persistOffer();
        doThrow(new CourseServiceUnavailableException()).when(courseCohortClient)
                .findMembership(COURSE_ID, STUDENT_ID);

        assertCoursesUnavailable(get(path("/catalog", offerId), student(STUDENT_ID)));
        assertCoursesUnavailable(get(path("/catalog/{offerId}", offerId), student(STUDENT_ID)));
        assertCoursesUnavailable(get(path("/offers/{offerId}", offerId), student(STUDENT_ID)));
    }

    private void givenMembership(String userId, MembershipRole role, boolean canRead, Boolean canWrite) {
        doReturn(new CohortMembership(CohortStatus.ACTIVE, role, canRead, canWrite)).when(courseCohortClient)
                .findMembership(COURSE_ID, userId);
    }

    private static String path(String route, Long offerId) {
        String resolved = offerId == null ? route : route.replace("{offerId}", offerId.toString());
        return route.startsWith("/offers") ? "/api/market" + resolved
                : "/api/market/courses/" + COURSE_ID + resolved;
    }

    private static Consumer<HttpHeaders> student(String userId) {
        return user(userId, "STUDENT");
    }

    private ResponseEntity<String> get(String uri, Consumer<HttpHeaders> headers) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET, uri, headers, null);
    }

    private Long persistOffer() {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo US-7369 tienda")
                .coinPrice(150)
                .totalStock(5)
                .availableStock(5)
                .active(true)
                .deleted(false)
                .charges(2)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build()).getId();
        persistedOfferIds.add(id);
        return id;
    }
}
