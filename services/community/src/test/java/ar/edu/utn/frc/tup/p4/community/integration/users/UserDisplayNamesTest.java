package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class UserDisplayNamesTest {

    private static final Duration TTL = Duration.ofMinutes(50);
    private static final String GATEWAY = "http://gateway.test";

    private final AtomicLong nanos = new AtomicLong();
    private UsersClient users;
    private UserDisplayNames names;

    @BeforeEach
    void setUp() {
        authenticate(TestOrganizations.ORGANIZATION_ID);
        users = mock(UsersClient.class);
        names = new UserDisplayNames(users, TTL, nanos::get);
        when(users.miniProfilesByIds(anyList(), any())).thenAnswer(call -> foundRows(call.getArgument(0)));
        when(users.usersByIds(anyList(), any())).thenAnswer(call -> activeRows(call.getArgument(0)));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // --- Names and avatars from the batch (HU-C5.2) -----------------------------------------

    @Test
    void activeAuthorsShowNameAndAvatarFromTheBatch() {
        final UUID ana = UUID.randomUUID();
        when(users.miniProfilesByIds(eq(List.of(ana)), any())).thenReturn(List.of(
                new MiniProfileByIdRow(ana, true, "Ana María", "López", "anal", "https://garage.test/a?sig=1")));

        assertThat(names.resolve(List.of(ana)))
                .containsExactly(Map.entry(ana, new AuthorSummary("Ana María López", "https://garage.test/a?sig=1")));
        verify(users, never()).usersByIds(anyList(), any());
    }

    @Test
    void notFoundIdsAskTheDirectoryToTellUnknownFromDeactivated() {
        final UUID ana = UUID.randomUUID();
        final UUID gone = UUID.randomUUID();
        final UUID deactivated = UUID.randomUUID();
        final UUID pending = UUID.randomUUID();
        when(users.miniProfilesByIds(eq(List.of(ana, gone, deactivated, pending)), any())).thenReturn(List.of(
                new MiniProfileByIdRow(ana, true, "Ana", "López", null, "https://garage.test/a"),
                notFound(gone), notFound(deactivated), notFound(pending)));
        when(users.usersByIds(eq(List.of(gone, deactivated, pending)), any())).thenReturn(List.of(
                new UserByIdResponse(gone, false, null, null, null),
                new UserByIdResponse(deactivated, true, "Bea", "Ruiz", "DEACTIVATED"),
                new UserByIdResponse(pending, true, "Ciro", "Paz", "PENDING_COURSE")));

        assertThat(names.resolve(List.of(ana, gone, deactivated, pending))).containsOnly(
                Map.entry(ana, new AuthorSummary("Ana López", "https://garage.test/a")),
                Map.entry(gone, AuthorSummary.named("Usuario desconocido")),
                Map.entry(deactivated, AuthorSummary.named("Usuario desactivado")),
                Map.entry(pending, AuthorSummary.named("Usuario desactivado")));
        verify(users, times(1)).usersByIds(eq(List.of(gone, deactivated, pending)), any());
    }

    @Test
    void aFoundRowWithBlankNamesFallsBackToUsuarioAndKeepsItsAvatar() {
        final UUID blank = UUID.randomUUID();
        when(users.miniProfilesByIds(eq(List.of(blank)), any())).thenReturn(List.of(
                new MiniProfileByIdRow(blank, true, null, " ", null, "https://garage.test/b")));

        assertThat(names.resolve(List.of(blank)))
                .containsExactly(Map.entry(blank, new AuthorSummary("Usuario", "https://garage.test/b")));
    }

    // --- Names only, when the batch is not available (HU-C5.1 rules) -----------------------

    @Test
    void aFailingBatchFallsBackToDirectoryNamesWithoutAvatars() {
        final List<UUID> authors = ids(2);
        when(users.miniProfilesByIds(anyList(), any())).thenThrow(forbidden());

        assertThat(names.resolve(authors)).containsOnly(
                Map.entry(authors.get(0), AuthorSummary.named(nameOf(authors.get(0)))),
                Map.entry(authors.get(1), AuthorSummary.named(nameOf(authors.get(1)))));
        verify(users, times(1)).usersByIds(eq(authors), any());
    }

    @Test
    void unknownIdsAndAccountsThatAreNotActiveGetPlaceholders() {
        final UUID gone = UUID.randomUUID();
        final UUID deactivated = UUID.randomUUID();
        final UUID pending = UUID.randomUUID();
        final UUID blank = UUID.randomUUID();
        when(users.miniProfilesByIds(anyList(), any())).thenThrow(forbidden());
        when(users.usersByIds(eq(List.of(gone, deactivated, pending, blank)), any())).thenReturn(List.of(
                new UserByIdResponse(gone, false, null, null, null),
                new UserByIdResponse(deactivated, true, "Bea", "Ruiz", "DEACTIVATED"),
                new UserByIdResponse(pending, true, "Ciro", "Paz", "PENDING_COURSE"),
                new UserByIdResponse(blank, true, null, " ", "ACTIVE")));

        assertThat(names.resolve(List.of(gone, deactivated, pending, blank))).containsOnly(
                Map.entry(gone, AuthorSummary.named("Usuario desconocido")),
                Map.entry(deactivated, AuthorSummary.named("Usuario desactivado")),
                Map.entry(pending, AuthorSummary.named("Usuario desactivado")),
                Map.entry(blank, AuthorSummary.named("Usuario")));
    }

    @Test
    void namesFromTheFallbackAreCachedUntilTheTtlEnds() {
        final List<UUID> authors = ids(2);
        when(users.miniProfilesByIds(anyList(), any())).thenThrow(forbidden());

        names.resolve(authors);
        names.resolve(authors);

        verify(users, times(1)).miniProfilesByIds(eq(authors), any());
        verify(users, times(1)).usersByIds(eq(authors), any());
    }

    // --- One call per page, only for what the cache misses ----------------------------------

    @Test
    void twentyItemsByEightAuthorsMakeOneCallWithTheEightIds() {
        final List<UUID> authors = ids(8);
        final List<UUID> page = new ArrayList<>();
        IntStream.range(0, 20).forEach(i -> page.add(authors.get(i % authors.size())));
        page.add(null);

        final Map<UUID, AuthorSummary> resolved = names.resolve(page);

        assertThat(resolved).hasSize(8).containsKeys(authors.toArray(UUID[]::new));
        assertThat(resolved.values()).allSatisfy(author -> assertThat(author.avatarUrl()).isNotNull());
        verify(users, times(1)).miniProfilesByIds(eq(authors), any());
        verify(users, never()).usersByIds(anyList(), any());
    }

    @Test
    void cachedAuthorsSkipTheNetworkUntilTheTtlEnds() {
        final List<UUID> authors = ids(3);
        names.resolve(authors);
        nanos.addAndGet(TTL.minusSeconds(1).toNanos());

        assertThat(names.resolve(authors)).hasSize(3);
        verify(users, times(1)).miniProfilesByIds(anyList(), any());

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        names.resolve(authors);
        verify(users, times(2)).miniProfilesByIds(eq(authors), any());
    }

    @Test
    void displayNamesOutsideTupAreResolvedAndCachedPerOrganization() {
        final UUID author = UUID.randomUUID();
        final UUID firstOrganization = UUID.randomUUID();
        final UUID secondOrganization = UUID.randomUUID();
        final UserDisplayNames scopedNames = new UserDisplayNames(
                users, TTL, nanos::get, new OrganizationPolicy());
        when(users.miniProfilesByIds(eq(List.of(author)), any())).thenReturn(
                List.of(new MiniProfileByIdRow(author, true, "First", "Org", null, null)),
                List.of(new MiniProfileByIdRow(author, true, "Second", "Org", null, null)));

        try {
            authenticate(firstOrganization);
            assertThat(scopedNames.resolve(List.of(author)).get(author).displayName()).isEqualTo("First Org");
            authenticate(secondOrganization);
            assertThat(scopedNames.resolve(List.of(author)).get(author).displayName()).isEqualTo("Second Org");
            authenticate(firstOrganization);
            assertThat(scopedNames.resolve(List.of(author)).get(author).displayName()).isEqualTo("First Org");
        } finally {
            SecurityContextHolder.clearContext();
        }

        verify(users, times(2)).miniProfilesByIds(eq(List.of(author)), any());
    }

    @Test
    void namesOfAccountsTheBatchDoesNotFindAreResolvedInTheCallersOrganization() {
        final UUID author = UUID.randomUUID();
        final UUID organization = UUID.randomUUID();
        final UserDisplayNames scopedNames = new UserDisplayNames(
                users, TTL, nanos::get, new OrganizationPolicy());
        when(users.miniProfilesByIds(eq(List.of(author)), any()))
                .thenReturn(List.of(new MiniProfileByIdRow(author, false, null, null, null, null)));
        when(users.usersByIds(List.of(author), organization))
                .thenReturn(List.of(new UserByIdResponse(author, false, null, null, null)));

        try {
            authenticate(organization);
            assertThat(scopedNames.resolve(List.of(author)).get(author).displayName())
                    .isEqualTo(UserDisplayNames.UNKNOWN);
        } finally {
            SecurityContextHolder.clearContext();
        }

        verify(users).miniProfilesByIds(List.of(author), organization);
        verify(users).usersByIds(List.of(author), organization);
    }

    @Test
    void onlyIdsMissingFromTheCacheReachTheNetwork() {
        final UUID cached = UUID.randomUUID();
        final UUID fresh = UUID.randomUUID();
        names.resolve(List.of(cached));

        assertThat(names.resolve(List.of(cached, fresh))).containsOnlyKeys(cached, fresh);
        verify(users).miniProfilesByIds(eq(List.of(fresh)), any());
    }

    @Test
    void evictForcesTheNextLookupOfThatUserOnly() {
        final UUID evicted = UUID.randomUUID();
        final UUID kept = UUID.randomUUID();
        names.resolve(List.of(evicted, kept));

        names.evict(evicted);
        names.resolve(List.of(evicted, kept));

        verify(users).miniProfilesByIds(eq(List.of(evicted, kept)), any());
        verify(users).miniProfilesByIds(eq(List.of(evicted)), any());
    }

    @Test
    void moreThanTwoHundredIdsAreSplitIntoBatchesOfAtMostTwoHundred() {
        final List<UUID> many = ids(450);

        assertThat(names.resolve(many)).hasSize(450);

        final ArgumentCaptor<List<UUID>> batches = listCaptor();
        verify(users, times(3)).miniProfilesByIds(batches.capture(), any());
        assertThat(batches.getAllValues()).extracting(List::size).containsExactly(200, 200, 50);
        assertThat(batches.getAllValues().stream().flatMap(List::stream)).containsExactlyElementsOf(many);
    }

    @Test
    void anEmptyPageMakesNoCall() {
        assertThat(names.resolve(Arrays.asList(null, null))).isEmpty();
        verifyNoInteractions(users);
    }

    // --- Failures: placeholder, never cached ------------------------------------------------

    @Test
    void usersDownFallsBackToUsuarioAndIsRetriedOnTheNextPage() {
        final List<UUID> authors = ids(2);
        when(users.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));
        when(users.usersByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));

        assertThat(names.resolve(authors)).containsOnly(
                Map.entry(authors.get(0), AuthorSummary.named("Usuario")),
                Map.entry(authors.get(1), AuthorSummary.named("Usuario")));
        names.resolve(authors);

        verify(users, times(2)).miniProfilesByIds(eq(authors), any());
        verify(users, times(2)).usersByIds(eq(authors), any());
    }

    @Test
    void aFailedBatchKeepsTheAuthorsOfTheOthers() {
        final List<UUID> many = ids(201);
        final List<UUID> last = many.subList(200, 201);
        when(users.miniProfilesByIds(eq(last), any())).thenThrow(new IllegalStateException("The token response carries no access_token"));
        when(users.usersByIds(eq(last), any())).thenThrow(new IllegalStateException("The token response carries no access_token"));

        final Map<UUID, AuthorSummary> resolved = names.resolve(many);

        assertThat(resolved.get(many.get(0))).isEqualTo(new AuthorSummary(nameOf(many.get(0)), avatarOf(many.get(0))));
        assertThat(resolved.get(many.get(200))).isEqualTo(AuthorSummary.named("Usuario"));
        names.resolve(many);
        verify(users, times(1)).miniProfilesByIds(eq(many.subList(0, 200)), any());
        verify(users, times(2)).miniProfilesByIds(eq(last), any());
    }

    @Test
    void idsMissingFromTheAnswerFallBackAndAreNotCached() {
        final UUID silent = UUID.randomUUID();
        when(users.miniProfilesByIds(eq(List.of(silent)), any())).thenReturn(List.of());

        assertThat(names.resolve(List.of(silent))).containsExactly(Map.entry(silent, AuthorSummary.named("Usuario")));
        names.resolve(List.of(silent));
        verify(users, times(2)).miniProfilesByIds(eq(List.of(silent)), any());
    }

    @Test
    void aDirectoryFailureForTheNotFoundIdsKeepsTheFoundAuthors() {
        final UUID ana = UUID.randomUUID();
        final UUID gone = UUID.randomUUID();
        when(users.miniProfilesByIds(eq(List.of(ana, gone)), any()))
                .thenReturn(List.of(foundRows(List.of(ana)).get(0), notFound(gone)));
        when(users.usersByIds(eq(List.of(gone)), any())).thenThrow(new ResourceAccessException("Read timed out"));

        assertThat(names.resolve(List.of(ana, gone))).containsOnly(
                Map.entry(ana, new AuthorSummary(nameOf(ana), avatarOf(ana))),
                Map.entry(gone, AuthorSummary.named("Usuario")));
        names.resolve(List.of(ana, gone));
        verify(users).miniProfilesByIds(eq(List.of(gone)), any());
    }

    // --- Configuration ----------------------------------------------------------------------

    @Test
    void aTtlThatOutlivesTheSignedAvatarUrlsIsRejected() {
        assertThatThrownBy(() -> new UserDisplayNames(users, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.users.display-names.ttl");
        assertThatThrownBy(() -> new UserDisplayNames(users, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new UserDisplayNames(users, Duration.ofMinutes(59))).isNotNull();
    }

    // --- The same failures, through the real HTTP client ------------------------------------

    @Test
    void serverErrorForbiddenTimeoutAndTokenFailureAllFallBack() {
        assertFallsBack(withServerError(), true);
        assertFallsBack(withStatus(HttpStatus.FORBIDDEN), true);
        assertFallsBack(withException(new SocketTimeoutException("Read timed out")), true);
        assertFallsBack(withStatus(HttpStatus.UNAUTHORIZED), false);
    }

    // The deployment we merge into: users-service does not offer the batch
    // scope yet, so its token is refused and the listing keeps HU-C5.1 names.
    @Test
    void aRefusedBatchScopeStillShowsTheDirectoryNames() {
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token("users-service", List.of("users.profile.mini.read"), null,
                TestOrganizations.ORGANIZATION_ID)).thenThrow(new ServiceTokenUnavailableException());
        when(tokens.token("users-service", List.of("users.directory.by-ids"), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn("t");
        final UserDisplayNames http = new UserDisplayNames(
                new UsersClient(builder.build(), tokens), TTL);
        final UUID ana = UUID.randomUUID();
        server.expect(once(), requestTo(GATEWAY + "/api/users/by-ids" + "?organization_id=" + TestOrganizations.ORGANIZATION_ID))
                .andRespond(withSuccess("""
                        [{"user_id":"%s","found":true,"first_names":"Ana","last_names":"López",
                          "role":"STUDENT","account_status":"ACTIVE"}]""".formatted(ana), MediaType.APPLICATION_JSON));

        assertThat(http.resolve(List.of(ana))).containsExactly(Map.entry(ana, AuthorSummary.named("Ana López")));
        server.verify();
    }

    private static void assertFallsBack(final ResponseCreator failure, final boolean tokenSucceeds) {
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        if (tokenSucceeds) {
            when(tokens.token("users-service", List.of("users.profile.mini.read"), null,
                    TestOrganizations.ORGANIZATION_ID)).thenReturn("t");
            when(tokens.token("users-service", List.of("users.directory.by-ids"), null,
                    TestOrganizations.ORGANIZATION_ID)).thenReturn("t");
        } else {
            when(tokens.token("users-service", List.of("users.profile.mini.read"), null,
                    TestOrganizations.ORGANIZATION_ID)).thenThrow(new ServiceTokenUnavailableException());
            when(tokens.token("users-service", List.of("users.directory.by-ids"), null,
                    TestOrganizations.ORGANIZATION_ID)).thenThrow(new ServiceTokenUnavailableException());
        }
        final UserDisplayNames http = new UserDisplayNames(
                new UsersClient(builder.build(), tokens), TTL);
        for (final String path : List.of(
                "/api/users/profile/mini/by-ids" + "?organization_id=" + TestOrganizations.ORGANIZATION_ID,
                "/api/users/by-ids" + "?organization_id=" + TestOrganizations.ORGANIZATION_ID)) {
            if (tokenSucceeds) {
                server.expect(once(), requestTo(GATEWAY + path)).andRespond(failure);
            }
        }
        final UUID author = UUID.randomUUID();

        assertThat(http.resolve(List.of(author))).containsExactly(Map.entry(author, AuthorSummary.named("Usuario")));
        server.verify();
    }

    // --- Helpers ----------------------------------------------------------------------------

    private static List<UUID> ids(final int count) {
        return IntStream.range(0, count).mapToObj(i -> UUID.randomUUID()).toList();
    }

    private static void authenticate(final UUID organizationId) {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), organizationId, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static String nameOf(final UUID id) {
        return "Nombre " + id.toString().substring(0, 8);
    }

    private static String avatarOf(final UUID id) {
        return "https://garage.test/avatars/" + id + "?sig=1";
    }

    private static HttpClientErrorException forbidden() {
        return HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", null, null, null);
    }

    private static MiniProfileByIdRow notFound(final UUID id) {
        return new MiniProfileByIdRow(id, false, null, null, null, null);
    }

    private static List<MiniProfileByIdRow> foundRows(final List<UUID> batch) {
        return batch.stream().map(id -> new MiniProfileByIdRow(id, true, "Nombre", id.toString().substring(0, 8),
                "gh-" + id.toString().substring(0, 8), avatarOf(id))).toList();
    }

    private static List<UserByIdResponse> activeRows(final List<UUID> batch) {
        return batch.stream().map(id -> new UserByIdResponse(id, true, "Nombre", id.toString().substring(0, 8),
                "ACTIVE")).toList();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<UUID>> listCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
