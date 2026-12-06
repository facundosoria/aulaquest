package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.VerifiedGitHubInstallation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract of the App-owned installation verification used by Courses. */
@WebMvcTest(controllers = GitHubInstallationVerificationController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
class GitHubInstallationVerificationControllerTest {

    private static final String PATH = "/api/practical-challenge/internal/github/app-installations";

    private static final String VERIFY_SCOPE = "practical-challenge.github.installation.verify";

    private static final String ORGANIZATION_ID = "11111111-1111-4111-8111-111111111111";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GitHubInstallationTokenProvider tokenProvider;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter and the method security rule run end to end.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void returnsExactlyTheVerifiedInstallationFields() throws Exception {
        when(tokenProvider.verifyInstallation(123456789L))
                .thenReturn(new VerifiedGitHubInstallation(123456789L, "canonical-organization", "Organization"));

        String body = mockMvc.perform(get(PATH + "/123456789").headers(service()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.organization").value("canonical-organization"))
                .andExpect(jsonPath("$.target_type").value("Organization"))
                .andReturn().getResponse().getContentAsString();

        JsonNode response = JsonMapper.builder().build().readTree(body);
        assertThat(response.propertyNames())
                .containsExactlyInAnyOrder("installation_id", "organization", "target_type");
        assertThat(response.get("installation_id").asLong()).isEqualTo(123456789L);
        assertThat(body).doesNotContain("token", "jwt", "private_key", "repositories");
        verify(tokenProvider).verifyInstallation(123456789L);
    }

    @ParameterizedTest
    @MethodSource("acceptedInstallationIds")
    void acceptsLeadingZerosAndTheLargestPositiveLong(String rawInstallationId, long expectedId) {
        when(tokenProvider.verifyInstallation(expectedId))
                .thenReturn(new VerifiedGitHubInstallation(expectedId, "canonical-organization", "Organization"));

        var response = plainController().verifyInstallation(rawInstallationId);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().installationId()).isEqualTo(expectedId);
        verify(tokenProvider).verifyInstallation(expectedId);
    }

    @ParameterizedTest
    @MethodSource("acceptedInstallationIds")
    void acceptsLeadingZerosAndTheLargestPositiveLongOverHttp(String rawInstallationId, long expectedId)
            throws Exception {
        when(tokenProvider.verifyInstallation(expectedId))
                .thenReturn(new VerifiedGitHubInstallation(expectedId, "canonical-organization", "Organization"));

        String body = mockMvc.perform(get(PATH + "/" + rawInstallationId).headers(service()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonMapper.builder().build().readTree(body).get("installation_id").asLong())
                .isEqualTo(expectedId);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "0", "-0", "+0", "-1", "-42", "+1", "+42", "abc", "1.5", "1e3",
            "0x10", " 1", "1 ", "+", "--1", "1_000", "99999999999999999999", "9223372036854775808",
            "-9223372036854775809", "\u0661\u0662\u0663", "\uFF11\uFF12\uFF13", "\u00B9\u00B2\u00B3"})
    void everyInvalidInstallationIdIsRejectedBeforeTheProvider(String installationId) {
        assertThatThrownBy(() -> plainController().verifyInstallation(installationId))
                .isInstanceOfSatisfying(GitHubInstallationVerificationException.class,
                        exception -> assertThat(exception.reason()).isEqualTo(Reason.INSTALLATION_ID_INVALID));
        verifyNoInteractions(tokenProvider);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "-42", "+1", "+42", "abc", "1.5", "1e3", "0x10",
            "99999999999999999999", "9223372036854775808", "\u0661\u0662\u0663", "\uFF11\uFF12\uFF13"})
    void everyInvalidPathIdIsA400WithTheExactWireCode(String installationId) throws Exception {
        mockMvc.perform(get(PATH + "/" + installationId).headers(service()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("installation_id_invalid"));

        verifyNoInteractions(tokenProvider);
    }

    @ParameterizedTest
    @MethodSource("providerFailures")
    void everyProviderOutcomeKeepsItsDocumentedStatusAndWireCode(Reason reason, HttpStatus expectedStatus,
            String wireCode, String retryAfter) throws Exception {
        GitHubInstallationVerificationException failure = retryAfter == null
                ? new GitHubInstallationVerificationException(reason)
                : new GitHubInstallationVerificationException(reason, retryAfter);
        when(tokenProvider.verifyInstallation(42L)).thenThrow(failure);

        var request = get(PATH + "/42").headers(service());
        var result = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus.value()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(wireCode));

        if (retryAfter != null) {
            result.andExpect(header().string(HttpHeaders.RETRY_AFTER, retryAfter));
        }
        verify(tokenProvider).verifyInstallation(42L);
    }

    private static Stream<Arguments> acceptedInstallationIds() {
        return Stream.of(
                Arguments.of("123", 123L),
                Arguments.of("000123", 123L),
                Arguments.of("9223372036854775807", Long.MAX_VALUE));
    }

    private static Stream<Arguments> providerFailures() {
        return Stream.of(
                Arguments.of(Reason.INSTALLATION_NOT_FOUND_FOR_APP, HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app", null),
                Arguments.of(Reason.INSTALLATION_TARGET_NOT_ORGANIZATION, HttpStatus.UNPROCESSABLE_ENTITY,
                        "installation_target_not_organization", null),
                Arguments.of(Reason.GITHUB_INSTALLATION_RESPONSE_INVALID, HttpStatus.BAD_GATEWAY,
                        "github_installation_response_invalid", null),
                Arguments.of(Reason.GITHUB_APP_AUTHENTICATION_FAILED, HttpStatus.SERVICE_UNAVAILABLE,
                        "github_app_authentication_failed", null),
                Arguments.of(Reason.GITHUB_RATE_LIMITED, HttpStatus.SERVICE_UNAVAILABLE,
                        "github_rate_limited", "120"),
                Arguments.of(Reason.GITHUB_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE,
                        "github_unavailable", null));
    }

    private GitHubInstallationVerificationController plainController() {
        return new GitHubInstallationVerificationController(tokenProvider);
    }

    private static HttpHeaders service() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "courses-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS," + VERIFY_SCOPE);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }
}
