package com.utn.socialnotifications.chat.directory;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Unit test suite for {@link HttpUserDirectoryClient}.
 */
@DisplayName("HU3/5 / T04 - Users directory HTTP client")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class HttpUserDirectoryClientTest {

    private static final String BASE_URL = "http://localhost:9000/api/users";
    private static final String AUDIENCE = "users-service";
    private static final String TOKEN = "tok";

    private RestTemplate restTemplate;
    private MockRestServiceServer mockServer;
    private ServiceTokenProvider tokenProvider;
    private HttpUserDirectoryClient client;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        mockServer = MockRestServiceServer.createServer(restTemplate);
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(anyString(), anyCollection(), isNull(), any())).thenReturn(TOKEN);
        client = new HttpUserDirectoryClient(BASE_URL, AUDIENCE, restTemplate, 3, tokenProvider);
        objectMapper = new ObjectMapper();
    }

    private static final UUID ORG = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    @DisplayName("search authenticates with a bearer token and parses a page")
    void searchParsesPage() throws Exception {
        final DirectoryEntry entry = new DirectoryEntry(UUID.randomUUID(), "Ada", "Lovelace",
                "Ada Lovelace", "123", "ada@example.com", "STUDENT", "ACTIVE");
        final DirectorySearchPage page = new DirectorySearchPage(List.of(entry), 0, 20, 1, 1);

        mockServer.expect(requestTo(BASE_URL + "/search?q=ada&page=0&size=20&organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(headerDoesNotExist("X-Organization-Id"))
                .andRespond(withSuccess(objectMapper.writeValueAsString(page), MediaType.APPLICATION_JSON));

        final DirectorySearchPage result = client.search("ada", 0, 20, ORG);

        mockServer.verify();
        assertEquals(1, result.content().size());
        assertEquals("Ada Lovelace", result.content().get(0).fullName());
        assertEquals("STUDENT", result.content().get(0).role());
        assertEquals(1, result.totalElements());
    }

    @Test
    @DisplayName("lookup parses one account")
    void lookupParsesAccount() throws Exception {
        final UUID id = UUID.randomUUID();
        final DirectoryLookup account = new DirectoryLookup(id, "PROFESSOR", "ACTIVE",
                "Mario", "Diaz", "Mario Diaz");

        mockServer.expect(requestTo(BASE_URL + "/lookup/" + id + "?organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(objectMapper.writeValueAsString(account), MediaType.APPLICATION_JSON));

        final DirectoryLookup result = client.lookup(id, ORG);

        mockServer.verify();
        assertEquals(id, result.userId());
        assertEquals("PROFESSOR", result.role());
        assertTrue(result.active());
    }

    @Test
    @DisplayName("lookup of an unknown account raises UserNotFoundException on 404")
    void lookupMissing() {
        final UUID id = UUID.randomUUID();
        mockServer.expect(requestTo(BASE_URL + "/lookup/" + id + "?organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThrows(UserNotFoundException.class, () -> client.lookup(id, ORG));
        mockServer.verify();
    }

    @Test
    @DisplayName("byIds posts the id list and parses the entries")
    void byIdsParsesEntries() throws Exception {
        final UUID found = UUID.randomUUID();
        final UUID missing = UUID.randomUUID();
        final DirectoryBatchEntry[] entries = {
                new DirectoryBatchEntry(found, true, "Ana", "Lopez", "STUDENT", "ACTIVE"),
                new DirectoryBatchEntry(missing, false, null, null, null, null)};

        mockServer.expect(requestTo(BASE_URL + "/by-ids?organization_id=" + ORG))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(objectMapper.writeValueAsString(entries), MediaType.APPLICATION_JSON));

        final List<DirectoryBatchEntry> result = client.byIds(List.of(found, missing), ORG);

        mockServer.verify();
        assertEquals(2, result.size());
        assertTrue(result.get(0).found());
        assertEquals("Ana", result.get(0).firstNames());
        assertTrue(!result.get(1).found());
    }

    @Test
    @DisplayName("byIds asserts the organization with the P9 query parameter, not the stripped header")
    void byIdsIncludesOrganizationContext() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        DirectoryBatchEntry[] entries = {
                new DirectoryBatchEntry(userId, true, "Ana", "Lopez", "STUDENT", "ACTIVE")};

        mockServer.expect(requestTo(BASE_URL + "/by-ids?organization_id=" + organizationId))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(headerDoesNotExist(IdentityHeaders.ORGANIZATION_ID))
                .andRespond(withSuccess(objectMapper.writeValueAsString(entries), MediaType.APPLICATION_JSON));

        List<DirectoryBatchEntry> result = client.byIds(List.of(userId), organizationId);

        assertEquals(1, result.size());
        assertTrue(result.get(0).found());
        mockServer.verify();
    }

    @Test
    @DisplayName("a wrong scope (403) is a configuration fault and is not retried")
    void wrongScope() {
        mockServer.expect(ExpectedCount.once(), requestTo(BASE_URL + "/search?q=ada&page=0&size=20&organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        final UserDirectoryException exception = assertThrows(UserDirectoryException.class,
                () -> client.search("ada", 0, 20, ORG));
        assertEquals(HttpStatus.FORBIDDEN.value(), exception.status());
        assertEquals("SCOPE", exception.reason());
        mockServer.verify();
    }

    @Test
    @DisplayName("the token is issued for the organization of the call and a 401 is not retried")
    void unauthorizedIsNotRetriedAndTheTokenCarriesTheOrganization() {
        mockServer.expect(ExpectedCount.once(),
                        requestTo(BASE_URL + "/search?q=ada&page=0&size=20&organization_id=" + ORG))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        final UserDirectoryException exception = assertThrows(UserDirectoryException.class,
                () -> client.search("ada", 0, 20, ORG));

        assertEquals(HttpStatus.BAD_GATEWAY.value(), exception.status());
        verify(tokenProvider).token(AUDIENCE, List.of(HttpUserDirectoryClient.SCOPE_SEARCH), null, ORG);
        mockServer.verify();
    }

    @Test
    @DisplayName("a rejected term (400) is surfaced without retrying")
    void badRequest() {
        mockServer.expect(ExpectedCount.once(), requestTo(BASE_URL + "/search?q=a&page=0&size=20&organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        final UserDirectoryException exception = assertThrows(UserDirectoryException.class,
                () -> client.search("a", 0, 20, ORG));
        assertEquals(HttpStatus.BAD_REQUEST.value(), exception.status());
        assertEquals("BAD_REQUEST", exception.reason());
        mockServer.verify();
    }

    @Test
    @DisplayName("a server error is retried and then surfaced as 502")
    void serverErrorRetries() {
        mockServer.expect(ExpectedCount.times(3), requestTo(BASE_URL + "/search?q=ada&page=0&size=20&organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        final UserDirectoryException exception = assertThrows(UserDirectoryException.class,
                () -> client.search("ada", 0, 20, ORG));
        assertEquals(HttpStatus.BAD_GATEWAY.value(), exception.status());
        assertEquals("UPSTREAM_ERROR", exception.reason());
        mockServer.verify();
    }

    @Test
    @DisplayName("a rate limit is retried and then surfaced as 429")
    void rateLimited() {
        mockServer.expect(ExpectedCount.times(3), requestTo(BASE_URL + "/search?q=ada&page=0&size=20&organization_id=" + ORG))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        final UserDirectoryException exception = assertThrows(UserDirectoryException.class,
                () -> client.search("ada", 0, 20, ORG));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS.value(), exception.status());
        assertEquals("RATE_LIMITED", exception.reason());
        mockServer.verify();
    }

    @Test
    @DisplayName("autowired constructor builds client with RestTemplateBuilder")
    void autowiredConstructorUsesRestTemplateBuilder() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        final HttpUserDirectoryClient autowiredClient =
                new HttpUserDirectoryClient(BASE_URL, AUDIENCE, 1500L, 3, builder, tokenProvider);
        org.assertj.core.api.Assertions.assertThat(autowiredClient).isNotNull();
    }
}
