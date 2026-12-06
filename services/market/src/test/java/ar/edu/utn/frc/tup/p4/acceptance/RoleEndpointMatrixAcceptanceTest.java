package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Role × endpoint security matrix (US-5214 T04, Taiga #5218): every business
 * endpoint is called over real HTTP by every kind of caller, through the
 * gateway filter, the authz starter ({@code @RequirePermission} deciding by role while {@code authz.mode} is
 * {@code off}), the service guards of {@code @PreAuthorize} and the service checks. It covers 25 of the 36 routes of
 * the plan; {@code AuthzOffModeAcceptanceTest} runs all 36 through every role header.
 *
 * <p>A cell is <em>allowed</em> when the response is not 401, is below 500 and
 * is not a 403 whose problem {@code type} is one of {@link #ACCESS_DENIAL_TYPES}.
 * Write routes target a closed course, so an allowed call stops at
 * {@code 403 course-market-disabled} and nothing is created or modified. That
 * check runs after the role rules of the security layer but before the
 * course assignment rules of the service (US-7362), so the unassigned
 * professor rows target an open course instead. Group 4 holds the
 * administrative bypasses of US-5214 T05 (Taiga #6807); the GESTOR rows keep
 * today's behaviour and say so in their name until vault Q-024 decides what
 * GESTOR is. Group 5 covers professor access by membership role and
 * permissions (US-7373 T04, Taiga #7377). Rows 27 to 33 are the chest
 * management routes (US-12002 T07, Taiga #12011); rows 34 and 35 are the
 * student chest routes (US-12003 T04, Taiga #12015); row 36 is the chest
 * purchase (US-12004 T04, Taiga #12019). Runs on a random port with no
 * bean overrides, so it shares the cached context with the other acceptance
 * classes.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("US-5214 T04: matriz de seguridad por rol y endpoint")
class RoleEndpointMatrixAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    private static final String OPEN_COURSE = "COURSE_T04_MATRIX";
    private static final String CLOSED_COURSE = CourseCohortClientStub.ARCHIVED_COURSE_ID;

    /**
     * User id every matrix call sends; the mock clients treat it as enrolled and assigned
     * (the "student" in it makes the Cursos stub report a STUDENT membership, US-7369).
     */
    private static final String CALLER_ID = TestUsers.id("usr-t04-student-caller");
    private static final String PROFESSOR_CALLER_ID = TestUsers.id("usr-t04-professor-caller");
    private static final String OWNER_ID = TestUsers.id("usr-t04-owner");
    private static final String SERVICE_ID = "svc-t04-matrix";
    private static final String CATALOG_READ_SCOPE = "market.catalog.read";
    private static final long MISSING_ORDER_ID = Long.MAX_VALUE;
    private static final long MISSING_GOAL_ID = Long.MAX_VALUE;
    private static final long MISSING_CHEST_ID = Long.MAX_VALUE;

    private static final String UNASSIGNED = CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID;
    private static final String UNENROLLED = CourseCohortClientStub.UNENROLLED_STUDENT_ID;
    private static final List<String> PROFESSOR_DECOYS = List.of(
            "PROFESSOR, NOT_ADMIN", "PROFESSOR, SYSTEMS", "PROFESSOR, ADMINISTRATIVE", "PROFESSOR, GESTORA");
    private static final List<String> STUDENT_DECOYS = List.of(
            "STUDENT, NOT_ADMIN", "STUDENT, SYSTEMS", "STUDENT, ADMINISTRATIVE", "STUDENT, GESTORA");

    private static final String MARK_Q024 = " (comportamiento actual; depende de Q-024)";

    /**
     * Problem types that mean a caller was denied by an access rule, as opposed
     * to a business rule such as {@code course-market-disabled}.
     */
    private static final Set<String> ACCESS_DENIAL_TYPES = Set.of(
            "access-denied", "professor-not-assigned", "professor-read-only", "student-not-enrolled",
            "order-access-denied");

    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

    private RestClient client;
    private Long openOfferId;
    private Long closedOfferId;
    private Long otherStudentOrderId;

    @BeforeAll
    void setUpFixtures() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        openOfferId = persistActiveOffer(OPEN_COURSE);
        closedOfferId = persistActiveOffer(CLOSED_COURSE);
        otherStudentOrderId = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(OPEN_COURSE)
                .studentId(OWNER_ID)
                .offerId(openOfferId)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idemp-t04-" + UUID.randomUUID())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build()).getId();
    }

    @AfterAll
    void tearDownFixtures() {
        assertThat(offersOf(OPEN_COURSE)).as("offers of the open course").containsExactly(openOfferId);
        assertThat(offersOf(CLOSED_COURSE)).as("offers of the closed course").containsExactly(closedOfferId);
        assertThat(ordersOf(OPEN_COURSE)).as("orders of the open course").containsExactly(otherStudentOrderId);
        assertThat(ordersOf(CLOSED_COURSE)).as("orders of the closed course").isEmpty();
        orderRepository.deleteById(otherStudentOrderId);
        offerRepository.deleteAllById(List.of(openOfferId, closedOfferId));
        offerRepository.deleteAll(offerRepository.findAll().stream()
                .filter(offer -> offer.getItemType() == ItemType.ROBOT_SKIN && List.of(OPEN_COURSE, CLOSED_COURSE).contains(offer.getCourseId())).toList());
    }

    // ------------------------------------------------------------------ group 1

    @ParameterizedTest(name = "{0}")
    @MethodSource("authorizationMatrix")
    @DisplayName("Grupo 1: cada principal en cada endpoint, por la capa de autorización")
    void authorizationMatrix(String name, Endpoint endpoint, Principal principal) {
        ResponseEntity<String> response = send(endpoint.request().get(), principal.headers());

        if (!principal.authenticated()) {
            assertDenied(response, 401, "not-authenticated");
        } else if (endpoint.row() == 4 && principal.roles().equals(Set.of(UserRole.GESTOR))) {
            assertDenied(response, 403, "professor-not-assigned");
        } else if (isAllowed(endpoint, principal)) {
            assertGotPast(response);
        } else {
            assertDenied(response, 403, "access-denied");
        }
    }

    Stream<Arguments> authorizationMatrix() {
        return endpoints().stream().flatMap(e -> principals().stream().map(p -> Arguments.of(
                "#" + e.row() + " " + e.route() + " · " + p.name() + p.mark(), e, p)));
    }

    private static boolean isAllowed(Endpoint endpoint, Principal principal) {
        return !Collections.disjoint(endpoint.allowed(), principal.roles())
                && (!endpoint.needsScope() || principal.hasScope());
    }

    // ------------------------------------------------------------------ groups 2 and 3

    @ParameterizedTest(name = "{0}")
    @MethodSource("serviceDecoys")
    @DisplayName("Grupo 2: un señuelo junto a un rol legítimo no otorga un rol en los chequeos de los services")
    void serviceDecoys(String name, Case scenario) {
        scenario.check().accept(send(scenario.request().get(), scenario.headers()));
    }

    Stream<Arguments> serviceDecoys() {
        Stream<Case> professors = PROFESSOR_DECOYS.stream().flatMap(decoy -> Stream.concat(
                IntStream.of(2, 4, 6, 7, 9, 19, 20, 21, 22).mapToObj(row -> new Case(
                        "#" + row + " · docente no asignado '" + decoy + "' → 403 professor-not-assigned",
                        unassignedProfessorRequest(row), userHeaders(decoy, UNASSIGNED),
                        denied(403, "professor-not-assigned"))),
                Stream.of(new Case("#8 · docente no asignado '" + decoy + "' → 200 sin el curso",
                        endpoint(8).request(), userHeaders(decoy, UNASSIGNED), r -> {
                            assertThat(r.getStatusCode().value()).isEqualTo(200);
                            assertThat(r.getBody()).doesNotContain(OPEN_COURSE);
                        }))));
        Stream<Case> students = STUDENT_DECOYS.stream().flatMap(decoy -> Stream.concat(
                IntStream.of(2, 12, 13, 34, 35).mapToObj(row -> new Case(
                        "#" + row + " · alumno no inscripto '" + decoy + "' → 403 student-not-enrolled",
                        endpoint(row).request(), userHeaders(decoy, UNENROLLED),
                        denied(403, "student-not-enrolled"))),
                Stream.of(new Case("#11 · orden de otro alumno, '" + decoy + "' → 403 order-access-denied",
                        () -> get("/api/market/orders/stream/" + otherStudentOrderId),
                        userHeaders(decoy, CALLER_ID), denied(403, "order-access-denied")))));
        Stream<Case> msLeak = Stream.concat(
                IntStream.of(2, 12, 13, 34, 35).mapToObj(row -> new Case(
                        "#" + row + " · alumno no inscripto 'STUDENT, MS' → 403 student-not-enrolled",
                        endpoint(row).request(), userHeaders("STUDENT, MS", UNENROLLED),
                        denied(403, "student-not-enrolled"))),
                Stream.of(new Case("#8 · docente no asignado 'PROFESSOR, MS' → 200 sin el curso",
                        endpoint(8).request(), userHeaders("PROFESSOR, MS", UNASSIGNED), r -> {
                            assertThat(r.getStatusCode().value()).isEqualTo(200);
                            assertThat(r.getBody()).doesNotContain(OPEN_COURSE);
                        })));
        return Stream.of(professors, students, msLeak).flatMap(c -> c).map(c -> Arguments.of(c.name(), c));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("identity")
    @DisplayName("Grupo 3: la identidad del usuario cuando llama un servicio o falta X-User-Id")
    void identity(String name, Case scenario) {
        scenario.check().accept(send(scenario.request().get(), scenario.headers()));
    }

    Stream<Arguments> identity() {
        Stream<Case> missing = IntStream.of(2, 8, 10, 12, 13, 19, 20, 21, 22, 24, 25, 26, 34, 35, 36).mapToObj(row -> new Case(
                "#" + row + " · servicio MS sin X-User-Id → 400 missing-header",
                endpoint(row).request(), service("MS", null), denied(400, "missing-header")));
        Stream<Case> blank = Stream.of("", "  ").flatMap(id -> Stream.of(
                IntStream.of(2, 12, 13, 34, 35).mapToObj(row -> new Case(
                        "#" + row + " · servicio MS con X-User-Id='" + id + "' → 403 student-not-enrolled",
                        endpoint(row).request(), serviceWithCatalogRead(id), denied(403, "student-not-enrolled"))),
                Stream.of(new Case("#10 · servicio MS con X-User-Id='" + id + "' → 403 y no crea la orden",
                        () -> purchase(OPEN_COURSE, openOfferId), serviceWithCatalogRead(id),
                        denied(403, "student-not-enrolled"))),
                Stream.of(new Case("#36 · servicio MS con X-User-Id='" + id + "' → 403 y no crea la orden de cofre",
                        () -> chestPurchase(OPEN_COURSE), serviceWithCatalogRead(id),
                        denied(403, "student-not-enrolled"))),
                Stream.of(new Case("#8 · servicio MS con X-User-Id='" + id + "' → 403 professor-not-assigned",
                        endpoint(8).request(), serviceWithCatalogRead(id), denied(403, "professor-not-assigned"))))
                .flatMap(c -> c));
        Stream<Case> principalRows = IntStream.of(11).mapToObj(row -> new Case(
                "#" + row + " · servicio MS sin X-User-Id usa el principal: pasa los chequeos",
                endpoint(row).request(), serviceWithCatalogRead(null), r -> {
                    assertThat(r.getStatusCode().value()).isNotEqualTo(400);
                    assertGotPast(r);
                }));
        Stream<Case> users = endpoints().stream().map(e -> new Case(
                "#" + e.row() + " " + e.route() + " · usuario sin X-User-Id → 401",
                e.request(), userHeaders("STUDENT, PROFESSOR, ADMIN", null), denied(401, "not-authenticated")));
        Stream<Case> internal = Stream.of(new Case("#16 · servicio MS sin el ámbito " + CATALOG_READ_SCOPE + " → 403",
                endpoint(16).request(), service("MS", CALLER_ID), denied(403, "access-denied")));
        return Stream.of(missing, blank, principalRows, users, internal).flatMap(c -> c)
                .map(c -> Arguments.of(c.name(), c));
    }

    // ------------------------------------------------------------------ group 4

    @ParameterizedTest(name = "{0}")
    @MethodSource("administrativeAccess")
    @DisplayName("Grupo 4: accesos administrativos de T05 #6807 y GESTOR pendiente de Q-024")
    void administrativeAccess(String name, Case scenario) {
        scenario.check().accept(send(scenario.request().get(), scenario.headers()));
    }

    Stream<Arguments> administrativeAccess() {
        Stream<Case> storefront = Stream.of(
                IntStream.of(2, 12, 13).mapToObj(row -> new Case(
                        "#" + row + " · servicio MS con X-User-Id de un alumno no inscripto → 200",
                        endpoint(row).request(), serviceWithCatalogRead(UNENROLLED), ok())),
                Stream.of(new Case("#12 · ADMIN no inscripto ve la vitrina → 200",
                        endpoint(12).request(), userHeaders("ADMIN", UNENROLLED), ok())),
                IntStream.of(34, 35).mapToObj(row -> new Case(
                        "#" + row + " · servicio MS con X-User-Id de un alumno no inscripto pasa el acceso",
                        endpoint(row).request(), serviceWithCatalogRead(UNENROLLED),
                        RoleEndpointMatrixAcceptanceTest::assertGotPast)),
                IntStream.of(34, 35).mapToObj(row -> new Case(
                        "#" + row + " · ADMIN no inscripto pasa el acceso",
                        endpoint(row).request(), userHeaders("ADMIN", UNENROLLED),
                        RoleEndpointMatrixAcceptanceTest::assertGotPast))).flatMap(c -> c);
        Stream<Case> service = Stream.of(new Case("#8 · servicio MS lee el resumen de vitrinas con el curso → 200",
                endpoint(8).request(), service("MS, " + CATALOG_READ_SCOPE, CALLER_ID), r -> {
                    assertThat(r.getStatusCode().value()).as("body %s", r.getBody()).isEqualTo(200);
                    assertThat(r.getBody()).contains(OPEN_COURSE);
                }));
        Stream<Case> administrative = Stream.concat(
                Stream.concat(
                        IntStream.of(4, 6, 7, 19, 20, 21, 22).mapToObj(row -> new Case(
                                "#" + row + " · ADMIN no asignado al curso pasa los chequeos",
                                endpoint(row).request(), userHeaders("ADMIN", UNASSIGNED),
                                RoleEndpointMatrixAcceptanceTest::assertGotPast)),
                        IntStream.rangeClosed(27, 33).mapToObj(row -> new Case(
                                "#" + row + " · ADMIN no asignado a un curso abierto llega al servicio de cofres",
                                unassignedProfessorRequest(row), userHeaders("ADMIN", UNASSIGNED),
                                RoleEndpointMatrixAcceptanceTest::assertReachedChestService))),
                IntStream.of(4, 6, 7, 19, 20, 21, 22, 27, 28, 29, 30, 31, 32, 33).mapToObj(row -> new Case(
                        "#" + row + " · GESTOR no asignado al curso → 403 professor-not-assigned" + MARK_Q024,
                        unassignedProfessorRequest(row), userHeaders("GESTOR", UNASSIGNED),
                        denied(403, "professor-not-assigned"))));
        Stream<Case> gestorListing = Stream.concat(
                Stream.of(new Case("#12 · GESTOR no inscripto no ve la vitrina → 403" + MARK_Q024,
                        endpoint(12).request(), userHeaders("GESTOR", UNENROLLED),
                        denied(403, "student-not-enrolled"))),
                IntStream.of(34, 35).mapToObj(row -> new Case(
                        "#" + row + " · GESTOR no inscripto no ve los cofres → 403" + MARK_Q024,
                        endpoint(row).request(), userHeaders("GESTOR", UNENROLLED),
                        denied(403, "student-not-enrolled"))));
        return Stream.of(storefront, service, administrative, gestorListing).flatMap(c -> c)
                .map(c -> Arguments.of(c.name(), c));
    }

    @Test
    @DisplayName("#7 · un usuario con X-User-Roles='MS' no pausa una oferta por la ruta de edición → 403")
    void userWithMsRole_cannotChangeOfferStatus() {
        Long offerId = persistActiveOffer(OPEN_COURSE);
        try {
            ResponseEntity<String> response = send(patchStatus("/api/market/courses/" + OPEN_COURSE
                            + "/catalog/manage/" + offerId),
                    userHeaders("MS", CALLER_ID));

            assertDenied(response, 403, "access-denied");
            assertThat(offerRepository.findById(offerId).orElseThrow().getActive()).isTrue();
        } finally {
            offerRepository.deleteById(offerId);
        }
    }

    // ------------------------------------------------------------------ group 5 (US-7373 T04)

    @ParameterizedTest(name = "{0}")
    @MethodSource("professorAccessScenarios")
    @DisplayName("Grupo 5 (US-7373 T04): acceso del profesor según membresía PROFESSOR_READ_ONLY y membresía GESTOR")
    void professorAccessScenarios(String name, Case scenario) {
        scenario.check().accept(send(scenario.request().get(), scenario.headers()));
    }

    Stream<Arguments> professorAccessScenarios() {
        String readOnlyId = CourseCohortClientStub.READ_ONLY_PROFESSOR_ID;
        String gestorMembershipId = TestUsers.id("usr-t04-gestor-membership");

        Stream<Case> readOnlyCases = Stream.concat(
                Stream.concat(
                        IntStream.of(2, 4, 9, 24).mapToObj(row -> new Case(
                                "#" + row + " · PROFESSOR_READ_ONLY lee la operación → 200",
                                unassignedProfessorRequest(row), userHeaders("PROFESSOR", readOnlyId), ok())),
                        Stream.of(new Case("#25 · PROFESSOR_READ_ONLY pasa el acceso y no halla la meta → 404",
                                unassignedProfessorRequest(25), userHeaders("PROFESSOR", readOnlyId),
                                denied(404, "goal-not-found")),
                                new Case("#26 · PROFESSOR_READ_ONLY pasa el acceso y no halla la meta → 404",
                                unassignedProfessorRequest(26), userHeaders("PROFESSOR", readOnlyId),
                                denied(404, "goal-not-found")))),
                Stream.concat(
                        Stream.of(new Case("#8 · PROFESSOR_READ_ONLY ve el curso en el resumen de catálogo → 200",
                                endpoint(8).request(), userHeaders("PROFESSOR", readOnlyId), r -> {
                                    assertThat(r.getStatusCode().value()).isEqualTo(200);
                                    assertThat(r.getBody()).contains(OPEN_COURSE);
                                })),
                        IntStream.of(6, 7, 19, 20, 21, 22).mapToObj(row -> new Case(
                                "#" + row + " · PROFESSOR_READ_ONLY no puede escribir → 403 professor-read-only",
                                unassignedProfessorRequest(row), userHeaders("PROFESSOR", readOnlyId),
                                denied(403, "professor-read-only")))
                )
        );

        Stream<Case> gestorMembershipCases = Stream.concat(
                IntStream.of(2, 4, 6, 7, 9, 19, 20, 21, 22).mapToObj(row -> new Case(
                        "#" + row + " · header PROFESSOR con membresía GESTOR en Cursos → 403 professor-not-assigned",
                        unassignedProfessorRequest(row), userHeaders("PROFESSOR", gestorMembershipId),
                        denied(403, "professor-not-assigned"))),
                Stream.of(new Case("#8 · header PROFESSOR con membresía GESTOR en Cursos → 200 sin el curso",
                        endpoint(8).request(), userHeaders("PROFESSOR", gestorMembershipId), r -> {
                            assertThat(r.getStatusCode().value()).isEqualTo(200);
                            assertThat(r.getBody()).doesNotContain(OPEN_COURSE);
                        }))
        );

        Stream<Case> chestCases = Stream.of(
                Stream.of(new Case("#32 · PROFESSOR_READ_ONLY lista los cofres → 200",
                                unassignedProfessorRequest(32), userHeaders("PROFESSOR", readOnlyId), ok()),
                        new Case("#33 · PROFESSOR_READ_ONLY pasa el acceso y no halla el cofre → 404",
                                unassignedProfessorRequest(33), userHeaders("PROFESSOR", readOnlyId),
                                denied(404, "chest-not-found"))),
                IntStream.of(27, 28, 29, 30, 31).mapToObj(row -> new Case(
                        "#" + row + " · PROFESSOR_READ_ONLY no puede escribir cofres → 403 professor-read-only",
                        unassignedProfessorRequest(row), userHeaders("PROFESSOR", readOnlyId),
                        denied(403, "professor-read-only"))),
                IntStream.rangeClosed(27, 33).mapToObj(row -> new Case(
                        "#" + row + " · header PROFESSOR con membresía GESTOR en Cursos → 403 professor-not-assigned",
                        unassignedProfessorRequest(row), userHeaders("PROFESSOR", gestorMembershipId),
                        denied(403, "professor-not-assigned"))))
                .flatMap(c -> c);

        return Stream.of(readOnlyCases, gestorMembershipCases, chestCases).flatMap(c -> c)
                .map(c -> Arguments.of(c.name(), c));
    }

    private Endpoint endpoint(int row) {
        return endpoints().stream().filter(e -> e.row() == row).findFirst().orElseThrow();
    }

    private Supplier<Request> unassignedProfessorRequest(int row) {
        return switch (row) {
            case 6 -> () -> new Request(HttpMethod.POST,
                    "/api/market/courses/" + OPEN_COURSE + "/catalog/manage", publishBody());
            case 7 -> () -> new Request(HttpMethod.PATCH,
                    "/api/market/courses/" + OPEN_COURSE + "/catalog/manage/" + openOfferId,
                    wire(CatalogOfferUpdateDto.builder().customName("Escudo T04 editado").build()));
            case 19 -> () -> new Request(HttpMethod.POST,
                    "/api/market/courses/" + OPEN_COURSE + "/goals", goalCreateBody());
            case 20 -> () -> new Request(HttpMethod.PATCH,
                    "/api/market/courses/" + OPEN_COURSE + "/goals/1",
                    wire(GoalUpdateRequestDto.builder().title("Meta editada").build()));
            case 21 -> () -> new Request(HttpMethod.POST,
                    "/api/market/courses/" + OPEN_COURSE + "/goals/1/publish", null);
            case 22 -> () -> new Request(HttpMethod.DELETE,
                    "/api/market/courses/" + OPEN_COURSE + "/goals/1", null);
            case 24 -> () -> get("/api/market/courses/" + OPEN_COURSE + "/goals");
            case 25 -> () -> get("/api/market/courses/" + OPEN_COURSE + "/goals/" + MISSING_GOAL_ID);
            case 26 -> () -> get("/api/market/courses/" + OPEN_COURSE + "/goals/" + MISSING_GOAL_ID
                    + "/contributors");
            case 27, 28, 29, 30, 31, 32, 33 -> () -> chestRequest(row, OPEN_COURSE);
            default -> endpoint(row).request();
        };
    }

    private static Consumer<ResponseEntity<String>> denied(int status, String type) {
        return r -> assertDenied(r, status, type);
    }

    private static Consumer<ResponseEntity<String>> ok() {
        return r -> assertThat(r.getStatusCode().value()).as("status (body %s)", r.getBody()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ tables

    /**
     * The 31 business endpoints with their allowed roles, written literally
     * (spec "Endpoint access per principal"); each request gets past every
     * access check for an allowed caller and then stops without changing data.
     */
    private List<Endpoint> endpoints() {
        Set<UserRole> staff = EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN, UserRole.GESTOR);
        Set<UserRole> buyers = EnumSet.of(UserRole.STUDENT, UserRole.ADMIN, UserRole.GESTOR, UserRole.MS);
        Set<UserRole> readers = EnumSet.of(UserRole.STUDENT, UserRole.PROFESSOR, UserRole.ADMIN);
        return List.of(
                new Endpoint(1, "GET /templates", staff, false,
                        () -> get("/api/market/templates")),
                new Endpoint(2, "GET /offers/{id}", EnumSet.allOf(UserRole.class), false,
                        () -> get("/api/market/offers/" + openOfferId)),
                new Endpoint(4, "GET /courses/{c}/catalog/manage", staff, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/catalog/manage")),
                new Endpoint(6, "POST /courses/{c}/catalog/manage", staff, false,
                        () -> new Request(HttpMethod.POST,
                                "/api/market/courses/" + CLOSED_COURSE + "/catalog/manage", publishBody())),
                new Endpoint(7, "PATCH /courses/{c}/catalog/manage/{id}", staff, false,
                        () -> new Request(HttpMethod.PATCH,
                                "/api/market/courses/" + CLOSED_COURSE + "/catalog/manage/" + closedOfferId,
                                wire(CatalogOfferUpdateDto.builder().customName("Escudo T04 editado").build()))),
                new Endpoint(8, "GET /courses/catalog/summary",
                        EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN, UserRole.GESTOR, UserRole.MS), false,
                        () -> get("/api/market/courses/catalog/summary?courseIds=" + OPEN_COURSE)),
                new Endpoint(9, "GET /courses/{c}/sales/summary", staff, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/sales/summary")),
                new Endpoint(10, "POST /courses/{c}/orders", buyers, false,
                        () -> purchase(CLOSED_COURSE, closedOfferId)),
                new Endpoint(11, "GET /orders/stream/{id}", buyers, false,
                        () -> get("/api/market/orders/stream/" + MISSING_ORDER_ID)),
                new Endpoint(12, "GET /courses/{c}/catalog", buyers, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/catalog")),
                new Endpoint(13, "GET /courses/{c}/catalog/{id}", buyers, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/catalog/" + openOfferId)),
                new Endpoint(14, "GET /orders", EnumSet.of(UserRole.STUDENT), false,
                        () -> get("/api/market/orders?courseId=" + OPEN_COURSE)),
                new Endpoint(15, "GET /orders/{id}", EnumSet.of(UserRole.STUDENT), false,
                        () -> get("/api/market/orders/" + MISSING_ORDER_ID)),
                new Endpoint(16, "GET /internal", EnumSet.of(UserRole.MS), true,
                        () -> get("/api/market/internal")),
                new Endpoint(18, "POST /orders/{id}/cancel", EnumSet.of(UserRole.STUDENT), false,
                        () -> new Request(HttpMethod.POST, "/api/market/orders/" + MISSING_ORDER_ID + "/cancel", null)),
                new Endpoint(19, "POST /courses/{c}/goals", staff, false,
                        () -> new Request(HttpMethod.POST,
                                "/api/market/courses/" + CLOSED_COURSE + "/goals", goalCreateBody())),
                new Endpoint(20, "PATCH /courses/{c}/goals/{id}", staff, false,
                        () -> new Request(HttpMethod.PATCH,
                                "/api/market/courses/" + CLOSED_COURSE + "/goals/1",
                                wire(GoalUpdateRequestDto.builder().title("Meta editada").build()))),
                new Endpoint(21, "POST /courses/{c}/goals/{id}/publish", staff, false,
                        () -> new Request(HttpMethod.POST,
                                "/api/market/courses/" + CLOSED_COURSE + "/goals/1/publish", null)),
                new Endpoint(22, "DELETE /courses/{c}/goals/{id}", staff, false,
                        () -> new Request(HttpMethod.DELETE,
                                "/api/market/courses/" + CLOSED_COURSE + "/goals/1", null)),
                new Endpoint(23, "POST /courses/{c}/goals/{id}/contributions", EnumSet.of(UserRole.STUDENT), false,
                        () -> contribution(CLOSED_COURSE)),
                new Endpoint(24, "GET /courses/{c}/goals", readers, false,
                        () -> get("/api/market/courses/" + CLOSED_COURSE + "/goals")),
                new Endpoint(25, "GET /courses/{c}/goals/{id}", readers, false,
                        () -> get("/api/market/courses/" + CLOSED_COURSE + "/goals/1")),
                new Endpoint(26, "GET /courses/{c}/goals/{id}/contributors",
                        EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN), false,
                        () -> get("/api/market/courses/" + CLOSED_COURSE + "/goals/1/contributors")),
                new Endpoint(27, "POST /courses/{c}/chests", staff, false, () -> chestRequest(27, CLOSED_COURSE)),
                new Endpoint(28, "PUT /courses/{c}/chests/{id}", staff, false, () -> chestRequest(28, CLOSED_COURSE)),
                new Endpoint(29, "POST /courses/{c}/chests/{id}/publish", staff, false,
                        () -> chestRequest(29, CLOSED_COURSE)),
                new Endpoint(30, "POST /courses/{c}/chests/{id}/deactivate", staff, false,
                        () -> chestRequest(30, CLOSED_COURSE)),
                new Endpoint(31, "DELETE /courses/{c}/chests/{id}", staff, false,
                        () -> chestRequest(31, CLOSED_COURSE)),
                new Endpoint(32, "GET /courses/{c}/chests", staff, false, () -> chestRequest(32, CLOSED_COURSE)),
                new Endpoint(33, "GET /courses/{c}/chests/{id}", staff, false,
                        () -> chestRequest(33, CLOSED_COURSE)),
                new Endpoint(34, "GET /courses/{c}/catalog/chests", buyers, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/catalog/chests")),
                new Endpoint(35, "GET /courses/{c}/catalog/chests/{id}", buyers, false,
                        () -> get("/api/market/courses/" + OPEN_COURSE + "/catalog/chests/" + MISSING_CHEST_ID)),
                new Endpoint(36, "POST /courses/{c}/catalog/chests/{id}/orders", buyers, false,
                        () -> chestPurchase(CLOSED_COURSE)));
    }

    /**
     * Request of a chest row (US-12002 T07). The chest id never exists and the
     * body names a missing offer: on the archived course every allowed caller
     * stops at the market check; on the open course an allowed caller reaches
     * the service, which answers 400 or 404 and writes nothing.
     *
     * @param row chest row, 27 to 33
     * @param courseId course of the request
     * @return the request
     */
    private static Request chestRequest(int row, String courseId) {
        String chests = "/api/market/courses/" + courseId + "/chests";
        String chest = chests + "/" + MISSING_CHEST_ID;
        String body = "{\"name\": \"Cofre T07 matriz\", \"coin_price\": 100, \"version\": 0, "
                + "\"prizes\": [{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + Long.MAX_VALUE + "}]}";
        return switch (row) {
            case 27 -> new Request(HttpMethod.POST, chests, body);
            case 28 -> new Request(HttpMethod.PUT, chest, body);
            case 29 -> new Request(HttpMethod.POST, chest + "/publish", null);
            case 30 -> new Request(HttpMethod.POST, chest + "/deactivate", null);
            case 31 -> new Request(HttpMethod.DELETE, chest, null);
            case 32 -> get(chests);
            case 33 -> get(chest);
            default -> throw new IllegalArgumentException("not a chest row: " + row);
        };
    }

    /**
     * The kinds of caller of the spec; every authenticated one sends
     * {@link #CALLER_ID} as {@code X-User-Id}.
     */
    private static List<Principal> principals() {
        return List.of(
                new Principal("anónimo", h -> { }, Set.of(), false, false, ""),
                user("STUDENT", EnumSet.of(UserRole.STUDENT), ""),
                user("PROFESSOR", EnumSet.of(UserRole.PROFESSOR), ""),
                user("ROLE_PROFESSOR", EnumSet.of(UserRole.PROFESSOR), ""),
                user("ADMIN", EnumSet.of(UserRole.ADMIN), ""),
                user("GESTOR", EnumSet.of(UserRole.GESTOR), MARK_Q024),
                user("MS", Set.of(), ""),
                user("ROLE_MS", Set.of(), ""),
                user(null, Set.of(), ""),
                user("", Set.of(), ""),
                user("   ", Set.of(), ""),
                user("NOT_ADMIN", Set.of(), ""),
                user("SYSTEMS", Set.of(), ""),
                user("ADMINISTRATIVE", Set.of(), ""),
                user("GESTORA", Set.of(), ""),
                user("PROFESSORS", Set.of(), ""),
                user("STUDENTX", Set.of(), ""),
                new Principal("servicio MS", service("MS, " + CATALOG_READ_SCOPE, CALLER_ID),
                        EnumSet.of(UserRole.MS), true, true, ""),
                new Principal("servicio ROLE_ADMIN", service("ROLE_ADMIN", CALLER_ID), Set.of(), true, false, ""));
    }

    private static Principal user(String roles, Set<UserRole> held, String mark) {
        String name = roles == null ? "usuario sin X-User-Roles" : "usuario X-User-Roles='" + roles + "'";
        String userId = held.contains(UserRole.PROFESSOR) ? PROFESSOR_CALLER_ID : CALLER_ID;
        return new Principal(name, userHeaders(roles, userId), held, true, false, mark);
    }

    // ------------------------------------------------------------------ requests

    private static Consumer<HttpHeaders> userHeaders(String roles, String userId) {
        return h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            if (userId != null) {
                h.set(IdentityHeaders.USER_ID, userId);
                h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            }
            if (roles != null) {
                h.set(IdentityHeaders.USER_ROLES, roles);
            }
        };
    }

    private static Consumer<HttpHeaders> service(String scopes, String userId) {
        return h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
            h.set(IdentityHeaders.SERVICE_ID, SERVICE_ID);
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            h.set(IdentityHeaders.SERVICE_SCOPES, scopes);
            if (userId != null) {
                h.set(IdentityHeaders.USER_ID, userId);
                h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            }
        };
    }

    private static Consumer<HttpHeaders> serviceWithCatalogRead(String userId) {
        return service("MS, " + CATALOG_READ_SCOPE, userId);
    }

    private static Request get(String uri) {
        return new Request(HttpMethod.GET, uri, null);
    }

    private static Request patchStatus(String uri) {
        return new Request(HttpMethod.PATCH, uri, wire(Map.of("active", false)));
    }

    /**
     * Chest purchase row (US-12004 T04): the chest never exists, so an allowed
     * caller stops at the market or enrollment check, or at a 404.
     *
     * @param courseId course of the request
     * @return the request
     */
    private static Request chestPurchase(String courseId) {
        return new Request(HttpMethod.POST, "/api/market/courses/" + courseId + "/catalog/chests/" + MISSING_CHEST_ID
                + "/orders", "{\"idempotency_key\": \"idemp-t04-chest-" + UUID.randomUUID() + "\"}");
    }

    private static Request purchase(String courseId, Long offerId) {
        return new Request(HttpMethod.POST, "/api/market/courses/" + courseId + "/orders",
                wire(PurchaseOrderRequestDto.builder()
                        .offerId(offerId)
                        .idempotencyKey("idemp-t04-" + UUID.randomUUID())
                        .build()));
    }

    private static String publishBody() {
        return wire(CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T04 matriz")
                .coinPrice(250)
                .totalStock(10)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build());
    }

    private static Request contribution(String courseId) {
        return new Request(HttpMethod.POST, "/api/market/courses/" + courseId + "/goals/1/contributions",
                wire(new GoalContributionRequestDto(new BigDecimal("100"), "idemp-t05-" + UUID.randomUUID())));
    }

    private static String goalCreateBody() {
        return wire(GoalCreateRequestDto.builder()
                .title("Meta T05 matriz")
                .targetAmount(new BigDecimal("1000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(new GoalExternalBenefitDto("Beneficio", "Desc", null))
                .closesAt(LocalDateTime.now().plusDays(10))
                .build());
    }

    private static String wire(Object body) {
        try {
            return RestWire.requestMapper().writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseEntity<String> send(Request request, Consumer<HttpHeaders> headers) {
        RestClient.RequestBodySpec spec = client.method(request.method()).uri(request.uri()).headers(headers);
        if (request.body() != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(request.body());
        }
        return spec.retrieve().onStatus(status -> true, (req, res) -> { }).toEntity(String.class);
    }

    // ------------------------------------------------------------------ assertions

    private static void assertGotPast(ResponseEntity<String> response) {
        int status = response.getStatusCode().value();
        assertThat(status).as("status (body %s)", response.getBody()).isNotEqualTo(401).isLessThan(500);
        if (status == 403) {
            assertThat(problemType(response)).as("403 must not come from an access rule")
                    .isNotIn(ACCESS_DENIAL_TYPES);
        }
    }

    /**
     * An ADMIN on the open course gets past the chest access gate: the service
     * answers the listing, a 400 for the missing offer or a 404 for the missing
     * chest, never a 403.
     *
     * @param response answer of a chest row on the open course
     */
    private static void assertReachedChestService(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as("status (body %s)", response.getBody()).isIn(200, 400, 404);
        if (response.getStatusCode().value() != 200) {
            assertThat(problemType(response)).isIn("chest-invalid-parameters", "chest-not-found");
        }
    }

    private static void assertDenied(ResponseEntity<String> response, int status, String type) {
        assertThat(response.getStatusCode().value()).as("status (body %s)", response.getBody()).isEqualTo(status);
        assertThat(problemType(response)).isEqualTo(type);
    }

    private static String problemType(ResponseEntity<String> response) {
        try {
            String type = JSON.readTree(response.getBody()).path("type").asText();
            return type.substring(type.lastIndexOf('/') + 1);
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            return "";
        }
    }

    // ------------------------------------------------------------------ fixtures

    private Long persistActiveOffer(String courseId) {
        return offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("TPL_T04_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T04 matriz")
                .coinPrice(100)
                .active(true)
                .deleted(false)
                .build()).getId();
    }

    private List<Long> offersOf(String courseId) {
        return offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, courseId).stream()
                // The catalog reads of the matrix create the robot skin offers of the course; they are system-made.
                .filter(offer -> offer.getItemType() != ItemType.ROBOT_SKIN)
                .map(CourseCatalogOfferEntity::getId).toList();
    }

    private List<Long> ordersOf(String courseId) {
        return orderRepository.findAll().stream()
                .filter(o -> courseId.equals(o.getCourseId())).map(OrderEntity::getId).toList();
    }

    private record Request(HttpMethod method, String uri, String body) {
    }

    private record Endpoint(int row, String route, Set<UserRole> allowed, boolean needsScope,
                            Supplier<Request> request) {
        @Override
        public String toString() {
            return "#" + row;
        }
    }

    private record Case(String name, Supplier<Request> request, Consumer<HttpHeaders> headers,
                        Consumer<ResponseEntity<String>> check) {
        @Override
        public String toString() {
            return name;
        }
    }

    private record Principal(String name, Consumer<HttpHeaders> headers, Set<UserRole> roles,
                             boolean authenticated, boolean hasScope, String mark) {
        @Override
        public String toString() {
            return name;
        }
    }
}
