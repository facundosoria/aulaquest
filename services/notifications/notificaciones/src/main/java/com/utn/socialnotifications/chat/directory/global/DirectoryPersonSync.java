package com.utn.socialnotifications.chat.directory.global;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.notifications.terms.ActiveUserDirectory;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps {@code chat_directory_person} in line with tpi-users.
 *
 * <p>The full pass walks {@code GET /api/users/active-ids} and reads the names of each batch with
 * {@code POST /api/users/by-ids}, grouped by the organization {@code active-ids} names for each id and
 * asserted with {@code ?organization_id=}: Users answers {@code by-ids} only inside one organization.
 * Ids without an organization (a platform account, or a Users that does not name them) cannot be
 * read: they are counted in the log, and the rows they already have count as seen and stay ACTIVE,
 * because Users still reports those accounts as active. Each batch is its own transaction, so a
 * failure halfway keeps what was already copied. Only a complete pass marks INACTIVE the accounts
 * Users no longer reported, and never when Users answered no active account at all, which would
 * mean a broken answer rather than an empty platform.</p>
 *
 * <p>Two instances running the pass at once only repeat idempotent upserts.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class DirectoryPersonSync {

    /** Page size of {@code active-ids}, the largest Users serves. */
    static final int ACTIVE_IDS_PAGE_SIZE = 500;

    /** Largest batch {@code by-ids} accepts. */
    static final int BY_IDS_BATCH_SIZE = 200;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DirectoryPersonSync.class);

    /** Local copy. */
    private final DirectoryPersonRepository repository;

    /** Ids of the active accounts. */
    private final ActiveUserDirectory activeUsers;

    /** Names, roles and states by id. */
    private final UserDirectoryPort users;

    /** One transaction per batch. */
    private final TransactionTemplate transaction;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the synchronizer.
     *
     * @param people local copy.
     * @param activeUserDirectory ids of the active accounts.
     * @param userDirectory names, roles and states by id.
     * @param transactionManager transactions, one per batch.
     * @param serviceClock clock.
     */
    public DirectoryPersonSync(final DirectoryPersonRepository people, final ActiveUserDirectory activeUserDirectory,
                               final UserDirectoryPort userDirectory, final PlatformTransactionManager transactionManager,
                               final Clock serviceClock) {
        this.repository = people;
        this.activeUsers = activeUserDirectory;
        this.users = userDirectory;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = serviceClock;
    }

    /**
     * Tells whether the local copy has nobody to list: never filled, or every row INACTIVE.
     *
     * @return true when no row is ACTIVE.
     */
    public boolean hasNoActivePerson() {
        return !repository.existsByAccountStatus(DirectoryPerson.ACTIVE);
    }

    /**
     * Copies every active account from Users and marks INACTIVE the ones that are gone.
     *
     * @return what the pass did.
     */
    public Result reconcile() {
        if (!activeUsers.isConfigured()) {
            LOGGER.warn("Global chat directory not reconciled: the active user directory is not configured");
            return new Result(0, 0, 0);
        }
        final Instant passStart = clock.instant();
        int seen = 0;
        int unscoped = 0;
        int page = 0;
        ActiveUserDirectory.ActiveUserPage current;
        do {
            current = activeUsers.fetch(page, ACTIVE_IDS_PAGE_SIZE);
            final Map<UUID, List<UUID>> groups = byOrganization(current);
            for (final Map.Entry<UUID, List<UUID>> group : groups.entrySet()) {
                final List<UUID> members = group.getValue();
                for (int from = 0; from < members.size(); from += BY_IDS_BATCH_SIZE) {
                    copy(members.subList(from, Math.min(from + BY_IDS_BATCH_SIZE, members.size())), group.getKey());
                }
            }
            unscoped += keepUnscoped(current, groups);
            seen += current.userIds().size();
            page++;
        } while (!current.last());

        if (seen == 0) {
            LOGGER.warn("tpi-users reported no active account; the global chat directory keeps its rows");
            return new Result(0, 0, 0);
        }
        warnAboutUnscoped(seen, unscoped);
        final Integer deactivated = transaction.execute(
                status -> repository.deactivateNotSeenSince(passStart, clock.instant()));
        final Result result = new Result(seen, deactivated == null ? 0 : deactivated, unscoped);
        LOGGER.info("Global chat directory reconciled: {} active accounts, {} without organization, {} deactivated",
                result.seen(), result.unscoped(), result.deactivated());
        return result;
    }

    /**
     * Copies one account again in its organization, after Users announced a change on it.
     *
     * @param userId user identifier.
     * @param organizationId organization the event named, required.
     */
    public void refresh(final UUID userId, final UUID organizationId) {
        copy(List.of(userId), Objects.requireNonNull(organizationId, "organizationId is required"));
    }

    /**
     * Marks one account INACTIVE, after Users announced its deactivation. An unknown account is
     * ignored: there is nothing to hide.
     *
     * @param userId user identifier.
     */
    public void deactivate(final UUID userId) {
        transaction.executeWithoutResult(status -> repository.findById(userId)
                .ifPresent(person -> person.deactivate(clock.instant())));
    }

    // An id without organization cannot be read, but Users reports it as active: its row, when it has
    // one, counts as seen so the end of the pass does not deactivate it.
    private int keepUnscoped(final ActiveUserDirectory.ActiveUserPage page, final Map<UUID, List<UUID>> groups) {
        final List<UUID> unscoped = new ArrayList<>(page.userIds());
        groups.values().forEach(unscoped::removeAll);
        if (!unscoped.isEmpty()) {
            transaction.executeWithoutResult(status -> repository.markSeenActive(unscoped, clock.instant()));
        }
        return unscoped.size();
    }

    // Every id without organization means a Users that does not name them: nothing can be added or
    // refreshed, which leaves the chat directory, its search and the presence of people empty.
    private static void warnAboutUnscoped(final int seen, final int unscoped) {
        if (unscoped == seen) {
            LOGGER.error("tpi-users active-ids named no organization for any of its {} active accounts: the global"
                    + " chat directory cannot add or refresh anybody. Check that active-ids returns organization_id"
                    + " per account", seen);
        } else if (unscoped > 0) {
            LOGGER.warn("{} of {} active accounts came without organization; their rows are kept as they were",
                    unscoped, seen);
        }
    }

    // Insertion order keeps the batches deterministic; ids without organization are left out.
    private static Map<UUID, List<UUID>> byOrganization(final ActiveUserDirectory.ActiveUserPage page) {
        final Map<UUID, List<UUID>> groups = new LinkedHashMap<>();
        for (final UUID id : page.userIds()) {
            final UUID organizationId = page.organizationOf(id);
            if (organizationId == null) {
                continue;
            }
            if (!groups.containsKey(organizationId)) {
                groups.put(organizationId, newGroup());
            }
            groups.get(organizationId).add(id);
        }
        return groups;
    }

    private static List<UUID> newGroup() {
        return new ArrayList<>();
    }

    private void copy(final List<UUID> ids, final UUID organizationId) {
        final List<DirectoryBatchEntry> entries = users.byIds(ids, organizationId);
        transaction.executeWithoutResult(status -> {
            final Instant now = clock.instant();
            final Map<UUID, DirectoryPerson> stored = repository.findAllById(ids).stream()
                    .collect(Collectors.toMap(DirectoryPerson::getUserId, Function.identity()));
            for (final DirectoryBatchEntry entry : entries) {
                if (entry.userId() == null) {
                    continue;
                }
                if (entry.found()) {
                    final DirectoryPerson person = stored.computeIfAbsent(entry.userId(), DirectoryPerson::new);
                    person.apply(entry.firstNames(), entry.lastNames(), entry.role(), entry.accountStatus(), now);
                } else if (stored.containsKey(entry.userId())) {
                    stored.get(entry.userId()).deactivate(now);
                }
            }
            repository.saveAll(stored.values());
        });
    }

    /**
     * Outcome of a full pass.
     *
     * @param seen active accounts Users reported.
     * @param deactivated accounts marked INACTIVE because Users no longer reported them.
     * @param unscoped active accounts Users reported without organization, which could not be read.
     */
    public record Result(int seen, int deactivated, int unscoped) {
    }
}
