package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.services.llm.client.DelegatedUserInterceptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the delegated actor: the id of the ADMIN who calls a
 * facade reaches Users as the signed on_behalf_of claim, through security, the
 * controller, the service and the real T07 client.
 */
class LlmDelegatedUserWireMockIntegrationTest extends T07WireMockIntegrationTestBase {

    private static final String PROFILE_PATH = "/api/backoffice/llm/golden-set/profile";

    private static final String RUNS_PATH = "/api/backoffice/llm/golden-set/runs";

    private static final String T07_PROFILE_URL = "/api/llm/admin/institutional-calibration/profile";

    private static final String T07_RUNS_URL = "/api/llm/admin/institutional-calibration/runs";

    private static MockHttpServletRequestBuilder asAdminWithId(MockHttpServletRequestBuilder request, String id) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", id)
                .header("X-User-Roles", "ADMIN");
    }

    @Test
    @DisplayName("A read of the ADMIN requests a T07 token with its signed actor claim")
    void getProfile_adminWithUserId_requestsActorToken() throws Exception {
        // GIVEN
        clearDelegatedTokenCache(ADMIN_ID, INSTITUTIONAL_SCOPE);
        GATEWAY.stubFor(get(urlEqualTo(T07_PROFILE_URL)).willReturn(okJson("{}")));

        // WHEN
        mockMvc.perform(asAdminWithId(MockMvcRequestBuilders.get(PROFILE_PATH), ADMIN_ID))
                .andExpect(status().isOk());

        // THEN
        GATEWAY.verify(getRequestedFor(urlEqualTo(T07_PROFILE_URL))
                .withoutHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        GATEWAY.verify(postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.on_behalf_of", equalTo(ADMIN_ID))));
    }

    @Test
    @DisplayName("A write of the ADMIN requests a T07 token with its signed actor claim")
    void startRun_adminWithUserId_requestsActorToken() throws Exception {
        // GIVEN
        clearDelegatedTokenCache(ADMIN_ID, INSTITUTIONAL_SCOPE);
        GATEWAY.stubFor(post(urlEqualTo(T07_RUNS_URL))
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"run-1\",\"state\":\"QUEUED\"}")));

        // WHEN
        mockMvc.perform(asAdminWithId(MockMvcRequestBuilders.post(RUNS_PATH), ADMIN_ID))
                .andExpect(status().isAccepted());

        // THEN
        GATEWAY.verify(postRequestedFor(urlEqualTo(T07_RUNS_URL))
                .withoutHeader(DelegatedUserInterceptor.HEADER_DELEGATED_USER));
        GATEWAY.verify(postRequestedFor(urlEqualTo(TOKEN_URL))
                .withRequestBody(matchingJsonPath("$.on_behalf_of", equalTo(ADMIN_ID))));
    }

    @Test
    @DisplayName("A non-UUID identity is rejected before any T07 call")
    void getProfile_adminWithNonUuidId_returns403WithoutCallingT07() throws Exception {
        // GIVEN
        String invalidUserId = "usr-admin-1";

        // WHEN
        ResultActions result = mockMvc.perform(
                asAdminWithId(MockMvcRequestBuilders.get(PROFILE_PATH), invalidUserId));

        // THEN
        result.andExpect(status().isForbidden());
        GATEWAY.verify(0, getRequestedFor(urlEqualTo(T07_PROFILE_URL)));
    }
}
