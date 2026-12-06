package com.utn.socialnotifications.notifications.terms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import java.io.IOException;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/** The active-ids reader fails loudly when tpi-users cannot answer, so terms are never sent half-way. */
class HttpActiveUserDirectoryFailuresTest {

    private static final String URL = "http://users.test/api/users/directory/active-ids";

    private MockRestServiceServer server;
    private ServiceTokenProvider tokens;
    private HttpActiveUserDirectory directory;

    @BeforeEach
    void setUp() {
        final RestTemplate rest = new RestTemplate();
        server = MockRestServiceServer.bindTo(rest).build();
        tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(any(), anyList(), any(), any())).thenReturn("tok");
        directory = new HttpActiveUserDirectory(URL, "users-service", rest, 2, tokens);
    }

    @Test
    void anUnreachableServiceFailsAfterTheRetries() {
        server.expect(times(2), requestTo(Matchers.startsWith(URL))).andRespond(withException(new IOException("x")));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 100));
    }

    @Test
    void anEmptyAnswerFails() {
        server.expect(requestTo(Matchers.startsWith(URL))).andRespond(withSuccess(" ", null));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 100));
    }

    @Test
    void anUnauthorizedAnswerFails() {
        server.expect(requestTo(Matchers.startsWith(URL))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 100));
    }

    @Test
    void theSpringConstructorBuildsItsOwnClient() {
        assertThat(new HttpActiveUserDirectory(URL, "users-service", 100L, 1,
                new RestTemplateBuilder(), tokens).isConfigured()).isTrue();
    }

    @Test
    void retriesDoNotSleepOrBlockThread() {
        final RestTemplate customRest = new RestTemplate();
        final MockRestServiceServer customServer = MockRestServiceServer.bindTo(customRest)
                .ignoreExpectOrder(true).build();
        final HttpActiveUserDirectory noSleepDir = new HttpActiveUserDirectory(
                URL, "users-service", customRest, 3, tokens);

        customServer.expect(times(3), requestTo(Matchers.startsWith(URL)))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(ActiveUserDirectoryException.class, () -> noSleepDir.fetch(0, 100));
        customServer.verify();
    }
}
