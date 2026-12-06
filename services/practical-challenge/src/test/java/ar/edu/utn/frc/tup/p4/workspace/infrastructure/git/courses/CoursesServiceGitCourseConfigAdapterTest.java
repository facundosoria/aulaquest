package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.courses;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationTestSupport;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;

class CoursesServiceGitCourseConfigAdapterTest {

    private static final UUID ORGANIZATION = CohortOrganizationTestSupport.ORGANIZATION_ID;
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000003");

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final ServiceClientProperties properties = new ServiceClientProperties("https://gateway.test", "client", "unused");
    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private Clock testClock;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        testClock = Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC);
    }

    private CoursesServiceGitCourseConfigAdapter adapter() {
        return new CoursesServiceGitCourseConfigAdapter(builder.build(), tokens, properties,
                CohortOrganizationTestSupport.resolved());
    }

    private MockRestServiceServer bindServer() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        testClock = Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC);
        server = MockRestServiceServer.bindTo(builder).build();
        return server;
    }

    @Test
    void anExplicitOrganizationScopesTheReadWithoutDerivingItFromTheCohort() {
        UUID organization = ORGANIZATION;
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        MockRestServiceServer currentServer = bindServer();
        currentServer.expect(requestTo("https://gateway.test/api/course/course-cohorts/cohort-new/git?organization_id="
                        + organization))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"cohort-org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter configAdapter = new CoursesServiceGitCourseConfigAdapter(
                builder.build(), tokens, properties, CohortOrganizationResolver.NONE);

        assertThat(configAdapter.findByCohortId("cohort-new", organization)).isPresent();
        currentServer.verify();
        assertThatThrownBy(() -> configAdapter.findByCohortId("cohort-new", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void sendsTheCohortOrganizationBecauseCoursesScopesTheServicePrincipalByQueryParameter() {
        UUID organization = ORGANIZATION;
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        MockRestServiceServer currentServer = bindServer();
        currentServer.expect(requestTo("https://gateway.test/api/course/course-cohorts/cohort-1/git?organization_id="
                        + organization))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"cohort-org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter configAdapter = new CoursesServiceGitCourseConfigAdapter(
                builder.build(), tokens, properties, cohortId -> organization);

        assertThat(configAdapter.findByCohortId("cohort-1")).isPresent();
        currentServer.verify();
    }

    @Test
    void resolvesTheConfirmedFiveFieldCohortContractThroughTheGateway() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        MockRestServiceServer currentServer = bindServer();
        currentServer.expect(requestTo(gitUrl("cohort-1")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"cohort-org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));

        assertThat(adapter()
                .findByCohortId("cohort-1")).contains(new ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig(
                GitProviderType.GITHUB, "cohort-org", "https://api.github.com"));
        currentServer.verify();
    }

    @Test
    void requestsTheGitConfigurationScope() {
        ServiceTokenClient tokenClient = mock(ServiceTokenClient.class);
        when(tokenClient.tokenForGatewayPeer("course-service", "course.git-config.read", ORGANIZATION))
                .thenReturn("opaque");
        RestClient.Builder courseBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer courseServer = MockRestServiceServer.bindTo(courseBuilder).build();
        courseServer.expect(requestTo(gitUrl("cohort-token")))
                .andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter configAdapter = new CoursesServiceGitCourseConfigAdapter(
                courseBuilder.build(), tokenClient, properties, CohortOrganizationTestSupport.resolved());
        assertThat(configAdapter.findByCohortId("cohort-token")).isPresent();
        verify(tokenClient).tokenForGatewayPeer("course-service", "course.git-config.read", ORGANIZATION);
        courseServer.verify();
    }

    @Test
    void forbiddenResponseInvalidatesExactlyTheGitConfigurationScopeToken() {
        ServiceTokenClient tokenClient = mock(ServiceTokenClient.class);
        when(tokenClient.tokenForGatewayPeer("course-service", "course.git-config.read", ORGANIZATION))
                .thenReturn("opaque");
        RestClient.Builder courseBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer courseServer = MockRestServiceServer.bindTo(courseBuilder).build();
        courseServer.expect(requestTo(gitUrl("cohort-forbidden")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        CoursesServiceGitCourseConfigAdapter configAdapter = new CoursesServiceGitCourseConfigAdapter(
                courseBuilder.build(), tokenClient, properties, CohortOrganizationTestSupport.resolved());

        assertThatThrownBy(() -> configAdapter.findByCohortId("cohort-forbidden"))
                .isInstanceOf(ProviderAuthException.class);

        verify(tokenClient).tokenForGatewayPeer("course-service", "course.git-config.read", ORGANIZATION);
        verify(tokenClient).invalidate("course-service", "course.git-config.read", ORGANIZATION);
        org.mockito.Mockito.verifyNoMoreInteractions(tokenClient);
        courseServer.verify();
    }

    @Test
    void malformedAndUnknownProvidersFailClosedWithTypedErrors() {
        for (String body : new String[] {
                "{\"provider\":\"UNKNOWN\",\"organization\":\"org\",\"configured\":true,\"enabled\":true,\"api_base_url\":\"https://api.github.com\"}",
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"configured\":true,\"enabled\":true,\"api_base_url\":\" \"}"}) {
            RestClient.Builder clientBuilder = RestClient.builder().baseUrl("https://gateway.test");
            MockRestServiceServer currentServer = MockRestServiceServer.bindTo(clientBuilder).build();
            currentServer.expect(requestTo(gitUrl("invalid")))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            CoursesServiceGitCourseConfigAdapter invalidAdapter = adapterFor(clientBuilder.build(),
                    Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC));
            assertThatThrownBy(() -> invalidAdapter.findByCohortId("invalid"))
                    .isInstanceOf(WorkspaceNotConfiguredException.class);
            currentServer.verify();
        }

        RestClient.Builder clientBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer currentServer = MockRestServiceServer.bindTo(clientBuilder).build();
        currentServer.expect(requestTo(gitUrl("malformed")))
                .andRespond(withSuccess("{malformed", MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter malformedAdapter = adapterFor(clientBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC));
        assertThatThrownBy(() -> malformedAdapter.findByCohortId("malformed"))
                .isInstanceOf(ProviderTransientException.class);
        currentServer.verify();
    }

    @Test
    void returnsEmptyForCourseLookupAndNeverFallsBackToProperties() {
        assertThat(adapter()
                .findByCourseId("course-1")).isEmpty();
    }

    @Test
    void failsClosedForNotFoundButReportsAnExplicitConflictAsNotConfigured() {
        MockRestServiceServer currentServer = bindServer();
        currentServer.expect(requestTo(gitUrl("missing")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        CoursesServiceGitCourseConfigAdapter configAdapter = adapter();
        assertThatThrownBy(() -> configAdapter.findByCohortId("missing"))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasMessageContaining("unknown or inactive");
        currentServer.verify();

        MockRestServiceServer conflictServer = bindServer();
        conflictServer.expect(requestTo(gitUrl("unconfigured")))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        CoursesServiceGitCourseConfigAdapter conflictAdapter = adapter();
        assertThat(conflictAdapter.findByCohortId("unconfigured")).isEmpty();
        conflictServer.verify();
    }

    @Test
    void explicitConflictEvictsTheCachedConfigurationSoItCannotBeServedLater() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl("cohort-conflict")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seed = adapterFor(seedBuilder.build(), testClock);
        assertThat(seed.findByCohortId("cohort-conflict")).isPresent();
        seedServer.verify();

        RestClient.Builder conflictBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer conflictServer = MockRestServiceServer.bindTo(conflictBuilder).build();
        conflictServer.expect(requestTo(gitUrl("cohort-conflict")))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        CoursesServiceGitCourseConfigAdapter unconfigured = adapterFor(conflictBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(unconfigured, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seed, "cache"));
        assertThat(unconfigured.findByCohortId("cohort-conflict")).isEmpty();
        conflictServer.verify();

        RestClient.Builder outageBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer outageServer = MockRestServiceServer.bindTo(outageBuilder).build();
        outageServer.expect(requestTo(gitUrl("cohort-conflict")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        CoursesServiceGitCourseConfigAdapter outage = adapterFor(outageBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:02:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(outage, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seed, "cache"));
        assertThatThrownBy(() -> outage.findByCohortId("cohort-conflict"))
                .isInstanceOf(ProviderTransientException.class).hasMessageContaining("unavailable");
        outageServer.verify();
    }

    @Test
    void supportsOnlyGithubProvider() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder clientBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer currentServer = MockRestServiceServer.bindTo(clientBuilder).build();
        currentServer.expect(requestTo(gitUrl("gitlab")))
                .andRespond(withSuccess("""
                        {"provider":"GITLAB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://gitlab.example/api"}
                        """, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adapterFor(clientBuilder.build(), testClock).findByCohortId("gitlab"))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasMessageContaining("unsupported");
        currentServer.verify();
    }

    @Test
    void staleCacheFallbackIsLimitedToFiveMinutes() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl("cohort-age")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seed = adapterFor(seedBuilder.build(), testClock);
        assertThat(seed.findByCohortId("cohort-age")).isPresent();
        seedServer.verify();

        RestClient.Builder expiredBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer expiredServer = MockRestServiceServer.bindTo(expiredBuilder).build();
        expiredServer.expect(requestTo(gitUrl("cohort-age")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        CoursesServiceGitCourseConfigAdapter expired = adapterFor(expiredBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:06:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(expired, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seed, "cache"));
        assertThatThrownBy(() -> expired.findByCohortId("cohort-age"))
                .isInstanceOf(ProviderTransientException.class).hasMessageContaining("unavailable");
        expiredServer.verify();
    }

    @Test
    void usesLastKnownGoodOnlyForServerErrorsAndOnlyWhileFreshnessAllows() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        MockRestServiceServer freshServer = bindServer();
        CoursesServiceGitCourseConfigAdapter configAdapter = adapter();
        freshServer.expect(requestTo(gitUrl("cohort-cache")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"cohort-org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        assertThat(configAdapter.findByCohortId("cohort-cache")).isPresent();
        assertThat(configAdapter.findByCohortId("cohort-cache")).isPresent();
        freshServer.verify();
    }

    @Test
    void refreshesAfterFreshTtlAndFallsBackOnlyOnServerErrorsInsideStaleWindow() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder initialBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer initialServer = MockRestServiceServer.bindTo(initialBuilder).build();
        initialServer.expect(requestTo(gitUrl("cohort-lkg")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter initial = adapterFor(initialBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC));
        assertThat(initial.findByCohortId("cohort-lkg")).isPresent();
        initialServer.verify();
        Clock stale = Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC);
        RestClient.Builder staleBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer staleServer = MockRestServiceServer.bindTo(staleBuilder).build();
        CoursesServiceGitCourseConfigAdapter expiredFresh = adapterFor(staleBuilder.build(), stale);
        org.springframework.test.util.ReflectionTestUtils.setField(expiredFresh, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(initial, "cache"));
        staleServer.expect(requestTo(gitUrl("cohort-lkg")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(expiredFresh.findByCohortId("cohort-lkg")).isPresent();
        staleServer.verify();
    }

    @Test
    void staleLastKnownGoodIsRejectedAfterFiveMinutes() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder initialBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer initialServer = MockRestServiceServer.bindTo(initialBuilder).build();
        initialServer.expect(requestTo(gitUrl("cohort-expired")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter initial = adapterFor(initialBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC));
        assertThat(initial.findByCohortId("cohort-expired")).isPresent();
        initialServer.verify();
        RestClient.Builder staleBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer staleServer = MockRestServiceServer.bindTo(staleBuilder).build();
        CoursesServiceGitCourseConfigAdapter expired = adapterFor(staleBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:06:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(expired, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(initial, "cache"));
        staleServer.expect(requestTo(gitUrl("cohort-expired")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> expired.findByCohortId("cohort-expired"))
                .isInstanceOf(ProviderTransientException.class).hasMessageContaining("unavailable");
        staleServer.verify();
    }

    @Test
    void authenticationAndSemanticFailuresNeverUseStaleConfiguration() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        for (HttpStatus status : new HttpStatus[] {HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN}) {
            CoursesServiceGitCourseConfigAdapter seededAuth = seedCache("cohort-auth");
            MockRestServiceServer currentServer = bindServer();
            currentServer.expect(requestTo(gitUrl("cohort-auth")))
                    .andRespond(withStatus(status));
            CoursesServiceGitCourseConfigAdapter authAdapter = adapterFor(builder.build(),
                    Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC));
            org.springframework.test.util.ReflectionTestUtils.setField(authAdapter, "cache",
                    org.springframework.test.util.ReflectionTestUtils.getField(seededAuth, "cache"));
            assertThatThrownBy(() -> authAdapter.findByCohortId("cohort-auth"))
                    .isInstanceOf(ProviderAuthException.class);
            currentServer.verify();
        }
        org.mockito.Mockito.verify(tokens, org.mockito.Mockito.times(2))
                .invalidate("course-service", "course.git-config.read", ORGANIZATION);

        CoursesServiceGitCourseConfigAdapter seededMissing = seedCache("cohort-missing-after-cache");
        MockRestServiceServer missingServer = bindServer();
        missingServer.expect(requestTo(gitUrl("cohort-missing-after-cache")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        CoursesServiceGitCourseConfigAdapter missingAdapter = adapterFor(builder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(missingAdapter, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seededMissing, "cache"));
        assertThatThrownBy(() -> missingAdapter.findByCohortId("cohort-missing-after-cache"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        missingServer.verify();

        RestClient.Builder blankBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer blankServer = MockRestServiceServer.bindTo(blankBuilder).build();
        CoursesServiceGitCourseConfigAdapter blankAdapter = adapterFor(blankBuilder.build(), testClock);
        blankServer.expect(requestTo(gitUrl("blank-org")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":" ","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> blankAdapter.findByCohortId("blank-org"))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasMessageContaining("incomplete");
        blankServer.verify();
    }

    @Test
    void timeoutWithoutLastKnownGoodIsATypedTransientProviderFailure() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder timeoutBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer timeoutServer = MockRestServiceServer.bindTo(timeoutBuilder).build();
        timeoutServer.expect(requestTo(gitUrl("cohort-offline")))
                .andRespond(withException(new IOException("offline")));
        CoursesServiceGitCourseConfigAdapter timeoutAdapter = adapterFor(timeoutBuilder.build(), testClock);
        assertThatThrownBy(() -> timeoutAdapter.findByCohortId("cohort-offline"))
                .isInstanceOf(ProviderTransientException.class);
        timeoutServer.verify();
    }

    @Test
    void timeoutCanUseFreshLastKnownGoodButDisabledOrMalformedResponsesCannot() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl("cohort-outage")))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seedAdapter = adapterFor(seedBuilder.build(), testClock);
        assertThat(seedAdapter.findByCohortId("cohort-outage")).isPresent();
        seedServer.verify();

        RestClient.Builder timeoutBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer timeoutServer = MockRestServiceServer.bindTo(timeoutBuilder).build();
        CoursesServiceGitCourseConfigAdapter timeoutAdapter = adapterFor(timeoutBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(timeoutAdapter, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seedAdapter, "cache"));
        timeoutServer.expect(requestTo(gitUrl("cohort-outage")))
                .andRespond(withException(new IOException("offline")));
        assertThat(timeoutAdapter.findByCohortId("cohort-outage")).isPresent();
        timeoutServer.verify();

        for (String body : new String[] {
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"configured\":true,\"enabled\":false,\"api_base_url\":\"https://api.github.com\"}",
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"configured\":true,\"enabled\":true}"}) {
            RestClient.Builder invalidBuilder = RestClient.builder().baseUrl("https://gateway.test");
            MockRestServiceServer invalidServer = MockRestServiceServer.bindTo(invalidBuilder).build();
            CoursesServiceGitCourseConfigAdapter invalidAdapter = adapterFor(invalidBuilder.build(),
                    Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC));
            org.springframework.test.util.ReflectionTestUtils.setField(invalidAdapter, "cache",
                    org.springframework.test.util.ReflectionTestUtils.getField(seedAdapter, "cache"));
            invalidServer.expect(requestTo(gitUrl("cohort-outage")))
                    .andRespond(withSuccess(body, org.springframework.http.MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> invalidAdapter.findByCohortId("cohort-outage"))
                    .isInstanceOf(WorkspaceNotConfiguredException.class);
            invalidServer.verify();
        }
    }

    @Test
    void doesNotReuseAFreshConfigCachedForAnotherOrganizationOfTheSameCohort() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        java.util.concurrent.atomic.AtomicReference<UUID> organization =
                new java.util.concurrent.atomic.AtomicReference<>(ORGANIZATION);
        MockRestServiceServer currentServer = bindServer();
        currentServer.expect(requestTo(gitUrl("cohort-shared", ORGANIZATION)))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org-a","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com/a"}
                        """, MediaType.APPLICATION_JSON));
        currentServer.expect(requestTo(gitUrl("cohort-shared", OTHER_ORGANIZATION)))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org-b","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com/b"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter configAdapter = new CoursesServiceGitCourseConfigAdapter(
                builder.build(), tokens, properties, cohortId -> organization.get(), testClock,
                java.time.Duration.ofSeconds(30), java.time.Duration.ofMinutes(5));

        assertThat(configAdapter.findByCohortId("cohort-shared")).contains(
                new ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig(
                        GitProviderType.GITHUB, "org-a", "https://api.github.com/a"));

        organization.set(OTHER_ORGANIZATION);
        assertThat(configAdapter.findByCohortId("cohort-shared")).contains(
                new ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig(
                        GitProviderType.GITHUB, "org-b", "https://api.github.com/b"));
        currentServer.verify();
    }

    @Test
    void neverServesOneOrganizationsStaleConfigToAnotherOrganizationDuringAnOutage() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl("cohort-org-switch", ORGANIZATION)))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org-a","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com/a"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seed = adapterFor(seedBuilder.build(), testClock, ORGANIZATION);
        assertThat(seed.findByCohortId("cohort-org-switch")).isPresent();
        seedServer.verify();

        RestClient.Builder outageBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer outageServer = MockRestServiceServer.bindTo(outageBuilder).build();
        CoursesServiceGitCourseConfigAdapter outage = adapterFor(outageBuilder.build(),
                Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC), OTHER_ORGANIZATION);
        org.springframework.test.util.ReflectionTestUtils.setField(outage, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seed, "cache"));
        outageServer.expect(requestTo(gitUrl("cohort-org-switch", OTHER_ORGANIZATION)))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> outage.findByCohortId("cohort-org-switch"))
                .isInstanceOf(ProviderTransientException.class).hasMessageContaining("unavailable");
        outageServer.verify();
    }

    @Test
    void unresolvedCohortOrganizationFailsClosedWithoutServingAnotherOrganizationsCache() {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl("cohort-unresolved", ORGANIZATION)))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org-a","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com/a"}
                        """, MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seed = adapterFor(seedBuilder.build(), testClock, ORGANIZATION);
        assertThat(seed.findByCohortId("cohort-unresolved")).isPresent();
        seedServer.verify();

        MockRestServiceServer currentServer = bindServer();
        CoursesServiceGitCourseConfigAdapter unresolved = new CoursesServiceGitCourseConfigAdapter(
                builder.build(), tokens, properties,
                cohortId -> {
                    throw new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException();
                },
                Clock.fixed(Instant.parse("2026-10-08T12:01:00Z"), ZoneOffset.UTC),
                java.time.Duration.ofSeconds(30), java.time.Duration.ofMinutes(5));
        org.springframework.test.util.ReflectionTestUtils.setField(unresolved, "cache",
                org.springframework.test.util.ReflectionTestUtils.getField(seed, "cache"));

        assertThatThrownBy(() -> unresolved.findByCohortId("cohort-unresolved"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        currentServer.verify();
    }

    private CoursesServiceGitCourseConfigAdapter seedCache(String cohortId) {
        when(tokens.tokenForGatewayPeer(eq("course-service"), eq("course.git-config.read"), any(UUID.class)))
                .thenReturn("opaque");
        RestClient.Builder seedBuilder = RestClient.builder().baseUrl("https://gateway.test");
        MockRestServiceServer seedServer = MockRestServiceServer.bindTo(seedBuilder).build();
        seedServer.expect(requestTo(gitUrl(cohortId)))
                .andRespond(withSuccess("""
                        {"provider":"GITHUB","organization":"org","configured":true,
                         "enabled":true,"api_base_url":"https://api.github.com"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        CoursesServiceGitCourseConfigAdapter seed = adapterFor(seedBuilder.build(), testClock);
        assertThat(seed.findByCohortId(cohortId)).isPresent();
        seedServer.verify();
        return seed;
    }

    private CoursesServiceGitCourseConfigAdapter adapterFor(RestClient client, Clock clock) {
        return adapterFor(client, clock, ORGANIZATION);
    }

    private CoursesServiceGitCourseConfigAdapter adapterFor(RestClient client, Clock clock, UUID organization) {
        return new CoursesServiceGitCourseConfigAdapter(client, tokens, properties,
                cohortId -> organization, clock,
                java.time.Duration.ofSeconds(30), java.time.Duration.ofMinutes(5));
    }

    private static String gitUrl(String cohortId) {
        return gitUrl(cohortId, ORGANIZATION);
    }

    private static String gitUrl(String cohortId, UUID organization) {
        return "https://gateway.test/api/course/course-cohorts/" + cohortId + "/git?organization_id=" + organization;
    }
}
