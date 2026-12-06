package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeAttemptLimiter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialConfiguration;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Media negotiation and challenge binding of the one-use bootstrap exchange. The
 * default JSON answer is unchanged; an explicit {@code Accept: text/plain} asks
 * for the bearer alone and needs the emitted challenge id, checked before the
 * secret leaves the server.
 */
@WebMvcTest(controllers = TeacherGitBootstrapExchangeController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, TeacherGitCredentialConfiguration.class})
@TestPropertySource(properties = "app.teacher-git.base-url=https://practicos.example.test")
class TeacherGitBootstrapExchangeNegotiationTest {

    private static final String EXCHANGE = "/api/practical-challenge/git-local/bootstrap/exchange";

    private static final String CHALLENGE = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";

    private static final String BOOTSTRAP = "one-use-code";

    private static final String BEARER = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFG";

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeacherGitCredentialService service;

    @MockitoBean
    private TeacherGitExchangeAttemptLimiter limiter;

    @MockitoBean
    private TeacherGitSourceResolver sourceResolver;

    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void explicitTextPlainReturnsOnlyTheBearerWithoutJsonOrCaching() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        String body = mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).isEqualTo(BEARER)
                .matches("[A-Za-z0-9_-]{43}")
                .doesNotContain("\n", "\r", "{", "}", "authorization_id", "challenge_id", "expires_at",
                        "bearer_token");
        verify(limiter).acquire("10.0.0.1");
        verifyNoMoreInteractions(limiter);
        verify(service).exchange(BOOTSTRAP, CHALLENGE);
    }

    @Test
    void textPlainWithoutChallengeIdIsRejectedBeforeTheExchange() throws Exception {
        givenSource();

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, null))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teacher-git-challenge-id-required"));

        verify(limiter).acquire("10.0.0.1");
        verify(service, never()).exchange(any(), any());
    }

    @Test
    void textPlainWithMalformedChallengeIdIsRejectedBeforeTheExchange() throws Exception {
        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, "not-a-uuid"))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(limiter, service);
    }

    @Test
    void textPlainWithMismatchedChallengeNeverReturnsTheBearer() throws Exception {
        givenSource();
        when(service.exchange(BOOTSTRAP, CHALLENGE)).thenThrow(new TeacherGitBootstrapInvalidException());

        String body = mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teacher-git-bootstrap-invalid"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(BEARER);
        verify(service).exchange(BOOTSTRAP, CHALLENGE);
        verify(limiter).acquire("10.0.0.1");
    }

    @Test
    void textPlainWithZeroQualityIsRejectedWithoutConsumingTheBootstrap() throws Exception {
        givenSource();

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "text/plain;q=0"))
                .andExpect(status().isNotAcceptable());

        verify(limiter).acquire("10.0.0.1");
        verify(service, never()).exchange(any(), any());
    }

    @Test
    void jsonWinsWhenItsQualityIsHigherThanTextPlain() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "application/json;q=1, text/plain;q=.5"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
    }

    @Test
    void jsonStaysSelectedWhenTextPlainHasZeroQuality() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "application/json;q=1, text/plain;q=0"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
    }

    @Test
    void wildcardWithHigherQualityKeepsJson() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "text/plain;q=.1, */*;q=.9"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
    }

    @Test
    void textPlainWinsWhenItsQualityIsHigherThanWildcard() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        String body = mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "text/plain;q=.9, */*;q=.1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).isEqualTo(BEARER);
    }

    @Test
    void explicitJsonRefusalIsNotRevivedByWildcard() throws Exception {
        givenSource();

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "application/json;q=0, */*;q=1"))
                .andExpect(status().isNotAcceptable());

        verify(limiter).acquire("10.0.0.1");
        verify(service, never()).exchange(any(), any());
    }

    @Test
    void invalidQualityIsRejectedBeforeTheExchange() throws Exception {
        givenSource();

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "text/plain;q=2"))
                .andExpect(status().isNotAcceptable());

        verify(limiter).acquire("10.0.0.1");
        verify(service, never()).exchange(any(), any());
    }

    @Test
    void explicitJsonQualityWinsOverWildcard() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, "application/json;q=.5, */*;q=1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
    }

    @Test
    void textPlainWithAnInvalidBootstrapNeverReturnsTheBearer() throws Exception {
        givenSource();
        when(service.exchange(BOOTSTRAP, CHALLENGE)).thenThrow(new TeacherGitBootstrapInvalidException());

        String body = mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(BEARER);
    }

    @Test
    void textPlainKeepsTheSameRateLimitAndRetryAfter() throws Exception {
        givenSource();
        doThrow(new TeacherGitExchangeRateLimitedException(7)).when(limiter).acquire("10.0.0.1");

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.TEXT_PLAIN_VALUE))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"));

        verifyNoInteractions(service);
    }

    @Test
    void defaultJsonStaysJsonForAbsentWildcardAndJsonAccept() throws Exception {
        givenSource();
        givenIssuedFor(null, CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, null)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, null))
                        .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, null))
                        .header(HttpHeaders.ACCEPT, MediaType.ALL_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bearer_token").value(BEARER));

        verify(service, times(3)).exchange(BOOTSTRAP, null);
    }

    @Test
    void jsonAcceptsAnOptionalMatchingChallengeId() throws Exception {
        givenSource();
        givenIssuedFor(CHALLENGE);

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bearer_token").value(BEARER));
    }

    @Test
    void jsonNeverReturnsTheBearerWhenTheOptionalChallengeIdMismatches() throws Exception {
        givenSource();
        when(service.exchange(BOOTSTRAP, CHALLENGE)).thenThrow(new TeacherGitBootstrapInvalidException());

        String body = mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teacher-git-bootstrap-invalid"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(BEARER);
        verify(service).exchange(BOOTSTRAP, CHALLENGE);
    }

    @Test
    void jsonRejectsAMalformedOptionalChallengeIdBeforeTheExchange() throws Exception {
        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, "not-a-uuid")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(limiter, service);
    }

    @Test
    void unsupportedMediaIsRejectedBeforeTheBootstrapIsConsumed() throws Exception {
        givenSource();

        mockMvc.perform(exchangeWith(requestJson(BOOTSTRAP, CHALLENGE))
                        .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_XML_VALUE))
                .andExpect(status().isNotAcceptable());

        verify(limiter).acquire("10.0.0.1");
        verify(service, never()).exchange(any(), any());
    }

    private void givenSource() {
        when(sourceResolver.resolve(any())).thenReturn("10.0.0.1");
    }

    private void givenIssuedFor(String challengeId) {
        givenIssuedFor(challengeId, challengeId);
    }

    private void givenIssuedFor(String requestedChallengeId, String issuedChallengeId) {
        when(service.exchange(BOOTSTRAP, requestedChallengeId)).thenReturn(new TeacherGitBootstrapExchange(
                UUID.randomUUID(), issuedChallengeId, BEARER, NOW.plusSeconds(3600)));
    }

    private static MockHttpServletRequestBuilder exchangeWith(String json) {
        return post(EXCHANGE).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static String requestJson(String bootstrapCode, String challengeId) {
        return challengeId == null
                ? "{\"bootstrap_code\":\"" + bootstrapCode + "\"}"
                : "{\"bootstrap_code\":\"" + bootstrapCode + "\",\"challenge_id\":\"" + challengeId + "\"}";
    }
}
