package com.utn.socialnotifications.chat.directory.global;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.notifications.terms.ActiveUserDirectory;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.notifications.terms.ActiveUserDirectory.ActiveUserPage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class DirectoryPersonSyncTest {

    private static final Instant NOW = Instant.parse("2026-10-22T03:45:00Z");

    private DirectoryPersonRepository repository;
    private ActiveUserDirectory activeUsers;
    private UserDirectoryPort users;
    private DirectoryPersonSync sync;

    @BeforeEach
    void setUp() {
        repository = mock(DirectoryPersonRepository.class);
        activeUsers = mock(ActiveUserDirectory.class);
        users = mock(UserDirectoryPort.class);
        final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(activeUsers.isConfigured()).thenReturn(true);
        when(repository.findAllById(any())).thenReturn(List.of());
        when(users.byIds(anyList(), any())).thenAnswer(call -> found(call.getArgument(0)));
        sync = new DirectoryPersonSync(repository, activeUsers, users, transactions,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void copiesEveryPageInBatchesOfTwoHundredAndDeactivatesWhatItDidNotSee() {
        final List<UUID> first = ids(500);
        final List<UUID> second = ids(50);
        when(activeUsers.fetch(0, 500)).thenReturn(new ActiveUserPage(first, false, inOrganization(first)));
        when(activeUsers.fetch(1, 500)).thenReturn(new ActiveUserPage(second, true, inOrganization(second)));
        when(repository.deactivateNotSeenSince(NOW, NOW)).thenReturn(3);

        final DirectoryPersonSync.Result result = sync.reconcile();

        assertEquals(new DirectoryPersonSync.Result(550, 3, 0), result);
        final ArgumentCaptor<List<UUID>> batches = idListCaptor();
        verify(users, times(4)).byIds(batches.capture(), eq(Organizations.ORG_A));
        assertEquals(List.of(200, 200, 100, 50), batches.getAllValues().stream().map(List::size).toList());
        verify(repository).deactivateNotSeenSince(NOW, NOW);
    }

    @Test
    void resolvesEachIdInTheOrganizationActiveIdsNamesAndSkipsTheRest() {
        final UUID orgA = Organizations.ORG_A;
        final UUID uba = Organizations.ORG_B;
        final UUID ana = UUID.randomUUID();
        final UUID beto = UUID.randomUUID();
        final UUID carla = UUID.randomUUID();
        final UUID platform = UUID.randomUUID();
        when(activeUsers.fetch(0, 500)).thenReturn(new ActiveUserPage(List.of(ana, beto, carla, platform), true,
                Map.of(ana, orgA, beto, uba, carla, orgA)));
        when(users.byIds(anyList(), any())).thenAnswer(call -> found(call.getArgument(0)));

        assertEquals(new DirectoryPersonSync.Result(4, 0, 1), sync.reconcile());

        verify(users).byIds(List.of(ana, carla), orgA);
        verify(users).byIds(List.of(beto), uba);
        verify(users, never()).byIds(eq(List.of(platform)), any());
        verify(repository).markSeenActive(List.of(platform), NOW);
    }

    @Test
    void refreshesOneAccountInTheOrganizationTheEventNamed() {
        final UUID ana = UUID.randomUUID();
        final UUID uba = Organizations.ORG_B;
        when(users.byIds(List.of(ana), uba)).thenReturn(List.of(
                new DirectoryBatchEntry(ana, true, "Ana", "Uba", "STUDENT", "ACTIVE")));

        sync.refresh(ana, uba);

        assertEquals("Ana Uba", onlySaved().fullName());
        verify(users, never()).byIds(anyList(), eq(Organizations.ORG_A));
    }

    @Test
    void storesNamesRoleAndStateAsUsersReportsThem() {
        final UUID ana = UUID.randomUUID();
        when(users.byIds(List.of(ana), Organizations.ORG_A)).thenReturn(List.of(
                new DirectoryBatchEntry(ana, true, " Ana María ", "Gómez", "professor", "active")));

        sync.refresh(ana, Organizations.ORG_A);

        final DirectoryPerson saved = onlySaved();
        assertEquals("Ana María Gómez", saved.fullName());
        assertEquals("PROFESSOR", saved.getRole());
        assertEquals(DirectoryPerson.ACTIVE, saved.getAccountStatus());
        assertEquals(NOW, saved.getSyncedAt());
    }

    @Test
    void anAccountUsersNoLongerFindsIsDeactivated() {
        final UUID gone = UUID.randomUUID();
        final DirectoryPerson stored = person(gone);
        when(repository.findAllById(any())).thenReturn(List.of(stored));
        when(users.byIds(List.of(gone), Organizations.ORG_A)).thenReturn(List.of(
                new DirectoryBatchEntry(gone, false, null, null, null, null)));

        sync.refresh(gone, Organizations.ORG_A);

        assertEquals(DirectoryPerson.INACTIVE, stored.getAccountStatus());
    }

    @Test
    void aUsersThatNamesNoOrganizationKeepsTheDirectoryInsteadOfEmptyingIt() {
        final List<UUID> active = ids(3);
        when(activeUsers.fetch(0, 500)).thenReturn(new ActiveUserPage(active, true));
        when(repository.deactivateNotSeenSince(NOW, NOW)).thenReturn(0);

        assertEquals(new DirectoryPersonSync.Result(3, 0, 3), sync.reconcile());

        verify(users, never()).byIds(anyList(), any());
        // The rows of the accounts Users still reports count as seen before the end of the pass deactivates.
        final InOrder order = inOrder(repository);
        order.verify(repository).markSeenActive(active, NOW);
        order.verify(repository).deactivateNotSeenSince(NOW, NOW);
    }

    @Test
    void readableAccountsAreNotMarkedSeenWithoutBeingRead() {
        final List<UUID> active = ids(2);
        when(activeUsers.fetch(0, 500)).thenReturn(new ActiveUserPage(active, true, inOrganization(active)));

        sync.reconcile();

        verify(repository, never()).markSeenActive(anyList(), any());
    }

    @Test
    void reportsNobodyToListWhenNoRowIsActive() {
        when(repository.existsByAccountStatus(DirectoryPerson.ACTIVE)).thenReturn(false);
        assertTrue(sync.hasNoActivePerson());

        when(repository.existsByAccountStatus(DirectoryPerson.ACTIVE)).thenReturn(true);
        assertFalse(sync.hasNoActivePerson());
    }

    @Test
    void anEmptyAnswerDoesNotDeactivateEverybody() {
        when(activeUsers.fetch(0, 500)).thenReturn(new ActiveUserPage(List.of(), true));

        assertEquals(new DirectoryPersonSync.Result(0, 0, 0), sync.reconcile());

        verify(repository, never()).deactivateNotSeenSince(any(), any());
    }

    @Test
    void doesNothingWhenTheActiveUserDirectoryIsNotConfigured() {
        when(activeUsers.isConfigured()).thenReturn(false);

        sync.reconcile();

        verify(activeUsers, never()).fetch(0, 500);
    }

    @Test
    void deactivatesAKnownAccountAndIgnoresAnUnknownOne() {
        final UUID known = UUID.randomUUID();
        final DirectoryPerson stored = person(known);
        when(repository.findById(known)).thenReturn(Optional.of(stored));
        when(repository.findById(eq(UUID.fromString("00000000-0000-0000-0000-000000000001"))))
                .thenReturn(Optional.empty());

        sync.deactivate(known);
        sync.deactivate(UUID.fromString("00000000-0000-0000-0000-000000000001"));

        assertEquals(DirectoryPerson.INACTIVE, stored.getAccountStatus());
    }

    private DirectoryPerson onlySaved() {
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<Collection<DirectoryPerson>> saved = ArgumentCaptor.forClass(Collection.class);
        verify(repository).saveAll(saved.capture());
        assertEquals(1, saved.getValue().size());
        return saved.getValue().iterator().next();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<UUID>> idListCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }

    private static DirectoryPerson person(final UUID id) {
        final DirectoryPerson person = new DirectoryPerson(id);
        person.apply("Ana", "Gómez", "STUDENT", "ACTIVE", NOW.minusSeconds(60));
        return person;
    }

    private static java.util.Map<UUID, UUID> inOrganization(final List<UUID> ids) {
        return ids.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> Organizations.ORG_A));
    }

    private static List<UUID> ids(final int count) {
        return IntStream.range(0, count).mapToObj(i -> UUID.randomUUID()).toList();
    }

    private static List<DirectoryBatchEntry> found(final List<UUID> ids) {
        final List<DirectoryBatchEntry> entries = new ArrayList<>();
        for (final UUID id : ids) {
            entries.add(new DirectoryBatchEntry(id, true, "Nombre", "Apellido", "STUDENT", "ACTIVE"));
        }
        return entries;
    }
}
