package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance tests for US-945 against the real security chain and the seeded
 * base templates. Each test runs in a rolled-back transaction, so templates
 * deactivated here never leak into other tests.
 */
@SpringBootTest
@Transactional
@Tag("integration")
@DisplayName("US-945 (T04): Pruebas de aceptación - listado de plantillas base y plantillas desactivadas")
class BaseTemplateListingAcceptanceTest {

    private static final String TEMPLATES_URL = "/api/market/templates";
    private static final String USER_ID = TestUsers.id("usr-001");
    private static final String ERRORS_BASE = "https://tpi.utn.frc/errors/";
    private static final String BOOST_XP = "$[?(@.template_id == 'tpl-boost-xp')]";
    private static final String SHIELD = "$[?(@.template_id == 'tpl-shield-base')]";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private BaseTemplateRepository baseTemplateRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    // ===== Escenario 1 (CA1) =====

    @Test
    @DisplayName("CA1 - Dado un PROFESOR autenticado, cuando consulta las plantillas, "
            + "entonces ve las 4 con nombre, descripción, ícono y parámetros configurables (HTTP 200)")
    void professorShouldSeeTheFourTemplatesWithTheirParameters() throws Exception {
        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[*].template_id")
                        .value(containsInAnyOrder("tpl-shield-base", "tpl-boost-xp", "tpl-boost-coins", "tpl-life-potion")))
                .andExpect(jsonPath("$[*].item_type")
                        .value(containsInAnyOrder("SHIELD", "BOOST_XP", "BOOST_COINS", "LIFE")))
                .andExpect(jsonPath("$[*].name").value(everyItem(not(emptyOrNullString()))))
                .andExpect(jsonPath("$[*].description").value(everyItem(not(emptyOrNullString()))))
                .andExpect(jsonPath("$[*].icon").value(everyItem(not(emptyOrNullString()))))
                .andExpect(jsonPath("$[0].parameters").isNotEmpty())
                .andExpect(jsonPath("$[1].parameters").isNotEmpty())
                .andExpect(jsonPath("$[2].parameters").isNotEmpty())
                .andExpect(jsonPath("$[3].parameters").isNotEmpty());
    }

    // ===== Escenario 2 (CA2) =====

    @Test
    @DisplayName("CA2 - Dada la plantilla de boost de XP, cuando el PROFESOR la consulta, entonces ve que configura "
            + "multiplicador, modo por tiempo o por intentos y la regla de consumo (HTTP 200)")
    void boostXpTemplateShouldDescribeMultiplierModeAndConsumptionRule() throws Exception {
        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath(BOOST_XP + ".parameters[*].name")
                        .value(contains("coinPrice", "multiplier", "boostMode", "durationMinutes", "attempts", "consumptionRule")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'multiplier')].min_value").value(contains(1.1)))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'boostMode')].allowed_values[*]")
                        .value(contains("TTL", "PER_EXAM")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'durationMinutes')].applies_when.parameter")
                        .value(contains("boostMode")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'durationMinutes')].applies_when.value")
                        .value(contains("TTL")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'attempts')].applies_when.value")
                        .value(contains("PER_EXAM")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'consumptionRule')].applies_when.value")
                        .value(contains("PER_EXAM")))
                .andExpect(jsonPath(BOOST_XP + ".parameters[?(@.name == 'consumptionRule')].allowed_values[*]")
                        .value(contains("ALWAYS_CONSUME", "CONSUME_ON_PASS_ONLY")))
                .andExpect(jsonPath(BOOST_XP + ".default_configuration.boost_mode").value(contains("TTL")))
                .andExpect(jsonPath(BOOST_XP + ".default_configuration.duration_minutes").value(contains(120)));
    }

    @Test
    @DisplayName("CA2 - Dada la plantilla de escudo, cuando el PROFESOR la consulta, "
            + "entonces ve las cargas y todos los tipos de desafío donde puede aplicarse (HTTP 200)")
    void shieldTemplateShouldDescribeChargesAndApplicableChallenges() throws Exception {
        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath(SHIELD + ".parameters[*].name")
                        .value(contains("coinPrice", "charges", "applicableChallenges", "usableInExams")))
                .andExpect(jsonPath(SHIELD + ".parameters[?(@.name == 'applicableChallenges')].allowed_values[*]")
                        .value(contains("ALL", "THEORETICAL_ONLY", "PRACTICAL_ONLY")));
    }

    // ===== Escenario 3 (CA3) =====

    @Test
    @DisplayName("CA3 - Dada una plantilla desactivada por el equipo de Mercado, cuando el PROFESOR consulta el listado, "
            + "entonces esa plantilla no aparece (HTTP 200)")
    void deactivatedTemplateShouldNotBeListed() throws Exception {
        BaseTemplateEntity shield = findTemplate("tpl-shield-base");
        shield.setActive(false);
        baseTemplateRepository.saveAndFlush(shield);

        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].template_id").value(not(hasItem("tpl-shield-base"))));
    }

    @Test
    @DisplayName("CA3 - Dada una plantilla dada de baja lógica, cuando el PROFESOR consulta el listado, "
            + "entonces esa plantilla no aparece (HTTP 200)")
    void softDeletedTemplateShouldNotBeListed() throws Exception {
        BaseTemplateEntity boostCoins = findTemplate("tpl-boost-coins");
        boostCoins.setDeleted(true);
        baseTemplateRepository.saveAndFlush(boostCoins);

        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].template_id").value(not(hasItem("tpl-boost-coins"))));
    }

    @Test
    @DisplayName("CA3 - Dadas todas las plantillas desactivadas, cuando el PROFESOR consulta el listado, "
            + "entonces recibe una lista vacía (HTTP 200)")
    void everyTemplateDeactivatedShouldReturnEmptyList() throws Exception {
        List<BaseTemplateEntity> templates = baseTemplateRepository.findAll();
        templates.forEach(template -> template.setActive(false));
        baseTemplateRepository.saveAllAndFlush(templates);

        listTemplatesAs("PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ===== Seguridad (roles) =====

    @ParameterizedTest(name = "rol {0}")
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("Seguridad - Dado un ADMIN o GESTOR autenticado, cuando consulta las plantillas, entonces las ve (HTTP 200)")
    void adminAndGestorShouldSeeTheTemplates(String role) throws Exception {
        listTemplatesAs(role)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    @DisplayName("Seguridad - Dado un ALUMNO autenticado, cuando consulta las plantillas, entonces se le niega el acceso (HTTP 403)")
    void studentShouldBeForbidden() throws Exception {
        listTemplatesAs("STUDENT")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERRORS_BASE + "access-denied"));
    }

    @Test
    @DisplayName("Seguridad - Dado otro microservicio con token de servicio, cuando consulta las plantillas, "
            + "entonces se le niega el acceso (HTTP 403)")
    void serviceTokenShouldBeForbidden() throws Exception {
        mockMvc.perform(get(TEMPLATES_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "orders-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERRORS_BASE + "access-denied"));
    }

    @Test
    @DisplayName("Seguridad - Dada una petición sin identidad del Gateway, cuando consulta las plantillas, "
            + "entonces se rechaza (HTTP 401)")
    void anonymousRequestShouldBeUnauthorized() throws Exception {
        mockMvc.perform(get(TEMPLATES_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERRORS_BASE + "not-authenticated"));
    }

    private ResultActions listTemplatesAs(String role) throws Exception {
        return mockMvc.perform(get(TEMPLATES_URL)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role));
    }

    private BaseTemplateEntity findTemplate(String templateId) {
        return baseTemplateRepository.findByTemplateIdIn(List.of(templateId)).stream()
                .findFirst()
                .orElseThrow();
    }
}
