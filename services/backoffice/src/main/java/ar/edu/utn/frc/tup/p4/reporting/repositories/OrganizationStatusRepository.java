package ar.edu.utn.frc.tup.p4.reporting.repositories;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Stores the last organization lifecycle state reported by Users. */
@Repository
@RequiredArgsConstructor
public class OrganizationStatusRepository {

    /**
     * Timestamp of an attested organization: the epoch on purpose, because
     * {@link #apply} is last-writer-wins ({@code <=}) and any lifecycle fact
     * from Users, even a delayed SUSPENDED one, must replace the attested row.
     */
    private static final Instant ATTESTED_AT = Instant.EPOCH;

    /** Database access for the durable organization status snapshot. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Returns whether Users most recently marked the organization active.
     * @param organizationId organization to check
     * @return true only for a known active organization
     */
    public boolean isActive(UUID organizationId) {
        Boolean active = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM reporting.organization_status "
                        + "WHERE organization_id = ? AND status = 'ACTIVE')",
                Boolean.class, organizationId);
        return Boolean.TRUE.equals(active);
    }

    /**
     * Returns whether Users has reported the organization at all, in any state.
     * @param organizationId organization to check
     * @return true when the lifecycle read model knows the organization
     */
    public boolean exists(UUID organizationId) {
        Boolean known = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM reporting.organization_status WHERE organization_id = ?)",
                Boolean.class, organizationId);
        return Boolean.TRUE.equals(known);
    }

    /**
     * Applies a newer lifecycle fact while ignoring delayed replay.
     * @param organizationId organization reported by Users
     * @param status active or suspended state
     * @param timestamp time of the lifecycle fact
     */
    public void apply(UUID organizationId, String status, Instant timestamp) {
        jdbcTemplate.update("INSERT INTO reporting.organization_status "
                        + "(organization_id, status, event_timestamp) VALUES (?, ?, ?) "
                        + "ON CONFLICT (organization_id) DO UPDATE SET status = EXCLUDED.status, "
                        + "event_timestamp = EXCLUDED.event_timestamp "
                        + "WHERE reporting.organization_status.event_timestamp <= EXCLUDED.event_timestamp",
                organizationId, status, Timestamp.from(timestamp));
    }

    /**
     * Registers an organization as active only when it is not stored yet.
     * The row gets the epoch timestamp and an existing row is never rewritten.
     * @param organizationId organization attested by the Gateway
     */
    public void registerIfAbsent(UUID organizationId) {
        jdbcTemplate.update("INSERT INTO reporting.organization_status "
                        + "(organization_id, status, event_timestamp) VALUES (?, 'ACTIVE', ?) "
                        + "ON CONFLICT (organization_id) DO NOTHING",
                organizationId, Timestamp.from(ATTESTED_AT));
    }
}
