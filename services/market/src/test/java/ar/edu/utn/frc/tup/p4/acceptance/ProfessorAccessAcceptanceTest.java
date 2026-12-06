package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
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
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertMarketDisabled;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * US-7373 T04: Full professor access acceptance test suite covering reading
 * and writing operations under the unified membership rules. Validates that
 * permissions depend strictly on assignment and granular rights in Cursos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7373 T04: el acceso del profesor depende de su asignación y permiso")
class ProfessorAccessAcceptanceTest {

    private static final String COURSE_ID = "COURSE_7373_PROFESSOR";
    private static final String PROFESSOR_ID = TestUsers.id("usr-prof-7373");
    private static final String NOT_ASSIGNED = "professor-not-assigned";
    private static final String READ_ONLY = "professor-read-only";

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

    // -------------------------------------------------------------------------
    // Matrix sources
    // -------------------------------------------------------------------------

    static Stream<Arguments> readableMemberships() {
        return Stream.of(
                Arguments.of("PROFESSOR con escritura", MembershipRole.PROFESSOR, true, true),
                Arguments.of("PROFESSOR_READ_ONLY con can_read",
                        MembershipRole.PROFESSOR_READ_ONLY, true, false),
                Arguments.of("PROFESSOR_READ_ONLY con can_write null",
                        MembershipRole.PROFESSOR_READ_ONLY, true, null),
                Arguments.of("PROFESSOR con can_write false", MembershipRole.PROFESSOR, true, false),
                Arguments.of("PROFESSOR con can_write null", MembershipRole.PROFESSOR, true, null)
        );
    }

    static Stream<Arguments> rejectedReadMemberships() {
        return Stream.of(
                Arguments.of("PROFESSOR con can_read false", MembershipRole.PROFESSOR, false, true),
                Arguments.of("PROFESSOR_READ_ONLY con can_read false",
                        MembershipRole.PROFESSOR_READ_ONLY, false, false),
                Arguments.of("GESTOR con can_read y can_write", MembershipRole.GESTOR, true, true),
                Arguments.of("STUDENT", MembershipRole.STUDENT, true, false),
                Arguments.of("no asignado (role null)", null, false, false)
        );
    }

    static Stream<Arguments> readOnlyWriteMemberships() {
        return Stream.of(
                Arguments.of("PROFESSOR_READ_ONLY con can_read",
                        MembershipRole.PROFESSOR_READ_ONLY, true, false),
                Arguments.of("PROFESSOR_READ_ONLY con can_write null",
                        MembershipRole.PROFESSOR_READ_ONLY, true, null),
                Arguments.of("PROFESSOR con can_write false", MembershipRole.PROFESSOR, true, false),
                Arguments.of("PROFESSOR con can_write null", MembershipRole.PROFESSOR, true, null)
        );
    }

