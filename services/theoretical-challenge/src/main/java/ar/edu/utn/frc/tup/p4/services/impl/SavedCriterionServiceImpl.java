package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionResponse;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity.CriterionText;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionVersionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.SavedCriterionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * D24 T-R4 - La biblioteca de criterios sueltos del curso.
 *
 * <p>Una version no se edita nunca: editar crea la siguiente ({@link SavedCriterionWriter}), asi una pregunta o
 * una rubrica que copio una version sigue sabiendo que texto tenia.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SavedCriterionServiceImpl implements SavedCriterionService {

    /** Las cabeceras de los criterios. */
    private final SavedCriterionRepository criteria;

    /** Sus versiones. */
    private final SavedCriterionVersionRepository versions;

    /** Escribe las versiones; este servicio revisa el acceso antes. */
    private final SavedCriterionWriter writer;

    /** HU111: solo un docente del curso usa su biblioteca. */
    private final CourseBankGuard guard;

    /** El reloj UTC de la aplicacion. */
    private final Clock clock;

    /** Serializa las altas y ediciones del curso (advisory lock en PostgreSQL). */
    private final CourseLibraryLock courseLock;

    /**
     * El buscador: version vigente de cada criterio vivo del curso, por nombre.
     *
     * @param kind           criterio o penalizacion
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param q              el texto a buscar, o {@code null}
     * @param page           la pagina, base 0
     * @param size           el tamano de pagina
     * @return la pagina de criterios
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<SavedCriterionResponse> search(final LibraryKind kind, final UUID organizationId, final UUID cohortId,
                                                          final String userId, final String q,
                                                          final int page, final int size) {
        guard.requireItemReader(organizationId, cohortId, userId, LibraryErrors::notFound);
        PageOffsets.requireFits(page, size);
        return PageResponseDto.of(versions.searchLatest(organizationId, cohortId, kind, ItemListingQuery.likePattern(q),
                PageRequest.of(page, size)).map(SavedCriterionServiceImpl::toResponse));
    }

    /**
     * Un criterio vivo del curso en su version vigente; si no esta, 404.
     *
     * @param kind           criterio o penalizacion
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     * @return el criterio
     */
    @Override
    @Transactional(readOnly = true)
    public SavedCriterionResponse get(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                      final UUID criterionId) {
        guard.requireItemReader(organizationId, cohortId, userId, LibraryErrors::notFound);
        live(kind, organizationId, cohortId, criterionId);
        return toResponse(writer.latest(criterionId));
    }

    /**
     * Guarda el criterio en su version 1.
     *
     * @param kind           criterio o penalizacion
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param request        el pedido ya validado
     * @return el criterio guardado
     */
    @Override
    public SavedCriterionResponse create(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                         final SavedCriterionRequest request) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        final CriterionText text = textOf(request);
        courseLock.lockCourse(organizationId, cohortId);
        if (versions.countLiveWithKey(organizationId, cohortId, kind, text.key()) > 0) {
            throw LibraryErrors.keyTaken(kind);
        }
        return toResponse(writer.createNew(organizationId, cohortId, kind, text, userId));
    }

    /**
     * Crea la version siguiente con el criterio bloqueado, o devuelve la vigente si el texto es el mismo. La clave
     * no puede ser la de otro criterio vivo del curso (H-39).
     *
     * @param kind           criterio o penalizacion
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     * @param request        el pedido ya validado
     * @return el criterio en su version vigente
     */
    @Override
    public SavedCriterionResponse update(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                         final UUID criterionId, final SavedCriterionRequest request) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        courseLock.lockCourse(organizationId, cohortId);
        writer.lockLive(organizationId, cohortId, kind, criterionId);
        final CriterionText text = textOf(request);
        if (versions.countLiveWithKeyExcept(organizationId, cohortId, kind, text.key(), criterionId) > 0) {
            throw LibraryErrors.keyTaken(kind);
        }
        return toResponse(writer.withText(criterionId, text, userId, request.expectedVersion()));
    }

    /**
     * Baja logica de la cabecera; sus versiones quedan, porque las rubricas las siguen leyendo.
     *
     * @param kind           criterio o penalizacion
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     */
    @Override
    public void delete(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                       final UUID criterionId) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        final SavedCriterionEntity criterion = writer.lockLive(organizationId, cohortId, kind, criterionId);
        criterion.markDeleted(clock.instant());
        criteria.save(criterion);
    }

    private SavedCriterionEntity live(final LibraryKind kind, final UUID organizationId, final UUID cohortId,
                                      final UUID criterionId) {
        return criteria.findByIdAndOrganizationIdAndCourseCohortIdAndKindAndDeletedAtIsNull(criterionId, organizationId,
                cohortId, kind).orElseThrow(LibraryErrors::notFound);
    }

    private static CriterionText textOf(final SavedCriterionRequest request) {
        return new CriterionText(request.key(), request.name(), request.description());
    }

    private static SavedCriterionResponse toResponse(final SavedCriterionVersionEntity version) {
        return new SavedCriterionResponse(version.getSavedCriterionId(), version.getVersion(),
                version.getCriterionKey(), version.getName(), version.getDescription(), version.getCreatedAt());
    }
}
