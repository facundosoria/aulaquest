package com.utn.socialnotifications.chat.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/** How the Users directory client reports an unreachable service, an empty answer or a missing token. */
class HttpUserDirectoryClientFailuresTest {

    private static final String BASE_URL = "http://localhost:9000/api/users";

    private MockRestServiceServer server;
    private ServiceTokenProvider tokens;
    private HttpUserDirectoryClient client;
    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        final RestTemplate rest = new RestTemplate();
        server = MockRestServiceServer.bindTo(rest).ignoreExpectOrder(true).build();
        tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(any(), anyList(), any(), any())).thenReturn("tok");
        client = new HttpUserDirectoryClient(BASE_URL, "users-service", rest, 2, tokens);
    }

    @Test
    void anUnreachableServiceIsUnavailableAfterTheRetries() {
        server.expect(times(2), requestTo(startsWith(BASE_URL)))
                .andRespond(withException(new IOException("reset")));

        final UserDirectoryException failure = assertThrows(UserDirectoryException.class,
                () -> client.lookup(user, null));

        assertThat(failure.status()).isEqualTo(503);
        assertThat(failure.reason()).isEqualTo("UNAVAILABLE");
    }

    @Test
    void anEmptyAnswerIsABadGateway() {
        server.expect(requestTo(startsWith(BASE_URL))).andRespond(withSuccess());

        final UserDirectoryException failure = assertThrows(UserDirectoryException.class,
                () -> client.lookup(user, null));

        assertThat(failure.status()).isEqualTo(502);
        assertThat(failure.reason()).isEqualTo("EMPTY_RESPONSE");
    }

    @Test
    void aTokenThatCannotBeObtainedIsABadGateway() {
        when(tokens.token(any(), anyList(), any(), any())).thenThrow(new ServiceTokenUnavailableException());

        assertThat(assertThrows(UserDirectoryException.class, () -> client.lookup(user, null)).reason())
                .isEqualTo("TOKEN");
    }

    @Test
    void anUnauthorizedAnswerIsABadGateway() {
        server.expect(requestTo(startsWith(BASE_URL)))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(assertThrows(UserDirectoryException.class, () -> client.lookup(user, null)).reason())
                .isEqualTo("UPSTREAM_ERROR");
    }

    @Test
    void retriesDoNotSleepOrBlockThread() {
        final RestTemplate customRest = new RestTemplate();
        final MockRestServiceServer customServer = MockRestServiceServer.bindTo(customRest)
                .ignoreExpectOrder(true).build();
        final HttpUserDirectoryClient noSleepClient = new HttpUserDirectoryClient(
                BASE_URL, "users-service", customRest, 3, tokens);

        customServer.expect(times(3), requestTo(startsWith(BASE_URL)))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        final UserDirectoryException failure = assertThrows(UserDirectoryException.class,
                () -> noSleepClient.lookup(user, null));

        customServer.verify();
        assertThat(failure.status()).isEqualTo(502);
        assertThat(failure.reason()).isEqualTo("UPSTREAM_ERROR");
    }
}
