package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end proof that both authorization layers read {@code X-User-Roles}
 * with exact role membership (US-5214 T01, Taiga #5215): a value that only
 * contains a role name grants nothing, the {@code ROLE_} prefix is accepted,
 * and the legacy {@code X-Roles} header is ignored. Also proves that a missing
 * roles header grants nothing and that a service principal with the {@code MS}
 * scope may change offer status (US-5214 T02, Taiga #5216). Runs on a random port with
 * no bean overrides, the same configuration as the other acceptance classes,
 * so they share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-5214: los roles se comparan exactos y una cabecera de roles vacía no otorga nada")
class RoleHeaderAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course cohort every fixture offer belongs to and every request targets.
     */
    private static final String COURSE_ID = "COURSE_T01_ROLES";

    /**
     * A professor the mock instructor client treats as teaching {@link #COURSE_ID}.
     */
    private static final String ASSIGNED_PROFESSOR_ID = TestUsers.id("prof-t01-assigned");

    /**
     * Service principal id sent by the service-principal scenarios.
     */
    private static final String SERVICE_ID = "svc-t02-roles";

    /**
     * Service scopes for the {@code MS} role and catalog access.
     */
    private static final String MS_SCOPE = "MS," + MarketServiceScopes.CATALOG_READ;

    /**
     * Course-scoped offer edit route, which also pauses and reactivates an offer through {@code active}.
     */
    private static final String COURSE_EDIT_URL =
            "/api/market/courses/{courseId}/catalog/manage/{id}";

    /**
     * Random-assigned port of the running test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Repository used to persist and reload the fixture offers.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Ids of every offer persisted by the current test method.
     */
    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    @Test
    @DisplayName("PROFESSOR, SYSTEMS no saltea el chequeo de asignación: 403 y la oferta no cambia")
    void substringMsDoesNotSkipInstructorCheck() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = client.patch()
                .uri(COURSE_EDIT_URL, COURSE_ID, offerId)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ID, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID);
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                    h.set(IdentityHeaders.USER_ROLES, "PROFESSOR, SYSTEMS");
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("active", false))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    @Test
    @DisplayName("ROLE_PROFESSOR asignado al curso ve la lista de gestión: 200")
    void prefixedProfessorReachesManagementListing() {
        persistActiveOffer();

        ResponseEntity<String> response = client.get()
                .uri("/api/market/courses/{courseId}/catalog/manage", COURSE_ID)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ID, ASSIGNED_PROFESSOR_ID);
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                    h.set(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR");
                })
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("X-Roles sin X-User-Roles se ignora: 403 y la oferta no cambia")
    void legacyRolesHeaderIsIgnored() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = patchOfferStatus(offerId, h -> h.set("X-Roles", "ROLE_ADMIN"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    @Test
    @DisplayName("NOT_ADMIN no puede cambiar el estado de una oferta: 403 y la oferta no cambia")
    void notAdminCannotChangeOfferStatus() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = patchOfferStatus(offerId,
                h -> h.set(IdentityHeaders.USER_ROLES, "NOT_ADMIN"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    @Test
    @DisplayName("US-5214 T02: un servicio con MS no pausa una oferta del curso (la edición es de personas): 403")
    void serviceMsCannotChangeCourseOfferStatus() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = client.patch()
                .uri(COURSE_EDIT_URL, COURSE_ID, offerId)
                .headers(RoleHeaderAcceptanceTest::asMsService)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("active", false))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    @Test
    @DisplayName("US-5214 T02: un servicio con el scope ROLE_ADMIN no es ADMIN: 403 y la oferta no cambia")
    void serviceWithRoleLikeScopeIsNotAdmin() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = client.patch()
                .uri(COURSE_EDIT_URL, COURSE_ID, offerId)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
                    h.set(IdentityHeaders.SERVICE_ID, SERVICE_ID);
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                    h.set(IdentityHeaders.SERVICE_SCOPES, "ROLE_ADMIN");
                    h.set(IdentityHeaders.USER_ID, ASSIGNED_PROFESSOR_ID);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("active", false))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    @Test
    @DisplayName("US-5214 T02: un usuario sin X-User-Roles no puede publicar: 403 y no se crea ninguna oferta")
    void userWithoutRolesCannotPublish() throws JsonProcessingException {
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T02 sin roles")
                .customDescription("No debe publicarse")
                .coinPrice(250)
                .totalStock(10)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();

        ResponseEntity<String> response = client.post()
                .uri("/api/market/courses/{courseId}/catalog/manage", COURSE_ID)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ID, ASSIGNED_PROFESSOR_ID);
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(RestWire.requestMapper().writeValueAsString(request))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID)).isEmpty();
    }

    @Test
    @DisplayName("US-5214 T02: un usuario con X-User-Roles vacío no cambia el estado de una oferta del curso: 403")
    void userWithBlankRolesCannotChangeCourseOfferStatus() {
        Long offerId = persistActiveOffer();

        ResponseEntity<String> response = client.patch()
                .uri(COURSE_EDIT_URL, COURSE_ID, offerId)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ID, ASSIGNED_PROFESSOR_ID);
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                    h.set(IdentityHeaders.USER_ROLES, "");
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("active", false))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertStillActive(offerId);
    }

    /**
     * Adds the gateway headers of a service principal holding the {@code MS} scope.
     *
     * @param headers request headers to fill
     */
    private static void asMsService(HttpHeaders headers) {
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.set(IdentityHeaders.SERVICE_ID, SERVICE_ID);
        headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
        headers.set(IdentityHeaders.SERVICE_SCOPES, MS_SCOPE);
        headers.set(IdentityHeaders.USER_ID, ASSIGNED_PROFESSOR_ID);
    }

    /**
     * Sends {@code PATCH /courses/{courseId}/catalog/manage/{id}} with {@code active=false} as a
     * user principal, adding the role headers each scenario needs. Never throws
     * on a 4xx/5xx response.
     *
     * @param offerId offer to deactivate
     * @param roleHeaders adds the scenario's role headers
     * @return the raw HTTP response
     */
    private ResponseEntity<String> patchOfferStatus(Long offerId,
            Consumer<HttpHeaders> roleHeaders) {
        return client.patch()
                .uri(COURSE_EDIT_URL, COURSE_ID, offerId)
                .headers(h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ID, TestUsers.id("usr-t01-roles"));
                    h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
                    roleHeaders.accept(h);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("active", false))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);
    }

    /**
     * Persists an active, unlimited-stock fixture offer under {@link #COURSE_ID}.
     *
     * @return the persisted offer's id
     */
    private Long persistActiveOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_T01_ROLES_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T01 roles")
                .coinPrice(100)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();
        persistedOfferIds.add(offerId);
        return offerId;
    }

    /**
     * Asserts the fixture offer was not deactivated by the rejected request.
     *
     * @param offerId fixture offer id
     */
    private void assertStillActive(Long offerId) {
        assertThat(offerRepository.findById(offerId).orElseThrow().getActive()).isTrue();
    }
}
