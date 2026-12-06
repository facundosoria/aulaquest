package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.controllers.PurchaseOrderController;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.OrderStatusEventMapper;
import ar.edu.utn.frc.tup.p4.mappers.PurchaseOrderMapper;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OfferStockService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.CourseMarketAvailabilityServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.CourseMembershipServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRejectionMessageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseIdempotencyServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseOrderServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseValidationServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.RequestFingerprintServiceImpl;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance test suite for User Story US-1036 (Task #1042 - T04), extended by
 * US-138 T02 (#977) to assert enrollment still runs before any offer lookup
 * or order persistence (AD4), now that {@link PurchaseOrderController}
 * delegates to {@link PurchaseOrderServiceImpl}, and by US-7369 T03 (#7372):
 * only a {@code STUDENT} membership with {@code can_read} may buy, and every
 * rejection happens before the offer lookup and the transaction.
 *
 * <p>Validates the 3 acceptance criteria and BDD scenarios:
 * <ul>
 *     <li>Escenario 1 (CA1): Alumno matriculado compra normalmente (202 Accepted).</li>
 *     <li>Escenario 2 (CA2): Alumno no matriculado intenta comprar (403 Forbidden).</li>
 *     <li>Escenario 3 (CA3): Cursos no responde o da timeout (503 Service Unavailable).</li>
 *     <li>US-7369 T03: role null (no miembro o PENDING), STUDENT sin can_read,
 *     GESTOR o profesor (403), y X-User-Id vacío sin consultar a Cursos.</li>
 * </ul>
 * </p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("US-1036 (T04) + US-138 T02 (#977) + US-7369 T03: Matrícula antes de resolver oferta/persistir la orden")
class PurchaseEnrollmentAcceptanceTest {

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private CourseCohortClient courseCohortClient;
    private PurchaseValidationServiceImpl purchaseValidationService;
    private PurchaseOrderServiceImpl purchaseOrderService;
    private PurchaseOrderController purchaseOrderController;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private OrderHoldService orderHoldService;

    @Mock
    private OrderStatusEventMapper eventMapper;

    @Mock
    private OfferStockService offerStockService;

    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";
    private static final String VALID_COURSE_ID = "COURSE_PROG4_2026";
    private static final String ENROLLED_STUDENT_ID = "usr-student-001";
    private static final Long DEFAULT_OFFER_ID = 1L;

    @BeforeEach
    void setUp() {
        courseCohortClient = Mockito.mock(CourseCohortClient.class);
        CourseCohortClientStub.install(courseCohortClient);
        purchaseValidationService = new PurchaseValidationServiceImpl(
                new CourseMembershipServiceImpl(courseCohortClient),
                new MockAccountingEquipSummaryClient(), Mockito.mock(GatewayCourseLifeParametersClient.class),
                new OrderRejectionMessageServiceImpl(), orderRepository,
                new CourseMarketAvailabilityServiceImpl(courseCohortClient));
        PurchaseOrderMapper mapper = new PurchaseOrderMapper("/api/market");
        PurchaseIdempotencyServiceImpl purchaseIdempotencyService =
                new PurchaseIdempotencyServiceImpl(orderRepository, new RequestFingerprintServiceImpl());
        purchaseOrderService = new PurchaseOrderServiceImpl(
                purchaseValidationService, offerRepository, orderRepository, mapper,
                new TransactionTemplate(transactionManager),
                Clock.systemDefaultZone(),
                purchaseIdempotencyService,
                orderHoldService, eventMapper, offerStockService, new TtlBoostPolicy(false),
                new CohortCutoffResolver(courseCohortClient, Clock.systemDefaultZone()),
                new StudentOrderAccessGate(new CourseMarketAvailabilityServiceImpl(courseCohortClient),
                        new CourseMembershipServiceImpl(courseCohortClient)),
                Mockito.mock(ar.edu.utn.frc.tup.p4.services.AiCreditOrderService.class),
                Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects.class),
                Mockito.mock(ar.edu.utn.frc.tup.p4.services.RobotSkinService.class),
                Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.RobotSkinOfferSeeder.class));
        purchaseOrderController = new PurchaseOrderController(purchaseOrderService);

        this.mockMvc = MockMvcBuilders.standaloneSetup(purchaseOrderController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    private CourseCatalogOfferEntity activeInStockOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(DEFAULT_OFFER_ID)
                .courseId(VALID_COURSE_ID)
                .active(true)
                .deleted(false)
                .coinPrice(350)
                .availableStock(5)
                .build();
    }

    // =========================================================================
    // Escenario 1: Alumno matriculado compra normalmente (CA1)
    // =========================================================================

    @Test
    @DisplayName("CA1 - Dado un alumno matriculado y una oferta válida, la orden es aceptada (HTTP 202) y persistida")
    void shouldAcceptOrderWhenStudentIsEnrolledInCourse() throws Exception {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, DEFAULT_OFFER_ID, VALID_COURSE_ID))
                .thenReturn(Optional.of(activeInStockOffer()));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity toSave = invocation.getArgument(0);
            toSave.setId(1L);
            return toSave;
        });

        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-001")
                .build();

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, ENROLLED_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.course_id").value(VALID_COURSE_ID))
                .andExpect(jsonPath("$.offer_id").value(DEFAULT_OFFER_ID))
                .andExpect(jsonPath("$.order_id").value(startsWith("1")))
                .andExpect(jsonPath("$.sse_stream_url").isNotEmpty());
    }

    @Test
    @DisplayName("CA1 - Validación directa a nivel de servicio para alumno matriculado")
    void shouldPassValidationDirectlyWhenStudentIsEnrolled() {
        assertDoesNotThrow(() ->
                purchaseValidationService.validateStudentCanPurchase(VALID_COURSE_ID, ENROLLED_STUDENT_ID)
        );
    }

    // =========================================================================
    // Escenario 2: Alumno no matriculado intenta comprar (CA2)
    // =========================================================================

    @Test
    @DisplayName("CA2 - Dado un alumno no matriculado, la compra se rechaza con 403 y Problem Details, "
            + "SIN consultar el repositorio de ofertas ni el de órdenes (AD4)")
    void shouldRejectPurchaseWith403ForbiddenWhenStudentIsNotEnrolled() throws Exception {
        String unenrolledStudent = CourseCohortClientStub.UNENROLLED_STUDENT_ID;
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-002")
                .build();

        String expectedDetail = String.format("El alumno con id '%s' no está matriculado en el curso '%s'.",
                unenrolledStudent, VALID_COURSE_ID);

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, unenrolledStudent)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(expectedDetail))
                .andExpect(jsonPath("$.message").value(expectedDetail));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("CA2 - Dado un curso donde el alumno no cursa (COURSE_UNENROLLED), se rechaza con 403 sin tocar ofertas/órdenes")
    void shouldRejectPurchaseWith403ForbiddenWhenCourseIsUnenrolled() throws Exception {
        String unenrolledCourse = CourseCohortClientStub.UNENROLLED_COURSE_ID;
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-003")
                .build();

        mockMvc.perform(post(ORDERS_URL, unenrolledCourse)
                        .header(IdentityHeaders.USER_ID, ENROLLED_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("US-1038 - Dado un alumno que se dio de baja en Cursos, la compra se rechaza con 403 "
            + "sin leer ofertas ni guardar ni borrar órdenes "
            + "(el historial lo prueba StudentUnenrollmentAcceptanceTest)")
    void shouldRejectPurchaseWith403WhenStudentWithdrewFromCourse() throws Exception {
        // Cursos answers a withdrawn student with the active cohort and no role.
        doReturn(new CohortMembership(CohortStatus.ACTIVE, null, false, false)).when(courseCohortClient)
                .findMembership(VALID_COURSE_ID, ENROLLED_STUDENT_ID);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-withdrawn")
                .build();

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, ENROLLED_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
        verify(orderRepository, never()).delete(any());
    }

    @Test
    @DisplayName("CA2 - Validación directa a nivel de servicio lanza StudentNotEnrolledException")
    void shouldThrowStudentNotEnrolledExceptionDirectly() {
        StudentNotEnrolledException ex = assertThrows(
                StudentNotEnrolledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(
                        VALID_COURSE_ID, CourseCohortClientStub.UNENROLLED_STUDENT_ID)
        );

        assertNotNull(ex.getMessage());
        String expectedMessage = String.format("El alumno con id '%s' no está matriculado en el curso '%s'.",
                CourseCohortClientStub.UNENROLLED_STUDENT_ID, VALID_COURSE_ID);
        assertEquals(expectedMessage, ex.getMessage());
    }

    // =========================================================================
    // Escenario 3: Cursos no responde o da timeout (CA3)
    // =========================================================================

    @Test
    @DisplayName("CA3 - Dado timeout en consulta de alumno (student-timeout), responde 503 sin tocar ofertas/órdenes")
    void shouldRejectPurchaseWith503ServiceUnavailableWhenStudentTimesOut() throws Exception {
        String timeoutStudent = CourseCohortClientStub.TIMEOUT_STUDENT_ID;
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-004")
                .build();

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, timeoutStudent)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-service-unavailable"))
                .andExpect(jsonPath("$.title").value("Service Unavailable"))
                .andExpect(jsonPath("$.detail").value(CourseServiceUnavailableException.DEFAULT_MESSAGE))
                .andExpect(jsonPath("$.message").value(CourseServiceUnavailableException.DEFAULT_MESSAGE));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("CA3 - Dado timeout en consulta por curso (COURSE_TIMEOUT), responde 503 sin tocar ofertas/órdenes")
    void shouldRejectPurchaseWith503ServiceUnavailableWhenCourseTimesOut() throws Exception {
        String timeoutCourse = CourseCohortClientStub.TIMEOUT_COURSE_ID;
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-req-005")
                .build();

        mockMvc.perform(post(ORDERS_URL, timeoutCourse)
                        .header(IdentityHeaders.USER_ID, ENROLLED_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-service-unavailable"))
                .andExpect(jsonPath("$.detail").value(CourseServiceUnavailableException.DEFAULT_MESSAGE));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("CA3 - Validación directa a nivel de servicio lanza CourseServiceUnavailableException")
    void shouldThrowCourseServiceUnavailableExceptionDirectly() {
        CourseServiceUnavailableException ex = assertThrows(
                CourseServiceUnavailableException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(
                        VALID_COURSE_ID, CourseCohortClientStub.TIMEOUT_STUDENT_ID)
        );

        assertEquals(CourseServiceUnavailableException.DEFAULT_MESSAGE, ex.getMessage());
    }

    // =========================================================================
    // US-7369 T03: solo una membresía STUDENT con can_read puede comprar
    // =========================================================================

    static Stream<Arguments> rejectedMemberships() {
        return Stream.of(
                Arguments.of("no miembro o inscripción PENDING (role null)", null, false, false),
                Arguments.of("STUDENT sin can_read", MembershipRole.STUDENT, false, false),
                Arguments.of("GESTOR", MembershipRole.GESTOR, true, true),
                Arguments.of("PROFESSOR en una ruta de alumno", MembershipRole.PROFESSOR, true, true),
                Arguments.of("PROFESSOR_READ_ONLY en una ruta de alumno", MembershipRole.PROFESSOR_READ_ONLY,
                        true, false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedMemberships")
    @DisplayName("US-7369 T03 - Una membresía que no es STUDENT con can_read se rechaza con 403, sin tocar "
            + "ofertas, órdenes ni la transacción")
    void shouldRejectPurchaseWith403WhenMembershipIsNotReadableStudent(String label, MembershipRole role,
                                                                       boolean canRead, Boolean canWrite)
            throws Exception {
        String userId = "usr-7369-rejected";
        doReturn(new CohortMembership(CohortStatus.ACTIVE, role, canRead, canWrite)).when(courseCohortClient)
                .findMembership(VALID_COURSE_ID, userId);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-7369-rejected")
                .build();

        String expectedDetail = String.format("El alumno con id '%s' no está matriculado en el curso '%s'.",
                userId, VALID_COURSE_ID);

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, userId)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"))
                .andExpect(jsonPath("$.detail").value(expectedDetail));

        verifyNoInteractions(offerRepository, transactionManager);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("US-7369 T03 - Validación directa: un STUDENT sin can_read lanza StudentNotEnrolledException")
    void shouldThrowStudentNotEnrolledExceptionWhenStudentCannotRead() {
        String userId = "usr-student-7369-no-read";
        doReturn(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, false, false))
                .when(courseCohortClient).findMembership(VALID_COURSE_ID, userId);

        assertThrows(StudentNotEnrolledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(VALID_COURSE_ID, userId));
    }

    @ParameterizedTest(name = "X-User-Id = \"{0}\"")
    @ValueSource(strings = {"", "  "})
    @DisplayName("US-7369 T03 - Un X-User-Id vacío se rechaza con 403 antes de consultar a Cursos")
    void shouldRejectBlankUserIdWithoutCallingCourses(String blankUserId) throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-7369-blank")
                .build();

        mockMvc.perform(post(ORDERS_URL, VALID_COURSE_ID)
                        .header(IdentityHeaders.USER_ID, blankUserId)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"));

        verify(courseCohortClient, never()).findMembership(any(), any());
        verifyNoInteractions(offerRepository, transactionManager);
        verify(orderRepository, never()).save(any());
    }

    // =========================================================================
    // Pruebas parametrizadas de matriz de combinaciones (Data-Driven)
    // =========================================================================

    @ParameterizedTest(name = "Curso: {0}, Alumno: {1} -> HTTP esperado: {2}")
    @CsvSource({
            "COURSE_PROG4_2026, usr-student-001, 202",
            "COURSE_PROG4_2026, student-42, 202",
            "COURSE_PROG4_2026, student-not-enrolled, 403",
            "COURSE_PROG4_2026, gestor-7369, 403",
            "COURSE_PROG4_2026, prof-7369, 403",
            "COURSE_PROG4_2026, prof-read-only, 403",
            "COURSE_UNENROLLED, usr-student-001, 403",
            "COURSE_PROG4_2026, student-timeout, 503",
            "COURSE_TIMEOUT, usr-student-001, 503"
    })
    @DisplayName("Matriz de combinaciones - Verifica el código HTTP de respuesta para cada caso")
    void shouldReturnExpectedHttpStatusForCombinations(String courseId, String studentId, int expectedStatus)
            throws Exception {
        if (expectedStatus == 202) {
            when(offerRepository.findForUpdate(TestOrganizations.ORG_A, DEFAULT_OFFER_ID, courseId))
                    .thenReturn(Optional.of(activeInStockOffer()));
            when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> {
                OrderEntity toSave = invocation.getArgument(0);
                toSave.setId(2L);
                return toSave;
            });
        }

        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(DEFAULT_OFFER_ID)
                .idempotencyKey("idemp-matrix")
                .build();

        mockMvc.perform(post(ORDERS_URL, courseId)
                        .header(IdentityHeaders.USER_ID, TestUsers.id(studentId))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().is(expectedStatus));
    }
}
