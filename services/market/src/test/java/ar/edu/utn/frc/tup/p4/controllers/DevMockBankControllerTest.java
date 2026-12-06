package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the dev mock Bank endpoints through the real Spring Security filter chain
 * (dev profile, transport {@code mock}; US-9727 T03): 200, 400 and 401. Every test uses its own
 * course id because the mock balances live in the shared application context.
 */
@SpringBootTest
@ActiveProfiles("dev")
@TestPropertySource(properties = "DEV_ORGANIZATION_ID=7e570000-0000-4000-8000-000000000001")
@DisplayName("Dev mock Bank: saldo del llamador con la cadena de seguridad real")
class DevMockBankControllerTest {

    private static final String URL = "/api/market/dev/mock-bank/balance";
    private static final String USER = "usr-dev-001";
    private static final String PROBLEM_JSON = "application/problem+json";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private MockBankBalances balances;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    @DisplayName("GET - 200 unlimited with a null balance when nothing is configured")
    void getBalance_shouldReportUnlimited_whenNoBalanceApplies() throws Exception {
        mockMvc.perform(asUser(get(URL).param("course_id", "DEV_MB_UNLIMITED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(USER))
                .andExpect(jsonPath("$.course_id").value("DEV_MB_UNLIMITED"))
                .andExpect(jsonPath("$.balance").doesNotExist())
                .andExpect(jsonPath("$.unlimited").value(true));
    }

    @Test
    @DisplayName("POST credit - 200, an unlimited pair becomes finite and credits accumulate")
    void credit_shouldMakeTheBalanceFiniteAndAccumulate() throws Exception {
        String body = "{\"course_id\":\"DEV_MB_CREDIT\",\"amount\":100}";
        mockMvc.perform(asUser(json(post(URL + "/credit"), body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100))
                .andExpect(jsonPath("$.unlimited").value(false));

        mockMvc.perform(asUser(json(post(URL + "/credit"), body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(200));

        mockMvc.perform(asUser(get(URL).param("course_id", "DEV_MB_CREDIT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(200))
                .andExpect(jsonPath("$.unlimited").value(false));
    }

    @Test
    @DisplayName("PUT - 200, sets the available balance exactly, zero included")
    void updateBalance_shouldSetTheExactBalance() throws Exception {
        mockMvc.perform(asUser(json(put(URL), "{\"course_id\":\"DEV_MB_SET\",\"balance\":0}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("DEV_MB_SET"))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.unlimited").value(false));
    }

    @Test
    @DisplayName("POST credit - 400 problem+json when the amount is not positive")
    void credit_shouldReturn400_whenTheAmountIsNotPositive() throws Exception {
        mockMvc.perform(asUser(json(post(URL + "/credit"), "{\"course_id\":\"DEV_MB_BAD\",\"amount\":0}")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }

    @Test
    @DisplayName("PUT - 400 problem+json when the balance is negative")
    void updateBalance_shouldReturn400_whenTheBalanceIsNegative() throws Exception {
        mockMvc.perform(asUser(json(put(URL), "{\"course_id\":\"DEV_MB_BAD\",\"balance\":-1}")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("balance"));
    }

    @Test
    @DisplayName("GET - 400 problem+json when course_id is missing")
    void getBalance_shouldReturn400_whenCourseIdIsMissing() throws Exception {
        mockMvc.perform(asUser(get(URL)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    @DisplayName("GET - 400 problem+json when course_id is blank")
    void getBalance_shouldReturn400_whenCourseIdIsBlank() throws Exception {
        mockMvc.perform(asUser(get(URL).param("course_id", "   ")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    @DisplayName("Without gateway identity every endpoint answers 401")
    void shouldReturn401_withoutIdentity() throws Exception {
        mockMvc.perform(get(URL).param("course_id", "DEV_MB_ANON"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(json(post(URL + "/credit"), "{\"course_id\":\"DEV_MB_ANON\",\"amount\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(json(put(URL), "{\"course_id\":\"DEV_MB_ANON\",\"balance\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(json(post(URL + "/account-deactivation"), "{\"course_id\":\"DEV_MB_ANON\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST account-deactivation - 200, releases the caller's pending holds and refunds them (US-9472 T06)")
    void deactivateAccount_shouldReleaseTheCallersPendingHolds() throws Exception {
        balances.setBalance(USER, "DEV_MB_DEACTIVATE", new BigDecimal("100"));
        balances.tryReserve("hld-dev-deactivate-1", USER, "DEV_MB_DEACTIVATE", new BigDecimal("60"));
        balances.tryReserve("hld-dev-deactivate-2", "usr-dev-002", "DEV_MB_DEACTIVATE", new BigDecimal("10"));

        mockMvc.perform(asUser(json(post(URL + "/account-deactivation"), "{\"course_id\":\"DEV_MB_DEACTIVATE\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(USER))
                .andExpect(jsonPath("$.course_id").value("DEV_MB_DEACTIVATE"))
                .andExpect(jsonPath("$.released_hold_ids.length()").value(1))
                .andExpect(jsonPath("$.released_hold_ids[0]").value("hld-dev-deactivate-1"))
                .andExpect(jsonPath("$.balance").value(100))
                .andExpect(jsonPath("$.unlimited").value(false));
    }

    @Test
    @DisplayName("POST account-deactivation - 200 with no released holds when the caller has none")
    void deactivateAccount_shouldReleaseNothing_whenTheCallerHasNoPendingHolds() throws Exception {
        mockMvc.perform(asUser(json(post(URL + "/account-deactivation"), "{\"course_id\":\"DEV_MB_NO_HOLDS\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.released_hold_ids").isEmpty())
                .andExpect(jsonPath("$.unlimited").value(true));
    }

    @Test
    @DisplayName("POST account-deactivation - 400 problem+json when course_id is blank")
    void deactivateAccount_shouldReturn400_whenCourseIdIsBlank() throws Exception {
        mockMvc.perform(asUser(json(post(URL + "/account-deactivation"), "{\"course_id\":\" \"}")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("courseId"));
    }
}
