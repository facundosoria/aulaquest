package com.utn.socialnotifications.notifications.triggercatalog.repository;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence for the admin-managed notification trigger catalog.
 *
 * <p>Append-through-service only: every delete variant is blocked with
 * {@link UnsupportedOperationException} so callers cannot bypass the service and
 * hard-delete catalog rows.
 */
public interface TriggerCatalogRepository extends JpaRepository<TriggerCatalog, UUID> {

    /** Message reported when a delete is attempted on the catalog. */
    String APPEND_THROUGH_SERVICE = "trigger_catalog is append-through-service only";

    /**
     * Finds a catalog entry by its unique business key.
     *
     * @param triggerId trigger business key.
     * @return the catalog entry when it exists.
     */
    Optional<TriggerCatalog> findByTriggerId(String triggerId);

    /**
     * Checks whether a trigger business key is already registered.
     *
     * @param triggerId trigger business key.
     * @return {@code true} when a catalog entry with that key exists.
     */
    boolean existsByTriggerId(String triggerId);

    /**
     * Lists the whole catalog in stable trigger-id order.
     *
     * @return all catalog entries, ascending by trigger id.
     */
    List<TriggerCatalog> findAllByOrderByTriggerIdAsc();

    /**
     * Blocks deleting a single catalog entry.
     *
     * @param entity catalog entry.
     */
    @Override
    default void delete(final TriggerCatalog entity) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks deleting a catalog entry by identifier.
     *
     * @param id catalog entry identifier.
     */
    @Override
    default void deleteById(final UUID id) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks deleting catalog entries by identifier.
     *
     * @param ids catalog entry identifiers.
     */
    @Override
    default void deleteAllById(final Iterable<? extends UUID> ids) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks deleting catalog entries in bulk.
     *
     * @param entities catalog entries.
     */
    @Override
    default void deleteAll(final Iterable<? extends TriggerCatalog> entities) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks deleting every catalog entry.
     */
    @Override
    default void deleteAll() {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks bulk-deleting every catalog entry.
     */
    @Override
    default void deleteAllInBatch() {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks bulk-deleting catalog entries by identifier.
     *
     * @param ids catalog entry identifiers.
     */
    @Override
    default void deleteAllByIdInBatch(final Iterable<UUID> ids) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks deleting catalog entries in bulk.
     */
    @Deprecated
    @Override
    default void deleteInBatch(final Iterable<TriggerCatalog> entities) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }

    /**
     * Blocks bulk-deleting the given catalog entries.
     *
     * @param entities catalog entries.
     */
    @Override
    default void deleteAllInBatch(final Iterable<TriggerCatalog> entities) {
        throw new UnsupportedOperationException(APPEND_THROUGH_SERVICE);
    }
}
