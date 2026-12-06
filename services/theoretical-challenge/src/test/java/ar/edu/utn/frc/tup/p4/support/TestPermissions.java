package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.security.Permissions;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * HU112 - An in-memory Users for the permission tests: what {@code GET /internal/authz/users/{id}/permissions}
 * would answer, without HTTP.
 *
 * <p>Each person gets the factory pack of their role (Identity's PAQUETES-BASE, the theoretical-challenge codes
 * only) plus loose {@code ALLOW} and minus loose {@code DENY} grants, and belongs to one organization. A
 * {@code DENY} beats any pack, like Users' {@code EffectivePermissions}.</p>
 */
public final class TestPermissions implements PermissionSource {

    /** ESTUDIANTE: the student's own attempts and their telemetry. */
    public static final Set<String> ESTUDIANTE = Set.of(Permissions.ATTEMPT_READ, Permissions.ATTEMPT_WRITE,
            Permissions.TELEMETRY_WRITE);

    /** PROFESOR: bank, quizzes, catalogue, grading, integrity and export. */
    public static final Set<String> PROFESOR = Set.of(Permissions.ITEM_READ, Permissions.ITEM_WRITE,
            Permissions.CONTENT_READ, Permissions.CONTENT_WRITE, Permissions.MARKETPLACE_READ,
            Permissions.MARKETPLACE_WRITE, Permissions.CORRECTION_READ, Permissions.CORRECTION_WRITE,
            Permissions.INTEGRITY_READ, Permissions.INTEGRITY_WRITE, Permissions.ITEM_EXPORT);

    /** ADMIN: correction audit, anonymization, integrity and export. */
    public static final Set<String> ADMIN = Set.of(Permissions.CORRECTION_AUDIT, Permissions.ANONYMIZATION_READ,
            Permissions.ANONYMIZATION_WRITE, Permissions.INTEGRITY_READ, Permissions.INTEGRITY_WRITE,
            Permissions.INTEGRITY_AUDIT, Permissions.ITEM_EXPORT);

    /** GESTOR: nothing in this service. */
    public static final Set<String> GESTOR = Set.of();

    /** The factory pack of each legacy role. */
    public static final Map<String, Set<String>> PACKS = Map.of(Permissions.STUDENT, ESTUDIANTE,
            Permissions.PROFESSOR, PROFESOR, Permissions.ADMIN, ADMIN, "GESTOR", GESTOR);

    private final Map<UUID, Account> accounts = new ConcurrentHashMap<>();

    private final AtomicLong version = new AtomicLong();

    /**
     * Registers a person with the pack of a role.
     *
     * @param user         the person
     * @param organization their organization
     * @param role         the legacy role whose factory pack they get
     */
    public void account(final UUID user, final UUID organization, final String role) {
        accounts.put(user, new Account(organization, new HashSet<>(PACKS.getOrDefault(role, Set.of())),
                ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet()));
        version.incrementAndGet();
    }

    /**
     * A loose {@code ALLOW}.
     *
     * @param user       the person
     * @param permission the code
     */
    public void allow(final UUID user, final String permission) {
        accounts.get(user).allowed().add(permission);
        version.incrementAndGet();
    }

    /**
     * A loose {@code DENY}, which beats the pack.
     *
     * @param user       the person
     * @param permission the code
     */
    public void deny(final UUID user, final String permission) {
        accounts.get(user).denied().add(permission);
        version.incrementAndGet();
    }

    /** Forgets every account. */
    public void reset() {
        accounts.clear();
    }

    @Override
    public PermissionSnapshot load(final UUID userId) {
        final Account account = accounts.get(userId);
        if (account == null) {
            return new PermissionSnapshot(userId, null, version.get(), Set.of());
        }
        final Set<String> effective = new HashSet<>(account.pack());
        effective.addAll(account.allowed());
        effective.removeAll(account.denied());
        return new PermissionSnapshot(userId, account.organization(), version.get(), effective);
    }

    private record Account(UUID organization, Set<String> pack, Set<String> allowed, Set<String> denied) {
    }
}
