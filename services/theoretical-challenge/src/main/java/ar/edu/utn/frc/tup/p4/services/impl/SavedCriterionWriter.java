package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricCriterionRequest;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity.CriterionText;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionVersionRepository;
import lombok.RequiredArgsConstructor;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Set;

/**
 * D24 T-R4 - Escribe las versiones de los criterios sueltos: el ABM de criterios y los criterios de una rubrica.
 *
 * <p>No revisa el acceso al curso: lo hace el servicio que la llama. Por eso no esta en
 * {@code SavedCriterionService}, que es la entrada publica y siempre revisa el acceso.</p>
 *
 * <p>Una version no se edita nunca: editar crea la siguiente, numerada con la cabecera bloqueada para que dos
 * ediciones a la vez no choquen.</p>
 */
@Component
@RequiredArgsConstructor
class SavedCriterionWriter {

    /** Las cabeceras de los criterios. */
    private final SavedCriterionRepository criteria;

    /** Sus versiones. */
    private final SavedCriterionVersionRepository versions;

    /** Refresca la cabecera luego de esperar al bloqueo concurrente. */
    private final EntityManager entityManager;

    /** El reloj UTC de la aplicacion. */
    private final Clock clock;

    /**
     * Guarda un criterio nuevo en su version 1.
     *
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param kind           criterio o penalizacion
     * @param text           la clave, el nombre y la descripcion
     * @param userId         el docente
     * @return la version 1
     */
    SavedCriterionVersionEntity createNew(final UUID organizationId, final UUID cohortId, final LibraryKind kind,
                                          final CriterionText text, final String userId) {
        // saveAndFlush: la version se inserta en el momento (IDENTITY) y su FK necesita la cabecera ya escrita.
        final SavedCriterionEntity criterion = criteria.saveAndFlush(new SavedCriterionEntity(UUID.randomUUID(),
                organizationId, cohortId, userId, clock.instant(), kind));
        return versions.save(new SavedCriterionVersionEntity(criterion.getId(), 1, text, userId, clock.instant()));
    }

    /**
     * Edita un criterio ya comprobado: crea la version siguiente, o devuelve la vigente si el texto es el mismo.
     *
     * @param criterionId el criterio
     * @param text        el texto nuevo
     * @param userId      el docente
     * @param expectedVersion version esperada opcional, comparada antes de reutilizar el texto
     * @return la version vigente despues de editar
     */
    SavedCriterionVersionEntity withText(final UUID criterionId, final CriterionText text, final String userId,
                                         final Integer expectedVersion) {
        final SavedCriterionVersionEntity current = latest(criterionId);
        LibraryErrors.requireExpectedVersion(expectedVersion, current.getVersion());
        if (current.text().equals(text)) {
            return current;
        }
        return nextVersion(current, text, userId);
    }

