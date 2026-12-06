package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotAvailableException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.StorefrontCatalogService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CatalogOfferControllerTest {

    private MockMvc mockMvc;

    @Mock
    private StorefrontCatalogService storefrontCatalogService;

    @InjectMocks
    private CatalogOfferController catalogOfferController;

    private static final String BASE_URL = "/api/market/offers";
    private static final String OFFERS_URL = "/api/v1/market/offers";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(catalogOfferController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ==========================================
    // US-098: CONSULTAR DETALLE DE UN ARTÍCULO
    // ==========================================

    @Test
    @DisplayName("US-098 Escenario 1: GET /offers/{id} - 200 OK alumno consulta oferta disponible con todos los datos")
    void studentShouldGetAvailableItemDetail() throws Exception {
        StorefrontOfferDto detail = StorefrontOfferDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .description("Absorbe fallos en pruebas prácticas")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(8)
                .limitedStock(true)
                .active(true)
                .status("ACTIVE")
                .icon("shield-rune")
                .badgeLabel("Escudo")
                .configuration(OfferConfigurationDto.builder()
                        .charges(2)
                        .effectSummary("Absorbe hasta 2 fallos")
                        .build())
                .updatedAt(LocalDateTime.now())
                .build();

        when(storefrontCatalogService.getOfferDetail(eq(TestOrganizations.ORG_A), eq(1L), eq("usr-student-001"), eq(Set.of(UserRole.STUDENT))))
                .thenReturn(detail);

        mockMvc.perform(get(BASE_URL + "/{id}", 1L)
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1L))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.name").value("Escudo Rúnico"))
                .andExpect(jsonPath("$.item_type").value("SHIELD"))
                .andExpect(jsonPath("$.description").value("Absorbe fallos en pruebas prácticas"))
                .andExpect(jsonPath("$.coin_price").value(350))
                .andExpect(jsonPath("$.icon").value("shield-rune"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.configuration.charges").value(2));
    }

    @Test
    @DisplayName("US-098 Escenario 2: GET /offers/{id} - 403 Forbidden alumno consulta oferta de otro curso")
    void studentShouldBeForbiddenWhenQueryingItemFromOtherCourse() throws Exception {
        when(storefrontCatalogService.getOfferDetail(eq(TestOrganizations.ORG_A), eq(1L), eq("usr-student-002"), eq(Set.of(UserRole.STUDENT))))
                .thenThrow(new StudentNotEnrolledException("usr-student-002", "COURSE_OTHER_9999"));

        mockMvc.perform(get(BASE_URL + "/{id}", 1L)
                        .header("X-User-Id", "usr-student-002")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-002", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"))
                .andExpect(jsonPath("$.detail").value("El alumno con id 'usr-student-002' no está matriculado en el curso 'COURSE_OTHER_9999'."));
    }

    @Test
    @DisplayName("US-098 Escenario 3: GET /offers/{id} - 404 Not Found identificador inexistente")
    void getItemDetailShouldReturn404WhenItemNotFound() throws Exception {
        when(storefrontCatalogService.getOfferDetail(eq(TestOrganizations.ORG_A), eq(999L), eq("usr-student-001"), eq(Set.of(UserRole.STUDENT))))
                .thenThrow(new OfferNotFoundException("La oferta con ID 999 no existe o fue eliminada."));

        mockMvc.perform(get(BASE_URL + "/{id}", 999L)
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/item-not-found"))
                .andExpect(jsonPath("$.detail").value("La oferta con ID 999 no existe o fue eliminada."));
    }

    @Test
    @DisplayName("US-098: GET /offers/{id} - 404 Not Found cuando la oferta está desactivada para el alumno")
    void getItemDetailShouldReturn404WhenItemNotAvailable() throws Exception {
        when(storefrontCatalogService.getOfferDetail(eq(TestOrganizations.ORG_A), eq(1L), eq("usr-student-001"), eq(Set.of(UserRole.STUDENT))))
                .thenThrow(new OfferNotAvailableException("La oferta solicitada no se encuentra disponible."));

        mockMvc.perform(get(BASE_URL + "/{id}", 1L)
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/offer-not-available"))
                .andExpect(jsonPath("$.detail").value("La oferta solicitada no se encuentra disponible."));
    }

    @Test
    @DisplayName("US-098: GET /v1/market/offers/{id} - 200 OK paridad de ruta de ofertas")
    void getOfferDetailRouteParity() throws Exception {
        StorefrontOfferDto detail = StorefrontOfferDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .itemType(ItemType.LIFE)
                .name("Poción de Vida")
                .coinPrice(300)
                .active(true)
                .status("ACTIVE")
                .build();

        when(storefrontCatalogService.getOfferDetail(eq(TestOrganizations.ORG_A), eq(1L), eq("usr-student-001"), eq(Set.of(UserRole.STUDENT))))
                .thenReturn(detail);

        mockMvc.perform(get(OFFERS_URL + "/{id}", 1L)
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1L))
                .andExpect(jsonPath("$.item_type").value("LIFE"))
                .andExpect(jsonPath("$.coin_price").value(300));
    }

    /**
     * Builds the principal the gateway identity filter would authenticate.
     */
    private static Authentication principal(String name, String... authorities) {
        return new UsernamePasswordAuthenticationToken(name, null,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    @DisplayName("GET /offers/{id} - 400 missing-header sin X-User-Id, sin usuario por defecto (US-5214 T03)")
    void getOfferDetail_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(get(BASE_URL + "/{id}", 1L)
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(storefrontCatalogService);
    }
}
