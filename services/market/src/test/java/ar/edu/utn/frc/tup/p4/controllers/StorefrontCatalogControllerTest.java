package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.StorefrontCatalogService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class StorefrontCatalogControllerTest {

    private MockMvc mockMvc;

    @Mock
    private StorefrontCatalogService storefrontCatalogService;

    @InjectMocks
    private StorefrontCatalogController storefrontCatalogController;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String BASE_URL = "/api/market/courses/{courseId}/catalog";
    private static final Set<UserRole> STUDENT = Set.of(UserRole.STUDENT);

    @Test
    void legacyRequestKeepsArrayAndCamelCaseCategory() throws Exception {
        CatalogListQuery query = CatalogListQuery.firstPage().legacy(ItemType.SHIELD);
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"), eq(query), eq(STUDENT)))
                .thenReturn(new PageResponseDto<>(List.of(StorefrontOfferDto.builder().id(1L).build()),
                        new PageResponseDto.PageMetadataDto(1, 0, 1, 1)));
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("itemType", "SHIELD")
                        .header("X-User-Id", "usr-student-001")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$.content").doesNotExist());
    }

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(storefrontCatalogController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    @Test
    @DisplayName("GET /catalog - 200 OK con lista de ofertas para alumno matriculado con headers estándar de Gateway")
    void getCourseCatalogShouldReturnOffersWithGatewayHeaders() throws Exception {
        StorefrontOfferDto offer = StorefrontOfferDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .description("Absorbe fallos prácticos")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(8)
                .limitedStock(true)
                .icon("shield-rune")
                .badgeLabel("Escudo")
                .configuration(OfferConfigurationDto.builder()
                        .charges(2)
                        .effectSummary("Absorbe hasta 2 fallos (Solo ejercicios prácticos)")
                        .build())
                .publicationExpiresAt(LocalDateTime.of(2026, 10, 1, 12, 0, 0))
                .updatedAt(LocalDateTime.now())
                .build();

        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"), eq(CatalogListQuery.firstPage()), eq(STUDENT)))
                .thenReturn(pageOf(offer));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1L))
                .andExpect(jsonPath("$.content[0].name").value("Escudo Rúnico"))
                .andExpect(jsonPath("$.content[0].item_type").value("SHIELD"))
                .andExpect(jsonPath("$.content[0].coin_price").value(350))
                .andExpect(jsonPath("$.content[0].total_stock").value(10))
                .andExpect(jsonPath("$.content[0].available_stock").value(8))
                .andExpect(jsonPath("$.content[0].limited_stock").value(true))
                .andExpect(jsonPath("$.content[0].icon").value("shield-rune"))
                .andExpect(jsonPath("$.content[0].item_validity_days").doesNotExist())
                .andExpect(jsonPath("$.content[0].expiration_label").doesNotExist())
                .andExpect(jsonPath("$.content[0].configuration.charges").value(2))
                .andExpect(jsonPath("$.content[0].publication_expires_at").value("2026-10-01T12:00:00"));
    }

    @Test
    @DisplayName("GET /catalog - exceeds_life_cap travels in snake_case: true for an unbuyable life pack, empty otherwise")
    void getCourseCatalogShouldExposeExceedsLifeCapInSnakeCase() throws Exception {
        StorefrontOfferDto lifePack = StorefrontOfferDto.builder().id(1L).itemType(ItemType.LIFE).exceedsLifeCap(true).build();
        StorefrontOfferDto shield = StorefrontOfferDto.builder().id(2L).itemType(ItemType.SHIELD).build();
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"),
                eq(CatalogListQuery.firstPage()), eq(STUDENT))).thenReturn(pageOf(lifePack, shield));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "usr-student-001")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].exceeds_life_cap").value(true))
                .andExpect(jsonPath("$.content[0].exceedsLifeCap").doesNotExist())
                .andExpect(jsonPath("$.content[1].exceeds_life_cap").doesNotExist());
    }

    @Test
    @DisplayName("GET /catalog?item_type=SHIELD - 200 OK filtrado por categoría")
    void getCourseCatalogWithItemTypeFilter() throws Exception {
        StorefrontOfferDto offer = StorefrontOfferDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .coinPrice(350)
                .build();

        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"), eq(new CatalogListQuery(ItemType.SHIELD, null, null, null, null, 0, 20)), eq(STUDENT)))
                .thenReturn(pageOf(offer));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .param("item_type", "SHIELD")
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].item_type").value("SHIELD"));
    }

    @Test
    @DisplayName("GET /catalog - sin parámetros pide la primera página de 20 y un page no numérico responde 400")
    void getCourseCatalogDefaultsAndRejectsNonNumericPaging() throws Exception {
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"),
                eq(CatalogListQuery.firstPage()), eq(STUDENT))).thenReturn(pageOf());

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "usr-student-001")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isOk());
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "abc")
                        .header("X-User-Id", "usr-student-001")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /catalog?q&sort&affordable_up_to&page&size - los parámetros llegan al servicio y la respuesta es paginada")
    void getCourseCatalogBindsFiltersAndAnswersAPage() throws Exception {
        StorefrontOfferDto offer = StorefrontOfferDto.builder()
                .id(7L)
                .courseId(COURSE_ID)
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .coinPrice(350)
                .build();
        PageResponseDto<StorefrontOfferDto> page = new PageResponseDto<>(List.of(offer),
                new PageResponseDto.PageMetadataDto(1, 2, 3, 3));
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"),
                org.mockito.ArgumentMatchers.any(CatalogListQuery.class), eq(STUDENT))).thenReturn(page);

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .param("q", "runico")
                        .param("sort", "price_desc")
                        .param("affordable_up_to", "400")
                        .param("page", "2")
                        .param("size", "1")
                        .header("X-User-Id", "usr-student-001")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7))
                .andExpect(jsonPath("$.page.size").value(1))
                .andExpect(jsonPath("$.page.number").value(2))
                .andExpect(jsonPath("$.page.total_elements").value(3))
                .andExpect(jsonPath("$.page.total_pages").value(3));

        ArgumentCaptor<CatalogListQuery> captor = ArgumentCaptor.forClass(CatalogListQuery.class);
        verify(storefrontCatalogService).getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"),
                captor.capture(), eq(STUDENT));
        assertEquals(new CatalogListQuery(null, "runico", "price_desc", null, 400, 2, 1), captor.getValue());
    }

    @Test
    @DisplayName("GET /catalog - 403 Forbidden con formato RFC 9457 cuando el alumno no está matriculado")
    void getCourseCatalogShouldReturn403WhenNotEnrolled() throws Exception {
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("student-not-enrolled"), eq(CatalogListQuery.firstPage()), eq(STUDENT)))
                .thenThrow(new StudentNotEnrolledException("student-not-enrolled", COURSE_ID));

        String expectedMessage = "El alumno con id 'student-not-enrolled' no está matriculado en el curso 'COURSE_PROG4_2026'.";

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "student-not-enrolled")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("student-not-enrolled", "ROLE_STUDENT"))
                        .header("X-Request-Id", "test-req-id-123")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("GET /catalog/{itemId} - 200 OK detalle de oferta en curso para alumno matriculado (US-098)")
    void getCourseOfferDetailShouldReturn200() throws Exception {
        StorefrontOfferDto offer = StorefrontOfferDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .coinPrice(350)
                .active(true)
                .status("ACTIVE")
                .build();

        when(storefrontCatalogService.getOfferDetailForCourse(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), eq("usr-student-001"), eq(STUDENT)))
                .thenReturn(offer);

        mockMvc.perform(get(BASE_URL + "/{itemId}", COURSE_ID, 1L)
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("usr-student-001", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1L))
                .andExpect(jsonPath("$.name").value("Escudo Rúnico"))
                .andExpect(jsonPath("$.item_validity_days").doesNotExist())
                .andExpect(jsonPath("$.expiration_label").doesNotExist())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @DisplayName("GET /catalog/{itemId} - 403 Forbidden cuando alumno no matriculado en curso (US-098)")
    void getCourseOfferDetailShouldReturn403WhenNotEnrolled() throws Exception {
        when(storefrontCatalogService.getOfferDetailForCourse(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), eq("student-not-enrolled"), eq(STUDENT)))
                .thenThrow(new StudentNotEnrolledException("student-not-enrolled", COURSE_ID));

        mockMvc.perform(get(BASE_URL + "/{itemId}", COURSE_ID, 1L)
                        .header("X-User-Id", "student-not-enrolled")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("student-not-enrolled", "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"));
    }

    @Test
    @DisplayName("GET /catalog - 400 missing-header sin X-User-Id, sin usuario por defecto (US-5214 T03)")
    void getCourseCatalog_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(storefrontCatalogService);
    }

    @Test
    @DisplayName("GET /catalog/{itemId} - 400 missing-header sin X-User-Id, sin usuario por defecto (US-5214 T03)")
    void getCourseOfferDetail_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(get(BASE_URL + "/{itemId}", COURSE_ID, 1L)
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(storefrontCatalogService);
    }

    @Test
    @DisplayName("US-5214 T05: la vitrina toma los roles del principal e ignora X-User-Roles")
    void getCourseCatalog_usesPrincipalRolesNotHeader() throws Exception {
        when(storefrontCatalogService.getCourseCatalog(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("usr-student-001"), eq(CatalogListQuery.firstPage()), eq(STUDENT)))
                .thenReturn(pageOf());

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "usr-student-001")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN, MS")
                        .principal(principal("usr-student-001", "ROLE_STUDENT")))
                .andExpect(status().isOk());
    }

    private static PageResponseDto<StorefrontOfferDto> pageOf(StorefrontOfferDto... offers) {
        return new PageResponseDto<>(List.of(offers),
                new PageResponseDto.PageMetadataDto(20, 0, offers.length, offers.length == 0 ? 0 : 1));
    }

    private static Authentication principal(String name, String... authorities) {
        return new UsernamePasswordAuthenticationToken(name, null, AuthorityUtils.createAuthorityList(authorities));
    }
}
