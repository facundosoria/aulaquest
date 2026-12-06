package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.Decision;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.PermissionSourceRejectedException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Replaces the two collaborators of the authz starter that talk to the outside
 * or to the log, so a test sets the permissions of a person and reads the
 * decisions: a {@link PermissionSource} standing for Users, and a
 * {@link DecisionLogger} that records the shadow differences it would log.
 * A user nobody granted anything to is rejected by the source, as Users does
 * with an unknown person.
 */
@TestConfiguration
public class AuthzTestConfig {

    /**
     * Users, as the tests need it.
     *
     * @return the stub source
     */
    @Bean
    public StubPermissionSource permissionSource() {
        return new StubPermissionSource();
    }

    /**
     * The decision logger the starter uses, which also remembers what it is told.
     *
     * @return the recording logger
     */
    @Bean
    public RecordingDecisionLogger decisionLogger() {
        return new RecordingDecisionLogger();
    }

    /** Effective permissions by person, and how many times they were asked for. */
    public static final class StubPermissionSource implements PermissionSource {

        private final Map<UUID, PermissionSnapshot> snapshots = new ConcurrentHashMap<>();
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Gives a person exactly these permissions in an organization.
         *
         * @param userId the person
         * @param organizationId organization the permissions are calculated for
         * @param permissions codes the person holds there
         */
        public void grant(UUID userId, UUID organizationId, Collection<String> permissions) {
            snapshots.put(userId, new PermissionSnapshot(userId, organizationId, 1L, Set.copyOf(permissions)));
        }

        /**
         * How many times the starter asked for permissions.
         *
         * @return the number of lookups so far
         */
        public int calls() {
            return calls.get();
        }

        @Override
        public PermissionSnapshot load(UUID userId) {
            calls.incrementAndGet();
            PermissionSnapshot snapshot = snapshots.get(userId);
            if (snapshot == null) {
                throw new PermissionSourceRejectedException();
            }
            return snapshot;
        }
    }

    /** A shadow difference the starter reported. */
    public record ShadowDiff(UUID userId, String permission, boolean permissionAllowed, boolean roleAllowed) {
    }

    /** Decision logger that keeps the shadow differences next to writing them as usual. */
    public static final class RecordingDecisionLogger extends DecisionLogger {

        private final List<ShadowDiff> diffs = new CopyOnWriteArrayList<>();

        /**
         * The differences reported since the last {@link #clear()}.
         *
         * @return a snapshot of the differences, oldest first
         */
        public List<ShadowDiff> diffs() {
            return List.copyOf(diffs);
        }

        /** Forgets the differences recorded so far. */
        public void clear() {
            diffs.clear();
        }

        @Override
        public void shadowDiff(AuthzIdentity identity, String permission, Decision permissionDecision,
                               boolean roleAllowed) {
            if (permissionDecision.allowed() != roleAllowed) {
                diffs.add(new ShadowDiff(identity.userId(), permission, permissionDecision.allowed(), roleAllowed));
            }
            super.shadowDiff(identity, permission, permissionDecision, roleAllowed);
        }
    }
}
