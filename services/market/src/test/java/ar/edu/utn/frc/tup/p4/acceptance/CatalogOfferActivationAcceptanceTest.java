package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance test suite for User Story US-96 (Task #967 - T04):
 * "G11 - US-96 - T04 - Pruebas de desactivación, compra rechazada y reactivación".
 *
 * <p>Validates the 3 acceptance criteria and BDD scenarios defined in US-96:
 * <ul>
 *     <li><b>CA1 / Escenario 1:</b> El PROFESOR desactiva una oferta activa y deja de
 *         mostrarse en la vitrina del alumno (HTTP 200 sin la oferta) y su detalle devuelve
 *         HTTP 404 {@code offer-not-available}.</li>
 *     <li><b>CA2 / Escenario 2:</b> Un ALUMNO con la vitrina abierta antes de la desactivación
 *         intenta comprar esa oferta y el sistema rechaza la compra con HTTP 409 Conflict
 *         ({@code catalog-offer-inactive}), sin persistir orden de compra.</li>
 *     <li><b>CA3 / Escenario 3:</b> El PROFESOR vuelve a activar la oferta desactivada y
 *         vuelve a aparecer en la vitrina con su configuración original intacta, y la compra
 *         posterior por parte del alumno resulta exitosa (HTTP 202 Accepted).</li>
 * </ul>
 * </p>
 *
 * <p>Additionally verifies security rules (student/unassigned professor authorization) and
 * logical deletion audit preservation (RF-NFR-01: baja lógica sin borrado físico).</p>
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-96 (T04): Pruebas de aceptación - desactivación, compra rechazada y reactivación")
class CatalogOfferActivationAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = TestUsers.id("201");
    private static final String STUDENT_ID = TestUsers.id("usr-student-001");
    private static final String ERRORS_BASE = "https://tpi.utn.frc/errors/";

    private static final String MANAGE_EDIT_URL = "/api/market/courses/{courseId}/catalog/manage/{itemId}";
    private static final String MANAGE_LIST_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final String STOREFRONT_LIST_URL = "/api/market/courses/{courseId}/catalog";
    private static final String STOREFRONT_DETAIL_URL = "/api/market/courses/{courseId}/catalog/{itemId}";
    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    // =========================================================================
    // Escenario 1 (CA1): Desactivación de oferta y desaparición de vitrina
    // =========================================================================

    @Test
    @DisplayName("CA1 - Escenario 1: Dado una oferta activa en el curso del profesor, cuando la desactiva, "
            + "entonces deja de mostrarse en la vitrina del alumno y su detalle devuelve 404 offer-not-available")
    void professorDeactivatesOfferShouldHideItFromStudentStorefront() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Protector CA1", 250);
        Long offerId = offer.getId();

        // 1. Verificar que inicialmente la oferta se encuentra visible en la vitrina del alumno
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(offerId.intValue())));

        // 2. El docente asignado desactiva la oferta
        CatalogOfferUpdateDto deactivateDto = CatalogOfferUpdateDto.builder()
                .active(false)
                .build();

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(deactivateDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(offerId.intValue())))
                .andExpect(jsonPath("$.active", is(false)))
                .andExpect(jsonPath("$.status", is("INACTIVE")));

        // 3. Verificar persistencia de baja lógica (active = false, deleted = false)
        CourseCatalogOfferEntity updated = offerRepository.findById(offerId).orElseThrow();
        assertThat(updated.getActive()).isFalse();
        assertThat(updated.getDeleted()).isFalse();

        // 4. El alumno consulta la vitrina del curso: la oferta desactivada ya NO aparece
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem(offerId.intValue()))));

        // 5. El alumno intenta consultar el detalle individual directo: HTTP 404 offer-not-available
        mockMvc.perform(get(STOREFRONT_DETAIL_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "offer-not-available")))
                .andExpect(jsonPath("$.status", is(404)));

        // 6. En la vista de gestión del docente, la oferta desactivada SIGUE figurando (baja lógica visible)
        mockMvc.perform(get(MANAGE_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + offerId + ")].active").value(false))
                .andExpect(jsonPath("$[?(@.id == " + offerId + ")].status").value("INACTIVE"));
    }

    // =========================================================================
    // Escenario 2 (CA2): Compra rechazada de oferta desactivada
    // =========================================================================

    @Test
    @DisplayName("CA2 - Escenario 2: Dado un alumno con la vitrina abierta antes de la desactivación, "
            + "cuando intenta comprar esa oferta, entonces el sistema rechaza la compra con 409 Conflict")
    void purchaseAttemptOnDeactivatedOfferShouldBeRejectedWith409Conflict() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Desactivado CA2", 300);
        Long offerId = offer.getId();

        // El docente desactiva la oferta
        CatalogOfferUpdateDto deactivateRequest = CatalogOfferUpdateDto.builder()
                .active(false)
                .build();

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(deactivateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        // El alumno intenta comprar la oferta desactivada que tenía previamente en pantalla
        String idempotencyKey = UUID.randomUUID().toString();
        PurchaseOrderRequestDto purchaseRequest = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey(idempotencyKey)
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(purchaseRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "catalog-offer-inactive")))
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.title", is("Conflict")));

        // Verificar que no se persistió ninguna orden con esa clave de idempotencia
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, idempotencyKey)).isEmpty();
    }

    // =========================================================================
    // Escenario 3 (CA3): Reactivación de oferta y compra exitosa
    // =========================================================================

    @Test
    @DisplayName("CA3 - Escenario 3: Dada una oferta desactivada, cuando el profesor la activa de nuevo, "
            + "entonces vuelve a aparecer en la vitrina con su configuración original y permite la compra (202 Accepted)")
    void professorReactivatesOfferShouldMakeItAvailableAndPurchasable() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Reactivable CA3", 400);
        Long offerId = offer.getId();

        // 1. Desactivar oferta inicialmente
        CatalogOfferUpdateDto deactivateDto = CatalogOfferUpdateDto.builder().active(false).build();
        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(deactivateDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        // 2. Reactivar la oferta con active = true
        CatalogOfferUpdateDto reactivateDto = CatalogOfferUpdateDto.builder().active(true).build();
        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reactivateDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(offerId.intValue())))
                .andExpect(jsonPath("$.active", is(true)))
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.coin_price", is(400)))
                .andExpect(jsonPath("$.name", is("Escudo Reactivable CA3")))
                .andExpect(jsonPath("$.configuration.charges", is(3)));

        // 3. Verificar que la configuración original persiste intacta en la base de datos
        CourseCatalogOfferEntity reactivated = offerRepository.findById(offerId).orElseThrow();
        assertThat(reactivated.getActive()).isTrue();
        assertThat(reactivated.getCustomName()).isEqualTo("Escudo Reactivable CA3");
        assertThat(reactivated.getCoinPrice()).isEqualTo(400);
        assertThat(reactivated.getCharges()).isEqualTo(3);
        assertThat(reactivated.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);

        // 4. Comprobar que reaparece en la vitrina del alumno
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(offerId.intValue())));

        // 5. Comprobar que el detalle individual vuelve a ser accesible con HTTP 200 OK
        mockMvc.perform(get(STOREFRONT_DETAIL_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(offerId.intValue())))
                .andExpect(jsonPath("$.name", is("Escudo Reactivable CA3")))
                .andExpect(jsonPath("$.coin_price", is(400)));

        // 6. El alumno compra la oferta reactivada: la orden se acepta exitosamente con 202 Accepted
        String idempotencyKey = UUID.randomUUID().toString();
        PurchaseOrderRequestDto purchaseRequest = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey(idempotencyKey)
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(purchaseRequest)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("PROCESSING")))
                .andExpect(jsonPath("$.offer_id", is(offerId.intValue())));

        // 7. Verificar que la orden de compra fue efectivamente persistida
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, idempotencyKey)).isPresent();
    }

    // =========================================================================
    // Ciclo Completo BDD: Desactivación -> Rechazo de Compra -> Reactivación -> Compra
    // =========================================================================

    @Test
    @DisplayName("BDD Ciclo Completo: Desactivar oferta -> Compra rechazada -> Reactivar oferta -> Compra exitosa")
    void fullLifecycleSequentialFlow() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Ciclo Completo", 180);
        Long offerId = offer.getId();

        // Paso 1: Oferta visible en vitrina
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(offerId.intValue())));

        // Paso 2: Docente desactiva la oferta
        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        // Paso 3: Oferta desaparece de la vitrina
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem(offerId.intValue()))));

        // Paso 4: Alumno intenta comprar oferta desactivada -> 409 Conflict
        String rejectedKey = UUID.randomUUID().toString();
        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(PurchaseOrderRequestDto.builder()
                                .offerId(offerId)
                                .idempotencyKey(rejectedKey)
                                .build())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "catalog-offer-inactive")));
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, rejectedKey)).isEmpty();

        // Paso 5: Docente reactiva la oferta
        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(true).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(true)));

        // Paso 6: Oferta vuelve a estar en vitrina
        mockMvc.perform(get(STOREFRONT_LIST_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(offerId.intValue())));

        // Paso 7: Alumno compra con éxito la oferta reactivada -> 202 Accepted
        String acceptedKey = UUID.randomUUID().toString();
        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(PurchaseOrderRequestDto.builder()
                                .offerId(offerId)
                                .idempotencyKey(acceptedKey)
                                .build())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("PROCESSING")));
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, acceptedKey)).isPresent();
    }

    // =========================================================================
    // Seguridad y Autorización
    // =========================================================================

    @Test
    @DisplayName("Seguridad - Un alumno autenticado no puede activar ni desactivar una oferta (HTTP 403)")
    void studentCannotModifyOfferStatus() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Seguro", 150);

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offer.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "access-denied")));
    }

    @Test
    @DisplayName("Seguridad - Un docente no asignado al curso no puede activar ni desactivar su oferta (HTTP 403)")
    void unassignedProfessorCannotModifyOfferStatus() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Aislado", 150);

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offer.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "professor-not-assigned")));

        assertThat(offerRepository.findById(offer.getId()).orElseThrow().getActive()).isTrue();
    }

    @Test
    @DisplayName("US-7373 T04: Un docente PROFESSOR_READ_ONLY recibe 403 professor-read-only y la oferta no cambia")
    void readOnlyProfessorCannotModifyOfferStatus() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Read-Only", 150);

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offer.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.READ_ONLY_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "professor-read-only")));

        assertThat(offerRepository.findById(offer.getId()).orElseThrow().getActive()).isTrue();
    }

    @Test
    @DisplayName("US-7373 T04: Un docente con membresía GESTOR en Cursos recibe 403 professor-not-assigned y la oferta no cambia")
    void gestorMembershipCannotModifyOfferStatus() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Gestor", 150);

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offer.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-gestor-membership"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "professor-not-assigned")));

        assertThat(offerRepository.findById(offer.getId()).orElseThrow().getActive()).isTrue();
    }

    @Test
    @DisplayName("Seguridad - Un usuario ADMIN puede modificar el estado de la oferta del curso (HTTP 200)")
    void adminCanModifyOfferStatus() throws Exception {
        CourseCatalogOfferEntity offer = persistActiveShieldOffer(COURSE_ID, "Escudo Administrado", 220);

        mockMvc.perform(patch(MANAGE_EDIT_URL, COURSE_ID, offer.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-admin-01"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));
    }

    // =========================================================================
    // Métodos Auxiliares
    // =========================================================================

    /**
     * Persists an active shield offer for acceptance testing.
     *
     * @param courseId cohort identifier
     * @param name custom offer name
     * @param price coin price
     * @return persisted entity
     */
    private CourseCatalogOfferEntity persistActiveShieldOffer(String courseId, String name, int price) {
        LocalDateTime now = LocalDateTime.now();
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName(name)
                .customDescription("Escudo de prueba para escenarios de aceptación US-96")
                .coinPrice(price)
                .totalStock(10)
                .availableStock(10)
                .active(true)
                .deleted(false)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return offerRepository.saveAndFlush(entity);
    }
}
