package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Read-only denial contract (US-5202 T01): an instructor who teaches a course
 * without write access reads its catalog but cannot change, publish or edit
 * offers, and is told so with {@code 403 professor-read-only}, never with
 * {@code professor-not-assigned}. Runs against the mock instructor client and
 * its read-only sentinel.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-5202 T01: contrato de denegación para docentes de solo lectura")
class ProfessorReadOnlyAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ERRORS_BASE = "https://tpi.utn.frc/errors/";
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final String EDIT_URL = MANAGE_URL + "/{offerId}";
    private static final String PROFESSOR_ROLE = "PROFESSOR";
    private static final String WRITER_ID = TestUsers.id("201");
    private static final int ORIGINAL_PRICE = 250;

    private enum WriteOperation { STATUS, PUBLISH, EDIT }

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private MockMvc mockMvc;

    private Long offerId;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
        LocalDateTime now = LocalDateTime.now();
        offerId = offerRepository.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo de solo lectura")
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

    @ParameterizedTest
    @EnumSource(WriteOperation.class)
    @DisplayName("Un docente de solo lectura recibe 403 professor-read-only al cambiar estado, publicar o editar, y no se persiste nada")
    void readOnlyProfessor_write_isForbiddenAsReadOnly(WriteOperation operation) throws Exception {
        long offersBefore = offerRepository.count();

        mockMvc.perform(write(operation, CourseCohortClientStub.READ_ONLY_PROFESSOR_ID))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "professor-read-only")))
                .andExpect(jsonPath("$.status", is(403)))
                .andExpect(jsonPath("$.detail", is("El docente tiene acceso de solo lectura al curso " + COURSE_ID)));

        assertThat(offerRepository.count()).as("offers after the denied write").isEqualTo(offersBefore);
        CourseCatalogOfferEntity untouched = offerRepository.findById(offerId).orElseThrow();
        assertThat(untouched.getActive()).as("active").isTrue();
        assertThat(untouched.getCoinPrice()).as("coin price").isEqualTo(ORIGINAL_PRICE);
    }

    @Test
    @DisplayName("Un docente de solo lectura sigue listando la gestión del curso (200)")
    void readOnlyProfessor_list_returnsOk() throws Exception {
        mockMvc.perform(get(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.READ_ONLY_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, PROFESSOR_ROLE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + offerId + ")].name").value("Escudo de solo lectura"));
    }

    @ParameterizedTest
    @EnumSource(WriteOperation.class)
    @DisplayName("Un docente no asignado sigue recibiendo 403 professor-not-assigned y no professor-read-only")
    void unassignedProfessor_write_keepsNotAssignedType(WriteOperation operation) throws Exception {
        long offersBefore = offerRepository.count();

        mockMvc.perform(write(operation, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", is(ERRORS_BASE + "professor-not-assigned")))
                .andExpect(jsonPath("$.detail", is("El docente no está asignado al curso " + COURSE_ID)));

        assertThat(offerRepository.count()).as("offers after the denied write").isEqualTo(offersBefore);
    }

    @Test
    @DisplayName("Un docente con acceso de escritura publica (201)")
    void professorWithWriteAccess_publishes() throws Exception {
        long offersBefore = offerRepository.count();

        mockMvc.perform(write(WriteOperation.PUBLISH, WRITER_ID))
                .andExpect(status().isCreated());

        assertThat(offerRepository.count()).as("offers after the publish").isEqualTo(offersBefore + 1);
    }

    @Test
    @DisplayName("Un docente con acceso de escritura edita (200)")
    void professorWithWriteAccess_edits() throws Exception {
        mockMvc.perform(write(WriteOperation.EDIT, WRITER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coin_price", is(400)));

        assertThat(offerRepository.findById(offerId).orElseThrow().getCoinPrice()).isEqualTo(400);
    }

    private MockHttpServletRequestBuilder write(WriteOperation operation, String userId) throws Exception {
        MockHttpServletRequestBuilder builder = switch (operation) {
            case STATUS -> patch(EDIT_URL, COURSE_ID, offerId)
                    .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().active(false).build()));
            case PUBLISH -> post(MANAGE_URL, COURSE_ID)
                    .content(objectMapper.writeValueAsString(publishRequest()));
            case EDIT -> patch(EDIT_URL, COURSE_ID, offerId)
                    .content(objectMapper.writeValueAsString(CatalogOfferUpdateDto.builder().coinPrice(400).build()));
        };
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, PROFESSOR_ROLE)
                .contentType(MediaType.APPLICATION_JSON);
    }

    private CatalogOfferPublishDto publishRequest() {
        return CatalogOfferPublishDto.builder()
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
    }
}
