package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance and integration test suite for US-2402 (Task #2423 - T04):
 * Temporal boundaries, contracts, visibility rules, management view, and offer edits.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-2402 (T04): Pruebas de aceptación - límites temporales y contratos de caducidad")
class CatalogOfferPublicationExpiryAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Base path for course catalog management endpoints.
     */
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";

    /**
     * Base path for student storefront catalog endpoints.
     */
    private static final String STOREFRONT_URL = "/api/market/courses/{courseId}/catalog";

    /**
     * Student storefront detail of one offer in a course.
     */
    private static final String STOREFRONT_DETAIL_URL = STOREFRONT_URL + "/{itemId}";

    /**
     * Offer detail by id, outside the course path.
     */
    private static final String OFFER_DETAIL_URL = "/api/market/offers/{id}";

    /**
     * Test course identifier.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Test professor user ID authorized in CourseCohortClientStub.
     */
    private static final String PROFESSOR_ID = TestUsers.id("201");

    /**
     * Test student user ID authorized in CourseCohortClientStub.
     */
    private static final String STUDENT_ID = TestUsers.id("usr-student-001");

    /**
     * Initial reference instant used across tests (2026-10-01T10:00:00Z).
     */
    private static final String INITIAL_INSTANT_STR = "2026-10-01T10:00:00Z";

    /**
     * Fixed base instant for publication.
     */
    private static final Instant BASE_INSTANT = Instant.parse(INITIAL_INSTANT_STR);

    /**
     * Cohort cutoff of the stubbed end date 2099-12-31: 00:00 Buenos Aires of the next day, in UTC.
     */
    private static final String COHORT_CUTOFF = "2100-01-01T03:00:00";

    /**
     * Spring web application context.
     */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /**
     * Repository for accessing persisted catalog offers.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * JSON object mapper.
     */
    private final ObjectMapper objectMapper = RestWire.requestMapper();

    /**
     * Mocked clock bean to control time progression deterministically.
     */
    @MockitoBean
    private Clock clock;

    /**
     * MockMvc instance with Spring Security configured.
     */
    private MockMvc mockMvc;

    /**
     * Sets up MockMvc and initializes the mock clock to the base instant.
     */
    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();

        when(clock.instant()).thenReturn(BASE_INSTANT);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    /**
     * Builds a valid shield publish request.
     *
     * @param name custom offer name
     * @param ttlMinutes publication TTL in minutes (nullable)
     * @return publish request DTO
     */
    private CatalogOfferPublishDto createShieldPublishRequest(String name, Integer ttlMinutes) {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName(name)
                .customDescription("Escudo de prueba para límites temporales")
                .coinPrice(250)
                .totalStock(10)
                .publicationDurationMinutes(ttlMinutes)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();
    }

    /**
     * Case a: Publicación de oferta sin duración propia.
     * Without own duration the deadline is the cohort cutoff (Task #9331).
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("a) Publicación de oferta sin duración: publicationExpiresAt es el corte de la cohorte en contrato y persistencia")
    void publishOfferWithoutTtlShouldPersistAndReturnNullExpiry() throws Exception {
        CatalogOfferPublishDto request = createShieldPublishRequest("Escudo Permanente", null);

        MvcResult result = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("Escudo Permanente")))
                .andExpect(jsonPath("$.publication_expires_at", is(COHORT_CUTOFF)))
                .andReturn();

        JsonNode responseNode = objectMapper.readTree(result.getResponse().getContentAsString());
        Long offerId = responseNode.get("id").asLong();

        CourseCatalogOfferEntity persisted = offerRepository.findById(offerId).orElseThrow();
        assertThat(persisted.getPublicationExpiresAt()).isEqualTo(LocalDateTime.parse(COHORT_CUTOFF));
        assertThat(persisted.getActive()).isTrue();
        assertThat(persisted.getDeleted()).isFalse();
    }

    /**
     * Case b: Publicación de oferta con TTL positivo.
     * {@code publicationTtlMinutes > 0} produces exact {@code publicationExpiresAt = createdAt + minutes}.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("b) Publicación de oferta con TTL positivo: publicationExpiresAt = createdAt + TTL")
    void publishOfferWithPositiveTtlShouldCalculateExactExpiry() throws Exception {
        int ttlMinutes = 60;
        CatalogOfferPublishDto request = createShieldPublishRequest("Escudo Temporal 60m", ttlMinutes);

        MvcResult result = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("Escudo Temporal 60m")))
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-01T11:00:00")))
                .andReturn();

        JsonNode responseNode = objectMapper.readTree(result.getResponse().getContentAsString());
        Long offerId = responseNode.get("id").asLong();

        CourseCatalogOfferEntity persisted = offerRepository.findById(offerId).orElseThrow();
        LocalDateTime expectedCreated = LocalDateTime.ofInstant(BASE_INSTANT, ZoneOffset.UTC);
        LocalDateTime expectedExpiry = expectedCreated.plusMinutes(ttlMinutes);

        assertThat(persisted.getCreatedAt()).isEqualTo(expectedCreated);
        assertThat(persisted.getPublicationExpiresAt()).isEqualTo(expectedExpiry);
        assertThat(persisted.getActive()).isTrue();
    }

    /**
     * Case c: Publicación de oferta con duración negativa (0 now means until
     * the cohort ends, Task #9331). Must fail with 400 Bad Request validation
     * error on publicationDurationMinutes.
     *
     * @param nonPositiveTtl negative duration in minutes
     * @throws Exception on mockMvc failure
     */
    @ParameterizedTest(name = "Duración negativa: {0}")
    @ValueSource(ints = {-1, -60})
    @DisplayName("c) Publicación de oferta con duración negativa: falla con 400 Bad Request de validación")
    void publishOfferWithNonPositiveTtlShouldFailValidation(int nonPositiveTtl) throws Exception {
        CatalogOfferPublishDto request = createShieldPublishRequest("Escudo Inválido", nonPositiveTtl);

        mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("publicationDurationMinutes")))
                .andExpect(jsonPath("$.errors[0].message", containsString("0 o mayor")));
    }

    /**
     * Case d: Visibilidad en la vitrina del alumno (Storefront).
     * An offer is strictly visible before publicationExpiresAt, and hidden at and after publicationExpiresAt.
     * Expiration must not change the persisted active flag.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("d) Vitrina del alumno: visible estrictamente antes de expiresAt; oculta en y después de expiresAt")
    void storefrontVisibilityStrictlyBeforeAtAndAfterExpiryBoundary() throws Exception {
        // Publicar oferta con TTL de 60m (vence a las 11:00:00)
        CatalogOfferPublishDto ttlRequest = createShieldPublishRequest("Escudo Flash", 60);
        MvcResult ttlResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ttlRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long ttlOfferId = objectMapper.readTree(ttlResult.getResponse().getContentAsString()).get("id").asLong();

        // Publicar oferta sin TTL (permanente)
        CatalogOfferPublishDto permanentRequest = createShieldPublishRequest("Escudo Permanente", null);
        MvcResult permResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(permanentRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long permOfferId = objectMapper.readTree(permResult.getResponse().getContentAsString()).get("id").asLong();

        // 1. Estrictamente antes del vencimiento (10:59:59Z) -> Ambas ofertas son visibles en vitrina
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:59:59Z"));

        mockMvc.perform(get(STOREFRONT_URL, COURSE_ID).param("itemType", "SHIELD")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].name").value("Escudo Flash"))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].publication_expires_at").value("2026-10-01T11:00:00"))
                .andExpect(jsonPath("$[?(@.id == " + permOfferId + ")].name").value("Escudo Permanente"))
                .andExpect(jsonPath("$[?(@.id == " + permOfferId + ")].publication_expires_at").value(COHORT_CUTOFF));

        // 2. Exactamente en el instante de vencimiento (11:00:00Z) -> La oferta TTL desaparece; la permanente sigue
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T11:00:00Z"));

        mockMvc.perform(get(STOREFRONT_URL, COURSE_ID).param("itemType", "SHIELD")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(permOfferId))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].id").isEmpty());

        // 3. Estrictamente después del vencimiento (11:00:01Z y 11:30:00Z) -> Oferta TTL sigue oculta
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T11:00:01Z"));

        mockMvc.perform(get(STOREFRONT_URL, COURSE_ID).param("itemType", "SHIELD")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(permOfferId))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].id").isEmpty());

        // 4. Verificación de invariante: la expiración NO altera el flag active en base de datos
        CourseCatalogOfferEntity persistedTtl = offerRepository.findById(ttlOfferId).orElseThrow();
        assertThat(persistedTtl.getActive()).isTrue();
        assertThat(persistedTtl.getDeleted()).isFalse();
    }

    /**
     * Case e: Gestión del profesor (CourseCatalogManage).
     * Expired offers continue to be displayed in the management listing with their expiration timestamp.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("e) Gestión del profesor: ofertas vencidas se listan con su timestamp de expiración")
    void professorManageViewShouldIncludeExpiredOffersWithExpirationTimestamp() throws Exception {
        // Publicar oferta con TTL de 30m
        CatalogOfferPublishDto ttlRequest = createShieldPublishRequest("Escudo Oferta Corta", 30);
        MvcResult ttlResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ttlRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long ttlOfferId = objectMapper.readTree(ttlResult.getResponse().getContentAsString()).get("id").asLong();

        // Avanzar el reloj a 45 minutos después (10:45:00Z, ya venció a las 10:30:00)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:45:00Z"));

        // El profesor consulta el listado de gestión
        mockMvc.perform(get(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].name").value("Escudo Oferta Corta"))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].publication_expires_at").value("2026-10-01T10:30:00"))
                .andExpect(jsonPath("$[?(@.id == " + ttlOfferId + ")].active").value(true));
    }

    /**
     * Case f: Edición de oferta vencida.
     * Attempting to reactivate an expired offer (active = true) must fail with 400 Bad Request
     * (OfferUpdateNotAllowedException). An unexpired offer can be deactivated and reactivated.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("f) Edición de oferta vencida: reactivación (active = true) falla con 400 Bad Request")
    void editingExpiredOfferCannotReactivate() throws Exception {
        // Publicar oferta con TTL de 30m (vence a las 10:30:00)
        CatalogOfferPublishDto ttlRequest = createShieldPublishRequest("Escudo a Desactivar", 30);
        MvcResult ttlResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ttlRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long offerId = objectMapper.readTree(ttlResult.getResponse().getContentAsString()).get("id").asLong();

        // Avanzar el reloj al instante exacto de vencimiento (10:30:00Z)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:30:00Z"));

        // 1. Desactivar oferta vencida: permitido (active = false)
        CatalogOfferUpdateDto deactivateDto = CatalogOfferUpdateDto.builder().active(false).build();
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(deactivateDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        CourseCatalogOfferEntity deactivatedEntity = offerRepository.findById(offerId).orElseThrow();
        assertThat(deactivatedEntity.getActive()).isFalse();

        // 2. Intentar reactivar oferta exactamente en el instante de vencimiento (10:30:00Z): DEBE fallar con 400 Bad Request
        CatalogOfferUpdateDto reactivateBoundaryDto = CatalogOfferUpdateDto.builder().active(true).build();
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reactivateBoundaryDto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/offer-update-not-allowed")))
                .andExpect(jsonPath("$.errors[0].field", is("active")))
                .andExpect(jsonPath("$.errors[0].message",
                        containsString("Una oferta vencida no puede reactivarse")));

        // Avanzar el reloj para probar después del vencimiento (10:40:00Z)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:40:00Z"));

        // 3. Intentar reactivar oferta vencida con tiempo posterior: DEBE fallar con 400 Bad Request
        CatalogOfferUpdateDto reactivateDto = CatalogOfferUpdateDto.builder().active(true).build();
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reactivateDto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/offer-update-not-allowed")))
                .andExpect(jsonPath("$.errors[0].field", is("active")))
                .andExpect(jsonPath("$.errors[0].message",
                        containsString("Una oferta vencida no puede reactivarse")));

        // El estado en base de datos sigue siendo inactivo (false)
        CourseCatalogOfferEntity stillInactive = offerRepository.findById(offerId).orElseThrow();
        assertThat(stillInactive.getActive()).isFalse();

        // 3. Modificar otros campos en la oferta vencida (ej. descripción) sin cambiar active a true: permitido
        CatalogOfferUpdateDto descUpdateDto = CatalogOfferUpdateDto.builder()
                .customDescription("Descripción actualizada de oferta histórica")
                .build();
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(descUpdateDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description", is("Descripción actualizada de oferta histórica")))
                .andExpect(jsonPath("$.active", is(false)));
    }

    /**
     * Tests that an unexpired offer can be safely deactivated and reactivated.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("Oferta no vencida: puede desactivarse y reactivarse normalmente")
    void unexpiredOfferCanBeDeactivatedAndReactivated() throws Exception {
        CatalogOfferPublishDto ttlRequest = createShieldPublishRequest("Escudo Vigente", 120);
        MvcResult ttlResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ttlRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long offerId = objectMapper.readTree(ttlResult.getResponse().getContentAsString()).get("id").asLong();

        // Desactivar oferta vigente (reloj a las 10:15:00Z, vence a las 12:00:00Z)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:15:00Z"));
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        // Reactivar oferta vigente (reloj a las 10:30:00Z, sigue antes de las 12:00:00Z)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:30:00Z"));
        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(true).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(true)));
    }

    /**
     * Case g (US-5219 T04): once the publication expires, the storefront hides the
     * offer and its detail answers 409 {@code catalog-offer-expired} to a student on
     * both detail routes, while an administrator and the assigned professor still
     * get the detail.
     *
     * @throws Exception on mockMvc failure
     */
    @Test
    @DisplayName("g) Detalle de oferta vencida: 409 catalog-offer-expired para el alumno y fuera de la vitrina")
    void expiredOfferDetailShouldAnswer409WhileStorefrontHidesIt() throws Exception {
        // Publicar oferta con TTL de 60m (vence a las 11:00:00)
        CatalogOfferPublishDto ttlRequest = createShieldPublishRequest("Escudo Vencible", 60);
        MvcResult ttlResult = mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ttlRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        Long offerId = objectMapper.readTree(ttlResult.getResponse().getContentAsString()).get("id").asLong();

        // 1. Un segundo antes del vencimiento (10:59:59Z) -> el alumno ve el detalle
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T10:59:59Z"));

        mockMvc.perform(get(STOREFRONT_DETAIL_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(offerId));

        // 2. En el instante de vencimiento (11:00:00Z) -> fuera de la vitrina y 409 en las dos rutas de detalle
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T11:00:00Z"));

        mockMvc.perform(get(STOREFRONT_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + offerId + ")].id").isEmpty());

        mockMvc.perform(get(STOREFRONT_DETAIL_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/catalog-offer-expired")));

        mockMvc.perform(get(OFFER_DETAIL_URL, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type", endsWith("/catalog-offer-expired")));

        // 3. El administrador y el profesor asignado siguen viendo el detalle de la oferta vencida
        mockMvc.perform(get(STOREFRONT_DETAIL_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("admin-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(offerId));

        mockMvc.perform(get(OFFER_DETAIL_URL, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(offerId));

        // 4. Leer el detalle no altera el flag active en base de datos
        CourseCatalogOfferEntity persisted = offerRepository.findById(offerId).orElseThrow();
        assertThat(persisted.getActive()).isTrue();
    }
}
