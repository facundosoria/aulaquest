package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogManageService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.argThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import org.junit.jupiter.params.provider.ValueSource;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import org.junit.jupiter.params.ParameterizedTest;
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
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CourseCatalogManageControllerTest {

    private MockMvc mockMvc;

    @Mock
    private CourseCatalogManageService catalogManageService;

    @InjectMocks
    private CourseCatalogManageController catalogManageController;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String BASE_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final Set<UserRole> PROFESSOR = Set.of(UserRole.PROFESSOR);

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    @Test
    void legacyRequestKeepsArrayAndCamelCaseCategory() throws Exception {
        CatalogListQuery query = CatalogListQuery.firstPage().legacy(ItemType.SHIELD);
        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(query), eq("201"), eq(PROFESSOR)))
                .thenReturn(new PageResponseDto<>(List.of(CourseCatalogManageDto.builder().id(1L).build()),
                        new PageResponseDto.PageMetadataDto(1, 0, 1, 1)));
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("itemType", "SHIELD")
                        .header("X-User-Id", "201")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$.content").doesNotExist());
    }

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(catalogManageController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean())
                .build();
    }

    @Test
    @DisplayName("GET /catalog/manage - 200 OK con lista de ofertas para gestión del profesor")
    void getCourseCatalogForManagementShouldReturnOffers() throws Exception {
        CourseCatalogManageDto offer = CourseCatalogManageDto.builder()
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
                .active(true)
                .configuration(OfferConfigurationDto.builder()
                        .charges(2)
                        .effectSummary("Absorbe 2 fallos")
                        .build())
                .updatedAt(LocalDateTime.now())
                .build();

        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(pageOf(offer));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1L))
                .andExpect(jsonPath("$.content[0].name").value("Escudo Rúnico"))
                .andExpect(jsonPath("$.content[0].limited_stock").value(true))
                .andExpect(jsonPath("$.content[0].available_stock").value(8))
                .andExpect(jsonPath("$.content[0].active").value(true));
    }

    @Test
    @DisplayName("GET /catalog/manage - 200 OK con el rol PROFESSOR del principal")
    void getCourseCatalogForManagementWithCanonicalHeaders() throws Exception {
        CourseCatalogManageDto offer = CourseCatalogManageDto.builder()
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(8)
                .limitedStock(true)
                .active(true)
                .build();

        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(pageOf(offer));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1L));
    }

    @Test
    @DisplayName("GET /catalog/manage - purpose llega crudo al servicio junto a los demás filtros")
    void getCourseCatalogForManagementBindsPurpose() throws Exception {
        CatalogListQuery expected = new CatalogListQuery(ItemType.SHIELD, "escudo", null, "ALL", "GOAL_REWARD", null,
                0, 12, true);
        when(catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, expected, "201",
                PROFESSOR)).thenReturn(pageOf(CourseCatalogManageDto.builder().id(1L).build()));

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .param("purpose", "GOAL_REWARD").param("item_type", "SHIELD").param("status", "ALL")
                        .param("q", "escudo").param("page", "0").param("size", "12")
                        .header("X-User-Id", "201")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1L));
    }

    @Test
    @DisplayName("GET /catalog/manage - 403 Forbidden cuando el docente no dicta el curso")
    void getCourseCatalogForManagementShouldReturn403WhenNotAssigned() throws Exception {
        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("202"), eq(PROFESSOR)))
                .thenThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "202")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("202", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"))
                .andExpect(jsonPath("$.message").value("El docente no está asignado al curso " + COURSE_ID))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_NOT_ASSIGNED"));
    }

    @Test
    @DisplayName("GET /catalog/manage/{offerId} - 200 con la oferta en snake_case, incluida la publicación")
    void getOfferForManagementShouldReturnTheOffer() throws Exception {
        LocalDateTime expiredAt = LocalDateTime.of(2026, 11, 10, 9, 0);
        CourseCatalogManageDto offer = CourseCatalogManageDto.builder()
                .id(7L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .name("Escudo Rúnico").coinPrice(350).totalStock(10).availableStock(0).unitsSold(10)
                .limitedStock(true).active(false).status("INACTIVE")
                .publicationDurationMinutes(60).publicationRemainingMinutes(0L).publicationExpiredAt(expiredAt)
                .build();
        when(catalogManageService.getOfferForManagement(TestOrganizations.ORG_A, COURSE_ID, 7L, "201", PROFESSOR))
                .thenReturn(offer);

        mockMvc.perform(get(BASE_URL + "/{offerId}", COURSE_ID, 7L)
                        .header("X-User-Id", "201")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.units_sold").value(10))
                .andExpect(jsonPath("$.available_stock").value(0))
                .andExpect(jsonPath("$.publication_duration_minutes").value(60))
                .andExpect(jsonPath("$.publication_remaining_minutes").value(0))
                .andExpect(jsonPath("$.publication_expired_at").exists())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    @DisplayName("GET /catalog/manage/{offerId} - 404 cuando la oferta no es del curso")
    void getOfferForManagementShouldReturn404ForForeignCourseOffer() throws Exception {
        when(catalogManageService.getOfferForManagement(TestOrganizations.ORG_A, COURSE_ID, 999L, "201", PROFESSOR))
                .thenThrow(new CatalogOfferNotFoundException("No existe la oferta 999 para el curso " + COURSE_ID));

        mockMvc.perform(get(BASE_URL + "/{offerId}", COURSE_ID, 999L)
                        .header("X-User-Id", "201")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /catalog/manage/{offerId} - 403 cuando el docente no dicta el curso")
    void getOfferForManagementShouldReturn403WhenNotAssigned() throws Exception {
        when(catalogManageService.getOfferForManagement(TestOrganizations.ORG_A, COURSE_ID, 7L, "202", PROFESSOR))
                .thenThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID));

        mockMvc.perform(get(BASE_URL + "/{offerId}", COURSE_ID, 7L)
                        .header("X-User-Id", "202")
                        .principal(principal("202", "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_NOT_ASSIGNED"));
    }

    private CatalogOfferPublishDto.CatalogOfferPublishDtoBuilder validShieldPublishRequest() {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Nuevo")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build());
    }

    @Test
    @DisplayName("POST /catalog/manage - 201 Created al publicar una oferta completa")
    void publishOfferShouldReturn201() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().totalStock(10).build();

        CourseCatalogManageDto created = CourseCatalogManageDto.builder()
                .id(10L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .name("Escudo Nuevo")
                .coinPrice(300)
                .totalStock(10)
                .availableStock(10)
                .unitsSold(0)
                .active(true)
                .build();

        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(CatalogOfferPublishDto.class), eq("201"), eq(PROFESSOR)))
                .thenReturn(created);

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10L))
                .andExpect(jsonPath("$.units_sold").value(0));
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 con errors[] cuando la configuración está incompleta")
    void publishOfferShouldReturn400ForIncompleteConfiguration() throws Exception {
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Nuevo")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .build())
                .build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                        "configuration.applicableChallenges", "configuration.usableInExams")));
    }

    @Test
    @DisplayName("POST /catalog/manage rechaza el campo retirado publication_ttl_minutes (Task #9331)")
    void publishOfferShouldRejectNonPositivePublicationTtl() throws Exception {
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().build())
                .replaceFirst("\\{", "{\"publication_ttl_minutes\":0,");

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("publicationTtlMinutes"));
        verifyNoInteractions(catalogManageService);
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 con un único error cuando templateId está en blanco")
    void publishOfferShouldReturn400WithSingleFieldErrorForBlankTemplateId() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().templateId("").totalStock(10).build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("templateId"));
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 con tres errores combinados cuando faltan los tres campos de configuración del escudo")
    void publishOfferShouldReturn400WithMultipleFieldErrorsCombined() throws Exception {
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Nuevo")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder().build())
                .build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                        "configuration.charges", "configuration.applicableChallenges", "configuration.usableInExams")));
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 vía HttpMessageNotReadableException cuando el JSON es inválido")
    void publishOfferShouldReturn400ForMalformedJsonBody() throws Exception {
        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ this is not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/malformed-request-body"));
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 400 vía HttpMessageNotReadableException cuando el JSON es inválido")
    void updateOfferShouldReturn400ForMalformedJsonBody() throws Exception {
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ this is not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/malformed-request-body"));
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 400 con type invalid-path-parameter cuando offerId no es numérico "
            + "(AD12, characterization test on a pre-existing endpoint per proposal item 7 / design FD5)")
    void updateOfferShouldReturn400WhenOfferIdIsNotNumeric() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, "abc")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-path-parameter"));
    }

    @Test
    @DisplayName("POST /catalog/manage - 403 cuando el docente no está asignado")
    void publishOfferShouldReturn403WhenNotAssigned() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(CatalogOfferPublishDto.class), eq("202"), eq(PROFESSOR)))
                .thenThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID));

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "202")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("202", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /catalog/manage - 403 course-market-disabled cuando el mercado está deshabilitado (US-7362)")
    void publishOfferShouldReturn403CourseMarketDisabledWhenMarketIsDisabled() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(CatalogOfferPublishDto.class), eq("202"), eq(PROFESSOR)))
                .thenThrow(new CourseMarketDisabledException(COURSE_ID));

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "202")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("202", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-market-disabled"))
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 200 OK al editar campos mutables")
    void updateOfferShouldReturn200() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        CourseCatalogManageDto updated = CourseCatalogManageDto.builder()
                .id(1L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .name("Escudo Rúnico").coinPrice(350).totalStock(10).availableStock(8).unitsSold(2)
                .active(false)
                .build();

        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(CatalogOfferUpdateDto.class), eq("201"), eq(PROFESSOR)))
                .thenReturn(updated);

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 400 cuando unlimitedStock y totalStock son mutuamente excluyentes")
    void updateOfferShouldReturn400ForMutuallyExclusiveStockFields() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder()
                .unlimitedStock(true)
                .totalStock(5)
                .build();

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 400 cuando el nuevo stock viola el piso de unitsSold")
    void updateOfferShouldReturn400ForStockFloorViolation() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(3).build();

        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(CatalogOfferUpdateDto.class), eq("201"), eq(PROFESSOR)))
                .thenThrow(new OfferUpdateNotAllowedException("totalStock",
                        "El nuevo stock (3) no puede ser menor a las unidades ya vendidas (5)"));

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("totalStock"));
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 403 cuando el docente no está asignado")
    void updateOfferShouldReturn403WhenNotAssigned() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(CatalogOfferUpdateDto.class), eq("202"), eq(PROFESSOR)))
                .thenThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID));

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "202")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("202", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 404 cuando el offerId es de otro curso")
    void updateOfferShouldReturn404ForForeignCourseOffer() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(999L), any(CatalogOfferUpdateDto.class), eq("201"), eq(PROFESSOR)))
                .thenThrow(new CatalogOfferNotFoundException("No existe la oferta 999 para el curso " + COURSE_ID));

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 999L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 cuando la configuración contiene valores no positivos")
    void publishOfferShouldReturn400WhenConfigurationValuesAreNotPositive() throws Exception {
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Negativo")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(-5)
                        .applicableChallenges(ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("configuration.charges"));
    }

    @Test
    @DisplayName("POST /catalog/manage - 400 cuando la duración de publicación es negativa")
    void publishOfferShouldRejectNegativePublicationTtl() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().publicationDurationMinutes(-15).build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("publicationDurationMinutes"));
        verifyNoInteractions(catalogManageService);
    }

    @Test
    @DisplayName("PATCH /catalog/manage/{offerId} - 400 cuando se intenta reactivar una oferta vencida")
    void updateOfferShouldReturn400WhenReactivatingExpiredOffer() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(CatalogOfferUpdateDto.class), eq("201"), eq(PROFESSOR)))
                .thenThrow(new OfferUpdateNotAllowedException("active",
                        "Una oferta vencida no puede reactivarse; publique una nueva oferta"));

        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/offer-update-not-allowed"))
                .andExpect(jsonPath("$.errors[0].field").value("active"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("Una oferta vencida no puede reactivarse; publique una nueva oferta"));
    }

    @Test
    @DisplayName("US-5214 T05: listar, publicar y editar sin X-User-Id responden 400 missing-header")
    void manageRoutes_withoutUserId_return400MissingHeader() throws Exception {
        Authentication professor = principal("201", "ROLE_PROFESSOR");
        String publishBody = objectMapper.writeValueAsString(validShieldPublishRequest().build());

        mockMvc.perform(get(BASE_URL, COURSE_ID).principal(professor))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"));
        mockMvc.perform(post(BASE_URL, COURSE_ID).principal(professor)
                        .contentType(MediaType.APPLICATION_JSON).content(publishBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"));
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).principal(professor)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"coin_price\": 400}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"));

        verifyNoInteractions(catalogManageService);
    }

    @Test
    @DisplayName("US-5214 T05: la gestión toma los roles del principal e ignora X-User-Roles")
    void getCourseCatalogForManagement_usesPrincipalRolesNotHeader() throws Exception {
        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("admin-01"),
                eq(Set.of(UserRole.ADMIN)))).thenReturn(pageOf());

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "0")
                        .header("X-User-Id", "admin-01")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .principal(principal("admin-01", "ROLE_ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /catalog/manage?item_type&status&q&sort&page&size - los parámetros llegan al servicio y la respuesta es paginada")
    void getCourseCatalogForManagementBindsFiltersAndAnswersAPage() throws Exception {
        CourseCatalogManageDto offer = CourseCatalogManageDto.builder()
                .id(9L)
                .courseId(COURSE_ID)
                .itemType(ItemType.SHIELD)
                .name("Escudo Rúnico")
                .coinPrice(350)
                .active(false)
                .status("INACTIVE")
                .build();
        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(new PageResponseDto<>(List.of(offer), new PageResponseDto.PageMetadataDto(10, 1, 11, 2)));

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .param("item_type", "SHIELD")
                        .param("status", "INACTIVE")
                        .param("q", "escudo")
                        .param("sort", "sold")
                        .param("page", "1")
                        .param("size", "10")
                        .header("X-User-Id", "201")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(9))
                .andExpect(jsonPath("$.content[0].status").value("INACTIVE"))
                .andExpect(jsonPath("$.page.size").value(10))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.total_elements").value(11))
                .andExpect(jsonPath("$.page.total_pages").value(2));

        verify(catalogManageService).getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID),
                eq(new CatalogListQuery(ItemType.SHIELD, "escudo", "sold", "INACTIVE", null, 1, 10)),
                eq("201"), eq(PROFESSOR));
    }

    @Test
    @DisplayName("GET /catalog/manage - sin parámetros pide la primera página de 20")
    void getCourseCatalogForManagementDefaults() throws Exception {
        when(catalogManageService.getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(pageOf());

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("size", "20")
                        .header("X-User-Id", "201").principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk());

        verify(catalogManageService).getCourseCatalogForManagement(eq(TestOrganizations.ORG_A), eq(COURSE_ID),
                eq(CatalogListQuery.firstPage()), eq("201"), eq(PROFESSOR));
    }

    private static PageResponseDto<CourseCatalogManageDto> pageOf(CourseCatalogManageDto... offers) {
        return new PageResponseDto<>(List.of(offers),
                new PageResponseDto.PageMetadataDto(20, 0, offers.length, offers.length == 0 ? 0 : 1));
    }

    /**
     * Builds the principal the gateway identity filter would authenticate.
     */
    private static Authentication principal(String name, String... authorities) {
        return new UsernamePasswordAuthenticationToken(name, null,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"501", "0", "-1", "1.5", "1.0", "1e2", "99999999999",
            "\"12\"", "true", "{}", "[]"})
    void publishRejectsInvalidStockBeforeService(String stock) throws Exception {
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().totalStock(10).build())
                .replace("\"total_stock\":10", "\"total_stock\":" + stock);
        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content()
                        .contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("totalStock"));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"501", "0", "-1", "1.5", "1.0", "1e2", "99999999999",
            "\"12\"", "true", "{}", "[]"})
    void updateRejectsInvalidStockBeforeService(String stock) throws Exception {
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"total_stock\":" + stock + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content()
                        .contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("totalStock"));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "500", "null"})
    void publishAcceptsStockBoundariesAndUnlimited(String stock) throws Exception {
        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenAnswer(invocation -> CourseCatalogManageDto.builder()
                        .totalStock(((CatalogOfferPublishDto) invocation.getArgument(2)).getTotalStock()).build());
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().totalStock(10).build())
                .replace("\"total_stock\":10", "\"total_stock\":" + stock);
        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total_stock").value("null".equals(stock) ? null : Integer.valueOf(stock)));
    }

    @Test
    void updateAcceptsExplicitUnlimitedStock() throws Exception {
        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(CourseCatalogManageDto.builder().build());
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"unlimited_stock\":true}"))
                .andExpect(status().isOk());
        verify(catalogManageService).updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L),
                argThat((CatalogOfferUpdateDto dto) -> Boolean.TRUE.equals(dto.getUnlimitedStock())
                        && dto.getTotalStock() == null), eq("201"), eq(PROFESSOR));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000000", "0", "-1", "1.5", "1.0", "1e3", "999999.0", "99999999999",
            "\"12\"", "\"999.999\"", "true", "{}", "[]"})
    void publishRejectsInvalidCoinPriceBeforeService(String price) throws Exception {
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().coinPrice(350).build())
                .replace("\"coin_price\":350", "\"coin_price\":" + price);
        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content()
                        .contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("coinPrice"));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000000", "1500000", "0", "-1", "1.5", "1.0", "1e3", "99999999999",
            "\"12\"", "\"999.999\"", "true", "{}", "[]"})
    void updateRejectsInvalidCoinPriceBeforeService(String price) throws Exception {
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"custom_name\":\"Escudo\",\"coin_price\":" + price + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content()
                        .contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("coinPrice"));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5", "1.0", "1e3", "\"12\"", "true", "{}", "[]", "2147483648"})
    @DisplayName("POST /catalog/manage - unparseable publication_duration_minutes is a validation-error (Task #9331)")
    void publishRejectsUnparseablePublicationDurationBeforeService(String raw) throws Exception {
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().publicationDurationMinutes(60).build())
                .replace("\"publication_duration_minutes\":60", "\"publication_duration_minutes\":" + raw);
        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("publicationDurationMinutes"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.min").value(0));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5", "1.0", "1e3", "\"12\"", "true", "{}", "[]", "2147483648"})
    @DisplayName("PATCH /catalog/manage/{id} - unparseable publication_duration_minutes is a validation-error (Task #9331)")
    void updateRejectsUnparseablePublicationDurationBeforeService(String raw) throws Exception {
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"custom_name\":\"Escudo\",\"publication_duration_minutes\":" + raw + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("publicationDurationMinutes"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.min").value(0));
        verifyNoInteractions(catalogManageService);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 999_999})
    void publishAcceptsCoinPriceBoundaries(int price) throws Exception {
        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq("201"), eq(PROFESSOR)))
                .thenAnswer(invocation -> CourseCatalogManageDto.builder()
                        .coinPrice(((CatalogOfferPublishDto) invocation.getArgument(2)).getCoinPrice()).build());
        String body = objectMapper.writeValueAsString(validShieldPublishRequest().coinPrice(price).build());
        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.coin_price").value(price));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "999999"})
    void updateAcceptsCoinPriceBoundaries(String price) throws Exception {
        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(CourseCatalogManageDto.builder().build());
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coin_price\":" + price + "}"))
                .andExpect(status().isOk());
        verify(catalogManageService).updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L),
                argThat((CatalogOfferUpdateDto dto) -> Integer.valueOf(price).equals(dto.getCoinPrice())),
                eq("201"), eq(PROFESSOR));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"custom_name\":\"Escudo\"}", "{\"custom_name\":\"Escudo\",\"coin_price\":null}"})
    void updateWithoutCoinPriceLeavesItUnset(String body) throws Exception {
        when(catalogManageService.updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L), any(), eq("201"), eq(PROFESSOR)))
                .thenReturn(CourseCatalogManageDto.builder().build());
        mockMvc.perform(patch(BASE_URL + "/{offerId}", COURSE_ID, 1L).header("X-User-Id", "201").header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
        verify(catalogManageService).updateOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(1L),
                argThat((CatalogOfferUpdateDto dto) -> dto.getCoinPrice() == null), eq("201"), eq(PROFESSOR));
    }

    @Test
    @DisplayName("POST /catalog/manage - returns 409 Conflict when capacity pool not found")
    void publishOfferReturns409WhenCapacityPoolNotFound() throws Exception {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();
        when(catalogManageService.publishOffer(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(CatalogOfferPublishDto.class), eq("201"), eq(PROFESSOR)))
                .thenThrow(new CatalogOfferInactiveException("El cupo de créditos de IA de esta oferta todavía no está reservado, así que no se puede activar."));

        mockMvc.perform(post(BASE_URL, COURSE_ID).header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("El cupo de créditos de IA de esta oferta todavía no está reservado, así que no se puede activar."));
    }

}
