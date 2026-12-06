package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cursos unavailable during the write access check (US-5202 T01): publishing,
 * editing and changing the status of an offer answer
 * {@code 503 course-service-unavailable} and change nothing.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-5202 T01: Cursos no disponible al verificar el acceso de escritura")
class CourseUnavailableOnManageAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = TestUsers.id("201");
    private static final String ERRORS_BASE = "https://tpi.utn.frc/errors/";
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final String EDIT_URL = MANAGE_URL + "/{offerId}";
    private static final int ORIGINAL_PRICE = 250;

    @MockitoBean
    private CourseCohortClient cohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private MockMvc mockMvc;

    private Long offerId;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
        CourseCohortClientStub.install(cohortClient);
        when(cohortClient.findMembership(anyString(), anyString()))
                .thenThrow(new CourseServiceUnavailableException());
        LocalDateTime now = LocalDateTime.now();
        offerId = offerRepository.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo con Cursos caído")
                .coinPrice(ORIGINAL_PRICE)
                .totalStock(10)
                .availableStock(10)
                .active(true)
                .deleted(false)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build()).getId();
    }

    @Test
    @DisplayName("Publicar con Cursos caído responde 503 course-service-unavailable y no crea ninguna oferta")
    void publish_coursesUnavailable_returns503AndPersistsNothing() throws Exception {
        long offersBefore = offerRepository.count();
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo nuevo")
                .coinPrice(300)
                .totalStock(5)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                        .build())
                .build();

        mockMvc.perform(post(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "course-service-unavailable")))
                .andExpect(jsonPath("$.detail", is(CourseServiceUnavailableException.DEFAULT_MESSAGE)));

        assertThat(offerRepository.count()).as("offers after the failed publish").isEqualTo(offersBefore);
    }

    @Test
    @DisplayName("Editar con Cursos caído responde 503 course-service-unavailable y deja la oferta intacta")
    void edit_coursesUnavailable_returns503AndLeavesTheOfferUnchanged() throws Exception {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().coinPrice(400).active(false).build();

        mockMvc.perform(patch(EDIT_URL, COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "course-service-unavailable")))
                .andExpect(jsonPath("$.detail", is(CourseServiceUnavailableException.DEFAULT_MESSAGE)));

        CourseCatalogOfferEntity unchanged = offerRepository.findById(offerId).orElseThrow();
        assertThat(unchanged.getCoinPrice()).as("coin price").isEqualTo(ORIGINAL_PRICE);
        assertThat(unchanged.getActive()).as("active").isTrue();
    }
}
