package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ItemMarketplace;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * HU89: un intento de copiar una pregunta publicada, en su propia transaccion.
 *
 * <p>Esta separado de {@link JpaItemMarketplace} por el doble clic, como la importacion de HU84:
 * dos copias simultaneas pasan las dos la busqueda y la segunda choca con
 * {@code ux_items_course_marketplace_source}. En PostgreSQL esa transaccion queda abortada, asi que
 * el reintento que encuentra la copia ganadora tiene que correr en una transaccion nueva.</p>
 */
@Component
@RequiredArgsConstructor
@Transactional
public class ItemMarketplaceCopier {

    /** Preguntas publicadas y copias. */
    private final ItemRepository items;

    /** HU34: el alta de cada copia queda auditada. */
    private final ItemAuditRepository audits;

    /** La pregunta copiada se devuelve igual que cualquier pregunta del banco. */
    private final ItemService itemService;

    /** La hora de la aplicacion (CI-76). */
    private final Clock clock;

    /**
     * Devuelve la copia viva que ya se hizo de la version vigente en ese curso, o la crea.
     *
     * <p>HU112: a publication of another organization is copied only when it was shared as
     * {@code PLATFORM}; otherwise it answers the same 404 as a question that is not shared. The copy is
     * born in the caller's organization.</p>
     *
     * @param organizationId HU112: the caller's organization
     * @param itemId      la pregunta publicada
     * @param professorId el profesor que copia
     * @param cohortId    HU111: el curso del banco al que se copia
     * @return la pregunta en su banco, y si se creo en este llamado
     * @throws org.springframework.dao.DataIntegrityViolationException si otra copia simultanea gano el indice
     */
    public ItemMarketplace.Copy copy(final UUID organizationId, final Long itemId, final String professorId,
                                     final UUID cohortId) {
        final ItemEntity source = items.findByIdAndSharingIdIsNotNullAndDeletedAtIsNull(itemId)
                .filter(found -> !found.isCopy())
                .filter(found -> organizationId.equals(found.getOrganizationId())
                        || found.getSharingScope() == SharingScope.PLATFORM)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "no existe la pregunta publicada " + itemId));
        final ItemVersionEntity version = source.getLatestVersion();
        // HU111: la misma version se copia una vez por curso, la haya copiado quien la haya copiado; en otro curso
        // es otra pregunta de ese banco.
        final Optional<ItemEntity> previous =
                items.findByOrganizationIdAndCourseCohortIdAndMarketplaceSourceVersionIdAndDeletedAtIsNull(
                        organizationId, cohortId, version.getId());
        if (previous.isPresent()) {
            return new ItemMarketplace.Copy(itemService.getItem(organizationId, previous.get().getId(), professorId),
                    false);
        }

        final Instant now = clock.instant();
        final ItemEntity saved = items.saveAndFlush(
                ItemEntity.fromMarketplace(version, organizationId, professorId, cohortId, now));
        audits.save(new ItemAuditEntity(saved.getId(), professorId, AuditOperation.CREATE, now));
        return new ItemMarketplace.Copy(itemService.getItem(organizationId, saved.getId(), professorId), true);
    }
}
