package ar.edu.utn.frc.tup.p4.reporting.controllers.contracts;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.ReadContractResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.contracts.ReadContractService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests the HTTP mapping of ReadContractController: path and the JSON field
 * names the frontend reads. Roles are covered in ReadContractControllerSecurityTest.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReadContractControllerTest {

    /** Value of app.api.private-path in application.properties. */
    private static final String GATEWAY_PRIVATE_PATH = "/api/backoffice";

    @Mock
    private ReadContractService readContractService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ReadContractController(readContractService))
                .addPlaceholderValue("app.api.private-path", GATEWAY_PRIVATE_PATH)
                .build();
    }

    @Test
    @DisplayName("GET /contracts is also served under the gateway private path")
    void findAll_gatewayPrivatePath_isMapped() throws Exception {
        // GIVEN
        when(readContractService.findAll()).thenReturn(List.of(ReadContractResponseDto.builder()
                .sourceTeam("T02").mechanism(ContractMechanism.KAFKA)
                .contractStatus(ContractStatus.REQUEST_READY).freshness(FreshnessStatus.NO_EVENTS).build()));

        // WHEN / THEN
        mockMvc.perform(get(GATEWAY_PRIVATE_PATH + "/reports/contracts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_team").value("T02"))
                .andExpect(jsonPath("$[0].freshness").value("NO_EVENTS"));
    }

    @Test
    @DisplayName("A theme without events serializes its optional fields as null and its counters as zero")
    void findAll_themeWithoutEvents_serializesNullsAndZeroCounters() throws Exception {
        // GIVEN
        when(readContractService.findAll()).thenReturn(List.of(ReadContractResponseDto.builder()
                .sourceTeam("T04").sourceName("Teoricos").mechanism(ContractMechanism.NONE)
                .eventTypes(List.of()).contractStatus(ContractStatus.NO_CONTRACT)
                .freshness(FreshnessStatus.NOT_APPLICABLE).build()));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/contracts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].topic").value(nullValue()))
                .andExpect(jsonPath("$[0].contract_version").value(nullValue()))
                .andExpect(jsonPath("$[0].last_event_at").value(nullValue()))
                .andExpect(jsonPath("$[0].event_types").isEmpty())
                .andExpect(jsonPath("$[0].events_processed").value(0))
                .andExpect(jsonPath("$[0].freshness").value("NOT_APPLICABLE"));
    }

    @Test
    @DisplayName("GET /contracts returns a plain array with the fields the frontend reads")
    void findAll_returnsPlainArrayWithFrontendFields() throws Exception {
        // GIVEN
        when(readContractService.findAll()).thenReturn(List.of(ReadContractResponseDto.builder()
                .sourceTeam("T03").sourceName("Desafios").topic("challenges.results")
                .mechanism(ContractMechanism.KAFKA).eventTypes(List.of("CHALLENGE_COMPLETED"))
                .contractStatus(ContractStatus.AGREED).contractVersion("v1")
                .freshness(FreshnessStatus.FRESH).eventsProcessed(10).duplicatesDiscarded(2).deadLettered(1)
                .minutesSinceLastEvent(3L).thresholdMinutes(15).build()));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/contracts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_team").value("T03"))
                .andExpect(jsonPath("$[0].source_name").value("Desafios"))
                .andExpect(jsonPath("$[0].topic").value("challenges.results"))
                .andExpect(jsonPath("$[0].mechanism").value("KAFKA"))
                .andExpect(jsonPath("$[0].event_types[0]").value("CHALLENGE_COMPLETED"))
                .andExpect(jsonPath("$[0].contract_status").value("AGREED"))
                .andExpect(jsonPath("$[0].contract_version").value("v1"))
                .andExpect(jsonPath("$[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$[0].events_processed").value(10))
                .andExpect(jsonPath("$[0].duplicates_discarded").value(2))
                .andExpect(jsonPath("$[0].dead_lettered").value(1))
                .andExpect(jsonPath("$[0].minutes_since_last_event").value(3))
                .andExpect(jsonPath("$[0].threshold_minutes").value(15));
    }

    @Test
    @DisplayName("GET /contracts with an empty registry returns an empty array")
    void findAll_emptyRegistry_returnsEmptyArray() throws Exception {
        // GIVEN
        when(readContractService.findAll()).thenReturn(List.of());

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/contracts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }
}