    // -------------------------------------------------------------------------
    // 1. Reading endpoints: management listing, legacy detail, sales summary
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}")
    @MethodSource("readableMemberships")
    @DisplayName("Lectura permitida: gestión, detalle legacy y ventas responden 200 con lectura")
    void readableProfessor_seesManagementListingLegacyDetailAndSalesSummary(
            String label, MembershipRole role, boolean canRead, Boolean canWrite) {
        Long offerId = persistOffer(true);
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, role, canRead, canWrite);

        // Listado de gestión
        ResponseEntity<String> listing = get(manageListingUrl(), professor());
        assertThat(listing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(listing).findValuesAsText("id")).contains(offerId.toString());

        // Detalle de oferta legacy
        ResponseEntity<String> detail = get(legacyDetailUrl(offerId), professor());
        assertThat(detail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(detail).path("id").asLong()).isEqualTo(offerId);

        // Resumen de ventas
        ResponseEntity<String> sales = get(salesSummaryUrl(), professor());
        assertThat(sales.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(sales).path("course_id").asText()).isEqualTo(COURSE_ID);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedReadMemberships")
    @DisplayName("Lectura denegada: membresía sin lectura de profesor recibe 403 professor-not-assigned")
    void rejectedMembership_isDeniedFromReading(
            String label, MembershipRole role, boolean canRead, Boolean canWrite) {
        Long offerId = persistOffer(true);
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, role, canRead, canWrite);

        assertProblem(get(manageListingUrl(), professor()), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
        assertProblem(get(legacyDetailUrl(offerId), professor()), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
        assertProblem(get(salesSummaryUrl(), professor()), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
    }

    @Test
    @DisplayName("Detalle por curso (/courses/{c}/catalog/{id}) rechaza con 403 access-denied sin llamar a Cursos")
    void courseOfferDetailRoute_deniedByPreAuthorizeWithoutCallingCourses() {
        Long offerId = persistOffer(true);
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, MembershipRole.PROFESSOR, true, true);

        ResponseEntity<String> response = get(courseDetailUrl(offerId), professor());
        assertProblem(response, HttpStatus.FORBIDDEN, "access-denied");

        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    // -------------------------------------------------------------------------
    // 2. Writing endpoints: publish, edit, update status
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Escritura permitida: PROFESSOR con can_write=true publica, edita y cambia estado (persiste en BD)")
    void writableProfessor_canPublishEditAndChangeStatus() {
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, MembershipRole.PROFESSOR, true, true);

        // 1. Alta de oferta (POST)
        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo US-7373 Publicado")
                .customDescription("Descripción de prueba")
                .coinPrice(200)
                .totalStock(10)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();

        ResponseEntity<String> publishResp = post(manageListingUrl(), professor(), publishDto);
        assertThat(publishResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Long createdOfferId = parse(publishResp).path("id").asLong();
        persistedOfferIds.add(createdOfferId);

        CourseCatalogOfferEntity created = offerRepository.findById(createdOfferId).orElseThrow();
        assertThat(created.getCustomName()).isEqualTo("Escudo US-7373 Publicado");
        assertThat(created.getCoinPrice()).isEqualTo(200);
        assertThat(created.getActive()).isTrue();

        // 2. Edición de oferta (PATCH)
        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder()
                .customName("Escudo US-7373 Modificado")
                .coinPrice(280)
                .build();

        ResponseEntity<String> editResp = patch(manageEditUrl(createdOfferId), professor(), updateDto);
        assertThat(editResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        CourseCatalogOfferEntity edited = offerRepository.findById(createdOfferId).orElseThrow();
        assertThat(edited.getCustomName()).isEqualTo("Escudo US-7373 Modificado");
        assertThat(edited.getCoinPrice()).isEqualTo(280);

        // 3. Cambio de estado (PATCH edit con active)
        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder()
                .active(false)
                .build();

        ResponseEntity<String> statusResp = patch(manageEditUrl(createdOfferId), professor(), statusDto);
        assertThat(statusResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        CourseCatalogOfferEntity deactivated = offerRepository.findById(createdOfferId).orElseThrow();
        assertThat(deactivated.getActive()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("readOnlyWriteMemberships")
    @DisplayName("Escritura denegada (read-only): responde 403 professor-read-only y nada se modifica en BD")
    void readOnlyProfessor_deniedWithProfessorReadOnly_databaseUnchanged(
            String label, MembershipRole role, boolean canRead, Boolean canWrite) {
        Long offerId = persistOffer(true);
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, role, canRead, canWrite);

        long countBefore = offerRepository.count();
        List<Long> courseOfferIdsBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID)
                .stream().map(CourseCatalogOfferEntity::getId).toList();
        OfferSnapshot snapshot = captureSnapshot(offerId);

        // 1. Alta rechazada
        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo No Permitido")
                .coinPrice(150)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
        assertProblem(post(manageListingUrl(), professor(), publishDto), HttpStatus.FORBIDDEN, READ_ONLY);
        assertThat(offerRepository.count()).isEqualTo(countBefore);
        assertNoNewOfferInCourse(COURSE_ID, courseOfferIdsBefore, countBefore);
        assertOfferUnchanged(offerId, snapshot);

        // 2. Edición rechazada
        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder()
                .customName("Nombre Modificado Ilegal")
                .coinPrice(999)
                .build();
        assertProblem(patch(manageEditUrl(offerId), professor(), updateDto), HttpStatus.FORBIDDEN, READ_ONLY);
        CourseCatalogOfferEntity offerAfterEdit = offerRepository.findById(offerId).orElseThrow();
        assertThat(offerAfterEdit.getCustomName()).isEqualTo("Escudo US-7373 Base");
        assertThat(offerAfterEdit.getCoinPrice()).isEqualTo(100);
        assertOfferUnchanged(offerId, snapshot);

        // 3. Cambio de estado rechazado
        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder().active(false).build();
        assertProblem(patch(manageEditUrl(offerId), professor(), statusDto), HttpStatus.FORBIDDEN, READ_ONLY);
        CourseCatalogOfferEntity offerAfterStatus = offerRepository.findById(offerId).orElseThrow();
        assertThat(offerAfterStatus.getActive()).isTrue();
        assertOfferUnchanged(offerId, snapshot);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedReadMemberships")
    @DisplayName("Escritura denegada (no asignado): responde 403 professor-not-assigned y nada se modifica en BD")
    void unassignedOrGestor_deniedWithProfessorNotAssigned_databaseUnchanged(
            String label, MembershipRole role, boolean canRead, Boolean canWrite) {
        Long offerId = persistOffer(true);
        givenMembership(COURSE_ID, PROFESSOR_ID, CohortStatus.ACTIVE, role, canRead, canWrite);

        long countBefore = offerRepository.count();
        List<Long> courseOfferIdsBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID)
                .stream().map(CourseCatalogOfferEntity::getId).toList();
        OfferSnapshot snapshot = captureSnapshot(offerId);

        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo No Asignado")
                .coinPrice(150)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
        assertProblem(post(manageListingUrl(), professor(), publishDto), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
        assertThat(offerRepository.count()).isEqualTo(countBefore);
        assertNoNewOfferInCourse(COURSE_ID, courseOfferIdsBefore, countBefore);
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder().coinPrice(999).build();
        assertProblem(patch(manageEditUrl(offerId), professor(), updateDto), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder().active(false).build();
        assertProblem(patch(manageEditUrl(offerId), professor(), statusDto), HttpStatus.FORBIDDEN, NOT_ASSIGNED);
        assertOfferUnchanged(offerId, snapshot);
    }

    // -------------------------------------------------------------------------
    // 3. Batch Catalog summary: listing from Cursos (T05)
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Resumen de catálogo (T05): PROFESSOR y PROFESSOR_READ_ONLY aparecen; "
            + "GESTOR, cohorte inactiva o no listada se omiten sin 403; una llamada y 0 findMembership")
    void catalogSummary_usesSingleListingCall_filtersAppropriately() {
        persistOffer(true);
        String otherCourseId = "COURSE_OTHER_7373";

        doReturn(List.of(
                new CourseCohortItemResponseDto(COURSE_ID, "Base " + COURSE_ID, "ACTIVE",
                        null, null, "PROFESSOR", null),
                new CourseCohortItemResponseDto(otherCourseId, "Base " + otherCourseId, "ACTIVE",
                        null, null, "PROFESSOR_READ_ONLY", null),
                new CourseCohortItemResponseDto("COURSE_GESTOR", "Base Gestor", "ACTIVE",
                        null, null, "GESTOR", null),
                new CourseCohortItemResponseDto("COURSE_DRAFT", "Base Draft", "DRAFT",
                        null, null, "PROFESSOR", null)
        )).when(courseCohortClient).listProfessorCohorts(PROFESSOR_ID);

        String requested = String.join(",", COURSE_ID, otherCourseId, "COURSE_GESTOR",
                "COURSE_DRAFT", "COURSE_NOT_LISTED");

        ResponseEntity<String> response = get(catalogSummaryUrl(requested), professor());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        List<String> resultCourseIds = new ArrayList<>();
        for (var node : parse(response)) {
            resultCourseIds.add(node.path("course_id").asText());
        }

        assertThat(resultCourseIds).containsExactly(COURSE_ID, otherCourseId);
        verify(courseCohortClient, times(1)).listProfessorCohorts(PROFESSOR_ID);
        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    @Test
    @DisplayName("Resumen de catálogo (T05): Cursos caído en listProfessorCohorts propaga 503")
    void catalogSummary_cursosUnavailable_returns503() {
        doThrow(new CourseServiceUnavailableException()).when(courseCohortClient)
                .listProfessorCohorts(PROFESSOR_ID);

        assertCoursesUnavailable(get(catalogSummaryUrl(COURSE_ID), professor()));
    }

    // -------------------------------------------------------------------------
    // 4. Downstream Cursos outage (503) on all routes
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Cursos caído: gestión, detalle legacy, ventas y escrituras responden 503")
    void coursesUnavailable_propagates503OnAllEndpoints() {
        Long offerId = persistOffer(true);
        doThrow(new CourseServiceUnavailableException()).when(courseCohortClient)
                .findMembership(eq(COURSE_ID), eq(PROFESSOR_ID));

        // Lectura
        assertCoursesUnavailable(get(manageListingUrl(), professor()));
        assertCoursesUnavailable(get(legacyDetailUrl(offerId), professor()));
        assertCoursesUnavailable(get(salesSummaryUrl(), professor()));

        long countBefore = offerRepository.count();
        List<Long> courseOfferIdsBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID)
                .stream().map(CourseCatalogOfferEntity::getId).toList();
        OfferSnapshot snapshot = captureSnapshot(offerId);

        // Escritura
        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Caída")
                .coinPrice(150)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
        assertCoursesUnavailable(post(manageListingUrl(), professor(), publishDto));
        assertThat(offerRepository.count()).isEqualTo(countBefore);
        assertNoNewOfferInCourse(COURSE_ID, courseOfferIdsBefore, countBefore);
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder().coinPrice(333).build();
        assertCoursesUnavailable(patch(manageEditUrl(offerId), professor(), updateDto));
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder().active(false).build();
        assertCoursesUnavailable(patch(manageEditUrl(offerId), professor(), statusDto));
        assertOfferUnchanged(offerId, snapshot);
    }

    // -------------------------------------------------------------------------
    // 5. Market disabled precedence over professor membership
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {
            CourseCohortClientStub.DRAFT_COURSE_ID,
            CourseCohortClientStub.ARCHIVED_COURSE_ID,
            CourseCohortClientStub.DISABLED_COURSE_ID
    })
    @DisplayName("Mercado deshabilitado gana: cohorte no ACTIVE responde 403 course-market-disabled "
            + "incluso con membresía PROFESSOR con escritura")
    void disabledMarket_takesPrecedenceOverProfessorMembership(String disabledCourseId) {
        Long offerId = persistOfferForCourse(disabledCourseId, true);
        givenMembership(disabledCourseId, PROFESSOR_ID, CohortStatus.DRAFT,
                MembershipRole.PROFESSOR, true, true);

        // Listado de gestión
        assertMarketDisabled(get("/api/market/courses/" + disabledCourseId + "/catalog/manage", professor()));

        // Resumen de ventas
        assertMarketDisabled(get("/api/market/courses/" + disabledCourseId + "/sales/summary", professor()));

        // Detalle legacy
        assertMarketDisabled(get(legacyDetailUrl(offerId), professor()));

        long countBefore = offerRepository.count();
        List<Long> courseOfferIdsBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, disabledCourseId)
                .stream().map(CourseCatalogOfferEntity::getId).toList();
        OfferSnapshot snapshot = captureSnapshot(offerId);

        // Escrituras
        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Mercado Deshabilitado")
                .coinPrice(150)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
        assertMarketDisabled(post("/api/market/courses/" + disabledCourseId + "/catalog/manage",
                professor(), publishDto));
        assertThat(offerRepository.count()).isEqualTo(countBefore);
        assertNoNewOfferInCourse(disabledCourseId, courseOfferIdsBefore, countBefore);
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder().coinPrice(300).build();
        assertMarketDisabled(patch("/api/market/courses/" + disabledCourseId + "/catalog/manage/" + offerId,
                professor(), updateDto));
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder().active(false).build();
        assertMarketDisabled(patch("/api/market/courses/" + disabledCourseId
                + "/catalog/manage/" + offerId, professor(), statusDto));
        assertOfferUnchanged(offerId, snapshot);
    }

    // -------------------------------------------------------------------------
    // 6. Blank X-User-Id with PROFESSOR role: preserves current error without Cursos
    // -------------------------------------------------------------------------

    @ParameterizedTest(name = "X-User-Id=''{0}''")
    @ValueSource(strings = {"", "  "})
    @DisplayName("X-User-Id vacío o en blanco con rol PROFESSOR: "
            + "fija el comportamiento actual (401 not-authenticated) sin consultar a Cursos")
    void blankUserIdWithProfessorRole_failsWithoutCallingCourses(String blankId) {
        Long offerId = persistOffer(true);

        // Listado de gestión: 401 not-authenticated
        assertProblem(get(manageListingUrl(), user(blankId, "PROFESSOR")),
                HttpStatus.UNAUTHORIZED, "not-authenticated");

        // Detalle legacy: 401 not-authenticated
        assertProblem(get(legacyDetailUrl(offerId), user(blankId, "PROFESSOR")),
                HttpStatus.UNAUTHORIZED, "not-authenticated");

        // Resumen de ventas: 401 not-authenticated
        assertProblem(get(salesSummaryUrl(), user(blankId, "PROFESSOR")),
                HttpStatus.UNAUTHORIZED, "not-authenticated");

        // Resumen de catálogo: 401 not-authenticated
        assertProblem(get(catalogSummaryUrl(COURSE_ID), user(blankId, "PROFESSOR")),
                HttpStatus.UNAUTHORIZED, "not-authenticated");

        long countBefore = offerRepository.count();
        List<Long> courseOfferIdsBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID)
                .stream().map(CourseCatalogOfferEntity::getId).toList();
        OfferSnapshot snapshot = captureSnapshot(offerId);

        // Escrituras: 401 not-authenticated
        CatalogOfferPublishDto publishDto = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Sin Usuario")
                .coinPrice(150)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
        assertProblem(post(manageListingUrl(), user(blankId, "PROFESSOR"), publishDto),
                HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertThat(offerRepository.count()).isEqualTo(countBefore);
        assertNoNewOfferInCourse(COURSE_ID, courseOfferIdsBefore, countBefore);
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder().coinPrice(222).build();
        assertProblem(patch(manageEditUrl(offerId), user(blankId, "PROFESSOR"), updateDto),
                HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertOfferUnchanged(offerId, snapshot);

        CatalogOfferUpdateDto statusDto = CatalogOfferUpdateDto.builder().active(false).build();
        assertProblem(patch(manageEditUrl(offerId), user(blankId, "PROFESSOR"), statusDto),
                HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertOfferUnchanged(offerId, snapshot);

        verify(courseCohortClient, never()).findMembership(any(), any());
        verify(courseCohortClient, never()).listProfessorCohorts(any());
    }

    // -------------------------------------------------------------------------
    // Helpers and Fixtures
    // -------------------------------------------------------------------------

    private void givenMembership(String courseId, String userId, CohortStatus status,
                                 MembershipRole role, boolean canRead, Boolean canWrite) {
        doReturn(new CohortMembership(status, role, canRead, canWrite)).when(courseCohortClient)
                .findMembership(courseId, userId);
    }

    private static Consumer<HttpHeaders> professor() {
        return user(PROFESSOR_ID, "PROFESSOR");
    }

    private static String manageListingUrl() {
        return "/api/market/courses/" + COURSE_ID + "/catalog/manage";
    }

    private static String manageEditUrl(Long offerId) {
        return "/api/market/courses/" + COURSE_ID + "/catalog/manage/" + offerId;
    }

    private static String legacyDetailUrl(Long offerId) {
        return "/api/market/offers/" + offerId;
    }

    private static String courseDetailUrl(Long offerId) {
        return "/api/market/courses/" + COURSE_ID + "/catalog/" + offerId;
    }

    private static String salesSummaryUrl() {
        return "/api/market/courses/" + COURSE_ID + "/sales/summary";
    }

    private static String catalogSummaryUrl(String courseIds) {
        return "/api/market/courses/catalog/summary?courseIds=" + courseIds;
    }

    private ResponseEntity<String> get(String uri, Consumer<HttpHeaders> headers) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET, uri, headers, null);
    }

    private ResponseEntity<String> post(String uri, Consumer<HttpHeaders> headers, Object body) {
        return MarketAvailabilityHttp.send(client, HttpMethod.POST, uri, headers, body);
    }

    private ResponseEntity<String> patch(String uri, Consumer<HttpHeaders> headers, Object body) {
        return MarketAvailabilityHttp.send(client, HttpMethod.PATCH, uri, headers, body);
    }

    private Long persistOffer(boolean active) {
        return persistOfferForCourse(COURSE_ID, active);
    }

    private Long persistOfferForCourse(String courseId, boolean active) {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo US-7373 Base")
                .customDescription("Escudo de prueba US-7373")
                .coinPrice(100)
                .totalStock(10)
                .availableStock(10)
                .active(active)
                .deleted(false)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build()).getId();
        persistedOfferIds.add(id);
        return id;
    }

    private record OfferSnapshot(
            Integer coinPrice,
            String customName,
            String customDescription,
            Integer totalStock,
            Integer availableStock,
            Boolean active,
            LocalDateTime publicationExpiresAt,
            LocalDateTime updatedAt
    ) {
        static OfferSnapshot from(CourseCatalogOfferEntity entity) {
            return new OfferSnapshot(
                    entity.getCoinPrice(),
                    entity.getCustomName(),
                    entity.getCustomDescription(),
                    entity.getTotalStock(),
                    entity.getAvailableStock(),
                    entity.getActive(),
                    entity.getPublicationExpiresAt(),
                    entity.getUpdatedAt()
            );
        }
    }

    private OfferSnapshot captureSnapshot(Long offerId) {
        CourseCatalogOfferEntity current = offerRepository.findById(offerId).orElseThrow();
        return OfferSnapshot.from(current);
    }

    private void assertOfferUnchanged(Long offerId, OfferSnapshot expected) {
        CourseCatalogOfferEntity current = offerRepository.findById(offerId).orElseThrow();
        assertThat(current.getCoinPrice()).isEqualTo(expected.coinPrice());
        assertThat(current.getCustomName()).isEqualTo(expected.customName());
        assertThat(current.getCustomDescription()).isEqualTo(expected.customDescription());
        assertThat(current.getTotalStock()).isEqualTo(expected.totalStock());
        assertThat(current.getAvailableStock()).isEqualTo(expected.availableStock());
        assertThat(current.getActive()).isEqualTo(expected.active());
        assertThat(current.getPublicationExpiresAt()).isEqualTo(expected.publicationExpiresAt());
        assertThat(current.getUpdatedAt()).isEqualTo(expected.updatedAt());
    }

    private void assertNoNewOfferInCourse(String courseId, List<Long> expectedOfferIds, long expectedTotalCount) {
        assertThat(offerRepository.count()).isEqualTo(expectedTotalCount);
        List<Long> currentIds = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, courseId)
                .stream()
                .map(CourseCatalogOfferEntity::getId)
                .toList();
        assertThat(currentIds).containsExactlyElementsOf(expectedOfferIds);
    }
}