    /**
     * Bloquea los criterios guardados que usa una rubrica, siempre en el mismo orden (por id).
     *
     * <p>Sin esto, cada criterio se bloquearia en el orden del pedido: dos rubricas que comparten criterios en orden
     * distinto podrian esperarse una a la otra (deadlock). Un id que no existe no bloquea nada; lo rechaza despues
     * {@link #forRubric}.</p>
     *
     * @param requested los criterios del pedido
     */
    void lockInOrder(final List<SavedRubricCriterionRequest> requested) {
        requested.stream()
                .map(SavedRubricCriterionRequest::savedCriterionId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .forEach(criteria::lockForEdit);
    }

    /**
     * La version de un criterio que usa una rubrica que se esta guardando.
     *
     * <ul>
     *   <li>Sin {@code saved_criterion_id}: guarda el criterio nuevo suelto.</li>
     *   <li>Con el texto de la version vigente: usa esa version.</li>
     *   <li>Con el texto cambiado sobre la version vigente: crea la siguiente.</li>
     *   <li>Con el texto de la version vieja que dice {@code saved_criterion_version}: usa esa version, sin tocar la
     *       biblioteca. Es una rubrica que sigue con una copia de antes.</li>
     *   <li>Con el texto cambiado sobre una version vieja: 409. Otro docente edito el criterio despues de esa
     *       version, y crear la siguiente desharia su cambio sin que lo vea.</li>
     * </ul>
     *
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param kind           criterio o penalizacion: uno guardado del otro tipo no esta en esta biblioteca
     * @param requested      el criterio del pedido
     * @param userId         el docente
     * @param index          el lugar del criterio en el pedido, para el error
     * @param retainedVersionIds versiones que ya pertenecian a la rubrica editada
     * @return la version que usa la rubrica
     */
    SavedCriterionVersionEntity forRubric(final UUID organizationId, final UUID cohortId, final LibraryKind kind,
                                          final SavedRubricCriterionRequest requested, final String userId,
                                          final int index, final Set<Long> retainedVersionIds) {
        final CriterionText text = new CriterionText(requested.key(), requested.name(), requested.description());
        final UUID criterionId = requested.savedCriterionId();
        if (criterionId == null) {
            return createNew(organizationId, cohortId, kind, text, userId);
        }
        final Integer basedOn = requested.savedCriterionVersion();
        if (basedOn == null) {
            throw LibraryErrors.criterionVersionRequired(kind, index);
        }
        final SavedCriterionEntity header = criteria.lockForEdit(criterionId)
                .orElseThrow(() -> LibraryErrors.criterionNotFound(kind, index));
        entityManager.refresh(header);
        if (!organizationId.equals(header.getOrganizationId()) || !cohortId.equals(header.getCourseCohortId())
                || header.getKind() != kind) {
            throw LibraryErrors.criterionNotFound(kind, index);
        }
        if (basedOn <= 0) {
            throw LibraryErrors.criterionVersionNotFound(kind, index);
        }
        final SavedCriterionVersionEntity stated = versions
                .findBySavedCriterionIdAndVersionAndDeletedAtIsNull(criterionId, basedOn)
                .orElseThrow(() -> LibraryErrors.criterionVersionNotFound(kind, index));
        if (header.isDeleted()) {
            if (retainedVersionIds.contains(stated.getId()) && stated.text().equals(text)) {
                return stated;
            }
            throw LibraryErrors.criterionNotFound(kind, index);
        }
        final SavedCriterionVersionEntity current = latest(criterionId);
        if (current.text().equals(text)) {
            return current;
        }
        if (basedOn == current.getVersion()) {
            return nextVersion(current, text, userId);
        }
        if (stated.text().equals(text)) {
            return stated;
        }
        throw LibraryErrors.criterionVersionStale(kind, index, current.getVersion());
    }

    /**
     * La version vigente de un criterio.
     *
     * @param criterionId el criterio
     * @return la version mas alta viva
     */
    SavedCriterionVersionEntity latest(final UUID criterionId) {
        return versions.findFirstBySavedCriterionIdAndDeletedAtIsNullOrderByVersionDesc(criterionId)
                .orElseThrow(LibraryErrors::notFound);
    }

    /**
     * TRX-06: valida la cabecera fresca despues de adquirir el bloqueo de escritura.
     * @param organizationId organizacion
     * @param cohortId curso
     * @param kind criterio o penalizacion
     * @param criterionId criterio
     * @return cabecera viva bloqueada
     */
    SavedCriterionEntity lockLive(final UUID organizationId, final UUID cohortId, final LibraryKind kind,
                                  final UUID criterionId) {
        final SavedCriterionEntity header = criteria.lockForEdit(criterionId).orElseThrow(LibraryErrors::notFound);
        entityManager.refresh(header);
        if (header.isDeleted() || !organizationId.equals(header.getOrganizationId())
                || !cohortId.equals(header.getCourseCohortId()) || header.getKind() != kind) {
            throw LibraryErrors.notFound();
        }
        return header;
    }

    private SavedCriterionVersionEntity nextVersion(final SavedCriterionVersionEntity current,
                                                    final CriterionText text, final String userId) {
        return versions.save(new SavedCriterionVersionEntity(current.getSavedCriterionId(), current.getVersion() + 1,
                text, userId, clock.instant()));
    }
}
