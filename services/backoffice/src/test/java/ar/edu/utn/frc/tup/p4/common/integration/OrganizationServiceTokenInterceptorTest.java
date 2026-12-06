package ar.edu.utn.frc.tup.p4.common.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit coverage of the organization assertion sent to a tenant route of the Gateway. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Organization service token interceptor")
class OrganizationServiceTokenInterceptorTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.teaching-membership.read";
    private static final String TOKEN_FOR_ORGANIZATION = "token-asserting-organization";
    private static final String PLAIN_TOKEN = "plain-token";

    @Mock
    private ServiceTokenProvider tokenProvider;

    @Mock
    private ClientHttpRequestExecution execution;

    @Test
    @DisplayName("A call with organization_id asks for a token that asserts that organization")
    void intercept_withOrganizationQuery_requestsTokenForThatOrganization() throws Exception {
        // GIVEN
        UUID organization = UUID.randomUUID();
        OrganizationServiceTokenInterceptor interceptor =
                new OrganizationServiceTokenInterceptor(tokenProvider, AUDIENCE, SCOPE);
        MockClientHttpRequest request = requestTo("/course-cohorts/c/teaching-memberships/u?organization_id="
                + organization);
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, organization)).thenReturn(TOKEN_FOR_ORGANIZATION);
        when(execution.execute(any(), any())).thenReturn(okResponse());

        // WHEN
        interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertThat(request.getHeaders().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN_FOR_ORGANIZATION);
        verify(tokenProvider).tokenForOrganization(AUDIENCE, SCOPE, organization);
    }

    @Test
    @DisplayName("A call without organization_id keeps the plain service token")
    void intercept_withoutOrganizationQuery_requestsPlainToken() throws Exception {
        // GIVEN
        OrganizationServiceTokenInterceptor interceptor =
                new OrganizationServiceTokenInterceptor(tokenProvider, AUDIENCE, SCOPE);
        MockClientHttpRequest request = requestTo("/course-cohorts/c/teaching-memberships/u");
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn(PLAIN_TOKEN);
        when(execution.execute(any(), any())).thenReturn(okResponse());

        // WHEN
        interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertThat(request.getHeaders().getFirst("Authorization")).isEqualTo("Bearer " + PLAIN_TOKEN);
        verify(tokenProvider, never()).tokenForOrganization(any(), any(), any());
    }

    @Test
    @DisplayName("A malformed organization_id is not asserted and the plain token goes out")
    void intercept_withMalformedOrganizationQuery_requestsPlainToken() throws Exception {
        // GIVEN
        OrganizationServiceTokenInterceptor interceptor =
                new OrganizationServiceTokenInterceptor(tokenProvider, AUDIENCE, SCOPE);
        MockClientHttpRequest request = requestTo("/course-cohorts/c/teaching-memberships/u?organization_id=nope");
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn(PLAIN_TOKEN);
        when(execution.execute(any(), any())).thenReturn(okResponse());

        // WHEN
        interceptor.intercept(request, new byte[0], execution);

        // THEN
        verify(tokenProvider, never()).tokenForOrganization(any(), any(), any());
        verify(tokenProvider).tokenFor(eq(AUDIENCE), eq(SCOPE));
    }

    @Test
    @DisplayName("A 401 renews the organization token once and retries with the new one")
    void intercept_unauthorizedThenOk_renewsOrganizationTokenOnceAndRetries() throws Exception {
        // GIVEN
        UUID organization = UUID.randomUUID();
        OrganizationServiceTokenInterceptor interceptor =
                new OrganizationServiceTokenInterceptor(tokenProvider, AUDIENCE, SCOPE);
        MockClientHttpRequest request = requestTo("/course-cohorts/c/teaching-memberships/u?organization_id="
                + organization);
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, organization))
                .thenReturn("tok-old", "tok-new");
        when(execution.execute(any(), any()))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.UNAUTHORIZED), okResponse());

        // WHEN
        ClientHttpResponse response = interceptor.intercept(request, new byte[0], execution);

        // THEN
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(request.getHeaders().getFirst("Authorization")).isEqualTo("Bearer tok-new");
        verify(tokenProvider).invalidateForOrganization(AUDIENCE, SCOPE, organization);
        verify(tokenProvider, times(2)).tokenForOrganization(AUDIENCE, SCOPE, organization);
        verify(execution, times(2)).execute(any(), any());
    }

    private static MockClientHttpRequest requestTo(String pathAndQuery) {
        return new MockClientHttpRequest(org.springframework.http.HttpMethod.GET,
                URI.create("http://gateway/api/course" + pathAndQuery));
    }

    private static ClientHttpResponse okResponse() {
        return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
    }
}
