package com.utn.socialnotifications.bienestar.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * The wellbeing clients never fail the caller: a missing token, a refusal or an unreachable service
 * all read as "unknown".
 */
class BienestarClientsFailureTest {

    private static final String AUDIENCE = "aud";
    private static final String SCOPE = "scope";
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();

    private RestTemplate rest;
    private ServiceTokenProvider tokens;

    @BeforeEach
    void setUp() {
        rest = mock(RestTemplate.class);
        tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
    }

    static Stream<Arguments> clients() {
        return Stream.of(
                Arguments.of("course name", (Function<Fixture, Optional<?>>) f ->
                        new HttpCourseNameClient("http://gw/api/course/", AUDIENCE, SCOPE, f.rest(), f.tokens())
                                .courseName(COURSE, ORGANIZATION)),
                Arguments.of("max lives", (Function<Fixture, Optional<?>>) f ->
                        new HttpCourseLifeParametersClient("http://gw/api/course/", AUDIENCE, SCOPE, f.rest(),
                                f.tokens()).maxLives(COURSE, ORGANIZATION)),
                Arguments.of("attendance", (Function<Fixture, Optional<?>>) f ->
                        new HttpAttendanceSummaryClient("http://gw/api/course/", AUDIENCE, SCOPE, f.rest(),
                                f.tokens()).summary(COURSE, ORGANIZATION, STUDENT, LocalDate.of(2026, 10, 1),
                                LocalDate.of(2026, 10, 31))),
                Arguments.of("accounting", (Function<Fixture, Optional<?>>) f ->
                        new HttpAccountingAccountClient("http://gw/api/accounting/", AUDIENCE, SCOPE, f.rest(),
                                f.tokens()).accountFor(COURSE, ORGANIZATION, STUDENT)));
    }

    /**
     * The clients that turn a token failure into "unknown". The accounting client lets it reach its
     * caller, so it is left out.
     *
     * @return every client but accounting.
     */
    static Stream<Arguments> clientsThatSwallowTokenFailures() {
        return clients().filter(arguments -> !"accounting".equals(arguments.get()[0]));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clientsThatSwallowTokenFailures")
    void withoutATokenNothingIsAsked(final String name, final Function<Fixture, Optional<?>> call) {
        when(tokens.token(any(), anyList(), any(), any()))
                .thenThrow(new ServiceTokenUnavailableException());

        assertThat(call.apply(fixture())).isEmpty();
        verify(rest, never()).exchange(anyString(), any(HttpMethod.class), any(HttpEntity.class), any(Class.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    void aRefusalIsUnknownWithoutAskingForAnotherToken(final String name,
            final Function<Fixture, Optional<?>> call) {
        refuseWith(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));

        assertThat(call.apply(fixture())).isEmpty();
        verify(tokens, times(1)).token(any(), anyList(), any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    @SuppressWarnings("unchecked")
    void anUnreadableAnswerAfterARefusalIsUnknown(final String name, final Function<Fixture, Optional<?>> call) {
        when(rest.exchange(anyString(), any(HttpMethod.class), any(HttpEntity.class), any(Class.class)))
                .thenThrow(new HttpClientErrorException(HttpStatus.UNAUTHORIZED))
                .thenThrow(new RestClientException("bad json"));

        assertThat(call.apply(fixture())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    void anyOtherRefusalIsUnknown(final String name, final Function<Fixture, Optional<?>> call) {
        refuseWith(new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(call.apply(fixture())).isEmpty();
        verify(tokens, times(1)).token(any(), anyList(), any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    void anUnreachableServiceIsUnknown(final String name, final Function<Fixture, Optional<?>> call) {
        refuseWith(new ResourceAccessException("timeout"));

        assertThat(call.apply(fixture())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    void anUnreadableAnswerIsUnknown(final String name, final Function<Fixture, Optional<?>> call) {
        refuseWith(new RestClientException("bad json"));

        assertThat(call.apply(fixture())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("clients")
    void theTrailingSlashOfTheEndpointIsDropped(final String name, final Function<Fixture, Optional<?>> call) {
        refuseWith(new RestClientException("stop"));

        call.apply(fixture());

        verify(rest).exchange(argThat((String url) -> url.indexOf("//", 7) < 0),
                eq(HttpMethod.GET), any(HttpEntity.class), any(Class.class));
    }

    @Test
    void theSpringConstructorsBuildTheirOwnHttpClient() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        assertThat(new HttpCourseNameClient("http://gw", AUDIENCE, SCOPE, 100L, builder, tokens)).isNotNull();
        assertThat(new HttpCourseLifeParametersClient("http://gw", AUDIENCE, SCOPE, 100L, builder, tokens)).isNotNull();
        assertThat(new HttpAttendanceSummaryClient("http://gw", AUDIENCE, SCOPE, 100L, builder, tokens)).isNotNull();
        assertThat(new HttpAccountingAccountClient("http://gw", AUDIENCE, SCOPE, 100L, builder, tokens)).isNotNull();
    }

    @SuppressWarnings("unchecked")
    private void refuseWith(final RuntimeException failure) {
        when(rest.exchange(anyString(), any(HttpMethod.class), any(HttpEntity.class), any(Class.class)))
                .thenThrow(failure);
    }

    private Fixture fixture() {
        return new Fixture(rest, tokens);
    }

    /**
     * What every client is built from.
     *
     * @param rest HTTP client.
     * @param tokens service token provider.
     */
    record Fixture(RestTemplate rest, ServiceTokenProvider tokens) {
    }
}
