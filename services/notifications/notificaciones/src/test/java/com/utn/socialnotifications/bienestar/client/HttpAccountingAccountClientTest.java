package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.utn.socialnotifications.bienestar.port.AccountingAccountSnapshot;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class HttpAccountingAccountClientTest {

    private static final String BASE_URL = "http://gateway.test/api/accounting";
    private static final String AUDIENCE = "accounting-service";
    private static final String SCOPE = "accounting.account.read";
    private static final UUID ORGANIZATION = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID COURSE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID STUDENT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpAccountingAccountClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpAccountingAccountClient(BASE_URL, AUDIENCE, SCOPE, restTemplate, tokenProvider);
    }

    @Test
    void mapsThePublicAccountDetail() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(url()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {"current_lives":2,"never_lost_a_life":false,"total_lives_lost":1}
                                """));

        Optional<AccountingAccountSnapshot> result = client.accountFor(COURSE_ID, ORGANIZATION, STUDENT_ID);

        assertThat(result).contains(new AccountingAccountSnapshot(2, false, 1));
        server.verify();
    }

    @Test
    void aMissingAccountIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.accountFor(COURSE_ID, ORGANIZATION, STUDENT_ID)).isEmpty();
        server.verify();
    }

    @Test
    void aForbiddenAnswerIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client.accountFor(COURSE_ID, ORGANIZATION, STUDENT_ID)).isEmpty();
        server.verify();
    }

    @Test
    void autowiredConstructorUsesRestTemplateBuilder() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        final HttpAccountingAccountClient autowiredClient =
                new HttpAccountingAccountClient(BASE_URL, AUDIENCE, SCOPE, 1500L, builder, tokenProvider);
        assertThat(autowiredClient).isNotNull();
    }

    private static String url() {
        return BASE_URL + "/courses/" + COURSE_ID + "/accounts/" + STUDENT_ID + "/public-detail";
    }
}
