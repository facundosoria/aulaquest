package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import ar.edu.utn.frc.tup.p4.reporting.repositories.contracts.SourceContractRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The metric catalog end to end, with the real filter, security, service and
 * contract registry (H2). The contracts are loaded by each test, because the
 * Flyway seeds do not run on H2.
 */
@Tag("integration")
@SpringBootTest
class ReportMetricEndpointIntegrationTest {

    private static final String METRICS_URL = "/api/backoffice/reports/metrics";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private SourceContractRepository sourceContractRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        sourceContractRepository.deleteAll();
    }

    private static MockHttpServletRequestBuilder asRole(String role) {
        return get(METRICS_URL)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .accept(MediaType.APPLICATION_JSON);
    }

    private void givenContract(String team, ContractStatus status) {
        SourceContract contract = new SourceContract();
        contract.setSourceTeam(team);
        contract.setSourceName("Source " + team);
        contract.setMechanism(ContractMechanism.KAFKA);
        contract.setContractStatus(status);
        sourceContractRepository.save(contract);
    }

    @Test
    @DisplayName("A PROFESSOR reads the whole catalog and only the agreed theme is available")
    void listMetrics_professorWithOneAgreedContract_returnsTheCatalogWithAvailability() throws Exception {
        // GIVEN: T03 agreed, T02 only written
        givenContract("T03", ContractStatus.AGREED);
        givenContract("T02", ContractStatus.REQUEST_READY);

        // WHEN
        ResultActions result = mockMvc.perform(asRole("PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(15))
                .andExpect(jsonPath("$[?(@.metric == 'APPROVAL_RATE')].availability").value("AVAILABLE"))
                .andExpect(jsonPath("$[?(@.metric == 'RESOLUTION_PACE')].availability").value("AVAILABLE"))
                .andExpect(jsonPath("$[?(@.metric == 'CSAT_SATISFIED_PCT')].availability").value("AWAITING_CONTRACT"))
                .andExpect(jsonPath("$[?(@.metric == 'AI_TUTOR_USAGE')]").isEmpty())
                .andExpect(jsonPath("$[?(@.metric == 'RISK_DISTRIBUTION')].availability").value("AVAILABLE"));
    }

    @Test
    @DisplayName("An ADMIN reads the same catalog")
    void listMetrics_admin_returnsTheCatalog() throws Exception {
        // GIVEN: an empty registry

        // WHEN
        ResultActions result = mockMvc.perform(asRole("ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(15))
                .andExpect(jsonPath("$[0].metric").value("ACTIVE_STUDENTS"))
                .andExpect(jsonPath("$[0].availability").value("AWAITING_CONTRACT"))
                .andExpect(jsonPath("$[0].note").value("Waiting for the agreed contract with T03."))
                .andExpect(jsonPath("$[?(@.metric == 'RISK_DISTRIBUTION')].note").value(contains(nullValue())));
    }

    @Test
    @DisplayName("A STUDENT never reads the catalog")
    void listMetrics_student_returns403() throws Exception {
        // GIVEN: any registry

        // WHEN
        ResultActions result = mockMvc.perform(asRole("STUDENT"));

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("An anonymous caller is rejected with 401")
    void listMetrics_anonymous_returns401() throws Exception {
        // GIVEN: a request without principal headers
        MockHttpServletRequestBuilder request = get(METRICS_URL).accept(MediaType.APPLICATION_JSON);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("The note of an entry without caveat is null, not an empty text")
    void listMetrics_entryWithoutCaveat_hasNullNote() throws Exception {
        // GIVEN: T03 agreed, so its plain metrics have nothing to say
        givenContract("T03", ContractStatus.AGREED);

        // WHEN
        ResultActions result = mockMvc.perform(asRole("ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$[0].metric").value("ACTIVE_STUDENTS"))
                .andExpect(jsonPath("$[0].note").value(nullValue()));
    }
}
