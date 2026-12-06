package com.utn.socialnotifications.notifications.triggercatalog.repository;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerAudit;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence for append-only audit records.
 *
 * <p>Only saves are allowed: every delete variant is blocked with
 * {@link UnsupportedOperationException}, and the migration installs a
 * {@code BEFORE UPDATE OR DELETE} plpgsql trigger on the table.
 */
public interface TriggerAuditRepository extends JpaRepository<TriggerAudit, Long> {

    /** Message reported when a delete is attempted on the append-only audit. */
    String APPEND_ONLY = "trigger_catalog_audit is append-only";

    /**
     * Blocks deleting a single audit row.
     *
     * @param entity audit row.
     */
    @Override
    default void delete(final TriggerAudit entity) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks deleting an audit row by identifier.
     *
     * @param id audit row identifier.
     */
    @Override
    default void deleteById(final Long id) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks deleting audit rows by identifier.
     *
     * @param ids audit row identifiers.
     */
    @Override
    default void deleteAllById(final Iterable<? extends Long> ids) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks deleting audit rows in bulk.
     *
     * @param entities audit rows.
     */
    @Override
    default void deleteAll(final Iterable<? extends TriggerAudit> entities) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks deleting every audit row.
     */
    @Override
    default void deleteAll() {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks bulk-deleting audit rows.
     */
    @Override
    default void deleteAllInBatch() {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks bulk-deleting audit rows by identifier.
     *
     * @param ids audit row identifiers.
     */
    @Override
    default void deleteAllByIdInBatch(final Iterable<Long> ids) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks deleting audit rows in bulk.
     */
    @Deprecated
    @Override
    default void deleteInBatch(final Iterable<TriggerAudit> entities) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }

    /**
     * Blocks bulk-deleting the given audit rows.
     *
     * @param entities audit rows.
     */
    @Override
    default void deleteAllInBatch(final Iterable<TriggerAudit> entities) {
        throw new UnsupportedOperationException(APPEND_ONLY);
    }
}
