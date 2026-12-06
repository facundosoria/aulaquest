package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricCriterionResponse;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricResponse;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedRubricCriterionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedRubricEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedRubricVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedRubricVersionEntity.RubricText;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionVersionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedRubricCriterionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedRubricRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedRubricVersionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.SavedRubricService;
import lombok.RequiredArgsConstructor;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * D24 T-R4 - La biblioteca de rubricas del curso.
 *
 * <p>Cada version de rubrica apunta a una version fija de cada criterio suelto: guardar la rubrica guarda los
 * criterios nuevos sueltos (en la misma transaccion) y reusa los que ya estaban si su texto no cambio. Si despues
 * se edita el criterio suelto, la rubrica no cambia sola. Los criterios que usa se bloquean siempre en el mismo
 * orden, para que dos rubricas que se guardan a la vez no se esperen una a la otra.</p>
 *
 * <p>Una rubrica puede ser de solo texto ({@code general_instructions} sin criterios): se crea, se edita con version
 * nueva y se da de baja igual que una con criterios.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SavedRubricServiceImpl implements SavedRubricService {

    /** Las cabeceras de las rubricas. */
    private final SavedRubricRepository rubrics;

    /** Sus versiones. */
    private final SavedRubricVersionRepository versions;

    /** Los criterios de cada version. */
    private final SavedRubricCriterionRepository rubricCriteria;

    /** Las versiones de los criterios sueltos que usan. */
    private final SavedCriterionVersionRepository criterionVersions;

    /** Guarda o reusa cada criterio suelto. */
    private final SavedCriterionWriter criterionLibrary;

    /** HU111: solo un docente del curso usa su biblioteca. */
    private final CourseBankGuard guard;

    /** Refresca la cabecera despues de esperar un bloqueo. */
    private final EntityManager entityManager;

    /** El reloj UTC de la aplicacion. */
    private final Clock clock;

    /**
     * El buscador: version vigente de cada rubrica viva del curso, con sus criterios, por nombre.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param q              el texto a buscar, o {@code null}
     * @param page           la pagina, base 0
     * @param size           el tamano de pagina
     * @return la pagina de rubricas
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<SavedRubricResponse> search(final LibraryKind kind, final UUID organizationId, final UUID cohortId,
                                                       final String userId, final String q,
                                                       final int page, final int size) {
        guard.requireItemReader(organizationId, cohortId, userId, LibraryErrors::notFound);
        PageOffsets.requireFits(page, size);
        final Page<SavedRubricVersionEntity> found = versions.searchLatest(organizationId, cohortId, kind,
                ItemListingQuery.likePattern(q), PageRequest.of(page, size));
        return new PageResponseDto<>(responses(found.getContent()), found.getNumber(), found.getSize(),
                found.getTotalElements(), found.getTotalPages());
    }

    /**
     * Una rubrica viva del curso en su version vigente; si no esta, 404.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     * @return la rubrica
     */
    @Override
    @Transactional(readOnly = true)
    public SavedRubricResponse get(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                   final UUID rubricId) {
        guard.requireItemReader(organizationId, cohortId, userId, LibraryErrors::notFound);
        live(kind, organizationId, cohortId, rubricId);
        return responses(List.of(latest(rubricId))).getFirst();
    }

    /**
     * Guarda la rubrica en su version 1, y cada criterio nuevo suelto en la misma transaccion.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param request        el pedido ya validado
     * @return la rubrica guardada
     */
    @Override
    public SavedRubricResponse create(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                      final SavedRubricRequest request) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        // saveAndFlush: la version se inserta en el momento (IDENTITY) y su FK necesita la cabecera ya escrita.
        final SavedRubricEntity rubric = rubrics.saveAndFlush(new SavedRubricEntity(UUID.randomUUID(),
                organizationId, cohortId, userId, clock.instant(), kind));
        return responses(List.of(writeVersion(new Target(kind, organizationId, cohortId, rubric.getId()), 1, request, userId)))
                .getFirst();
    }

    /**
     * Crea la version siguiente con la rubrica bloqueada.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     * @param request        el pedido ya validado
     * @return la rubrica en su version nueva
     */
    @Override
    public SavedRubricResponse update(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId,
                                      final UUID rubricId, final SavedRubricRequest request) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        lockLive(kind, organizationId, cohortId, rubricId);
        final int current = latest(rubricId).getVersion();
        LibraryErrors.requireExpectedVersion(request.expectedVersion(), current);
        final int next = current + 1;
        return responses(List.of(writeVersion(new Target(kind, organizationId, cohortId, rubricId), next, request, userId)))
                .getFirst();
    }

    /**
     * Baja logica de la cabecera; sus versiones y sus criterios sueltos quedan.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     */
    @Override
    public void delete(final LibraryKind kind, final UUID organizationId, final UUID cohortId, final String userId, final UUID rubricId) {
        guard.requireItemWriter(organizationId, cohortId, userId, LibraryErrors::notFound);
        final SavedRubricEntity rubric = lockLive(kind, organizationId, cohortId, rubricId);
        rubric.markDeleted(clock.instant());
        rubrics.save(rubric);
    }

    private SavedRubricVersionEntity writeVersion(final Target target, final int number,
                                                  final SavedRubricRequest request, final String userId) {
        final UUID rubricId = target.rubricId();
        // Una rubrica de solo texto no trae criterios: la version se guarda sin filas de criterios.
        final Set<Long> retained = number == 1 ? Set.of() : rubricCriteria
                .findAllBySavedRubricVersionIdInAndDeletedAtIsNullOrderBySavedRubricVersionIdAscPositionAsc(
                        List.of(latest(rubricId).getId())).stream()
                .map(SavedRubricCriterionEntity::getSavedCriterionVersionId).collect(Collectors.toSet());
        final List<SavedRubricCriterionRequest> criteria = request.criteria();
        criterionLibrary.lockInOrder(criteria);
        final SavedRubricVersionEntity version = versions.save(new SavedRubricVersionEntity(rubricId, number,
                new RubricText(request.name(), request.description(), request.generalInstructions()), userId,
                clock.instant()));
        final List<SavedRubricCriterionEntity> rows = new ArrayList<>(criteria.size());
        for (int index = 0; index < criteria.size(); index++) {
            final SavedRubricCriterionRequest criterion = criteria.get(index);
            final SavedCriterionVersionEntity used = criterionLibrary.forRubric(target.organizationId(),
                    target.cohortId(), target.kind(), criterion, userId, index, retained);
            rows.add(row(version, index, used, criterion));
        }
        rubricCriteria.saveAll(rows);
        return version;
    }

    private static SavedRubricCriterionEntity row(final SavedRubricVersionEntity version, final int index,
                                                  final SavedCriterionVersionEntity used,
                                                  final SavedRubricCriterionRequest criterion) {
        return new SavedRubricCriterionEntity(version.getId(), index + 1, used.getId(), criterion.weight());
    }

    /**
     * Arma las respuestas de varias versiones con dos consultas mas en total, no dos por rubrica.
     *
     * @param rubricVersions las versiones, en el orden en que se devuelven
     * @return sus respuestas, en el mismo orden
     */
    private List<SavedRubricResponse> responses(final List<SavedRubricVersionEntity> rubricVersions) {
        if (rubricVersions.isEmpty()) {
            return List.of();
        }
        final List<SavedRubricCriterionEntity> rows = rubricCriteria
                .findAllBySavedRubricVersionIdInAndDeletedAtIsNullOrderBySavedRubricVersionIdAscPositionAsc(
                        rubricVersions.stream().map(SavedRubricVersionEntity::getId).toList());
        final Map<Long, SavedCriterionVersionEntity> used = criterionVersions
                .findAllById(rows.stream().map(SavedRubricCriterionEntity::getSavedCriterionVersionId).toList())
                .stream().collect(Collectors.toMap(SavedCriterionVersionEntity::getId, Function.identity()));
        final Map<Long, List<SavedRubricCriterionResponse>> byVersion = rows.stream()
                .collect(Collectors.groupingBy(SavedRubricCriterionEntity::getSavedRubricVersionId,
                        Collectors.mapping(row -> criterionResponse(row, used.get(row.getSavedCriterionVersionId())),
                                Collectors.toList())));
        return rubricVersions.stream()
                .map(version -> new SavedRubricResponse(version.getSavedRubricId(), version.getVersion(),
                        version.getName(), version.getDescription(), version.getGeneralInstructions(),
                        byVersion.getOrDefault(version.getId(), List.of()), version.getCreatedAt()))
                .toList();
    }

    private static SavedRubricCriterionResponse criterionResponse(final SavedRubricCriterionEntity row,
                                                                  final SavedCriterionVersionEntity criterion) {
        return new SavedRubricCriterionResponse(criterion.getSavedCriterionId(), criterion.getVersion(),
                criterion.getCriterionKey(), criterion.getName(), criterion.getDescription(), row.getWeight());
    }

    private SavedRubricEntity live(final LibraryKind kind, final UUID organizationId, final UUID cohortId,
                                   final UUID rubricId) {
        return rubrics.findByIdAndOrganizationIdAndCourseCohortIdAndKindAndDeletedAtIsNull(rubricId, organizationId,
                cohortId, kind).orElseThrow(LibraryErrors::notFound);
    }

    private SavedRubricEntity lockLive(final LibraryKind kind, final UUID organizationId, final UUID cohortId,
                                       final UUID rubricId) {
        final SavedRubricEntity header = rubrics.lockForEdit(rubricId).orElseThrow(LibraryErrors::notFound);
        entityManager.refresh(header);
        if (header.isDeleted() || !organizationId.equals(header.getOrganizationId())
                || !cohortId.equals(header.getCourseCohortId()) || header.getKind() != kind) {
            throw LibraryErrors.notFound();
        }
        return header;
    }

    private SavedRubricVersionEntity latest(final UUID rubricId) {
        return versions.findFirstBySavedRubricIdAndDeletedAtIsNullOrderByVersionDesc(rubricId)
                .orElseThrow(LibraryErrors::notFound);
    }

    /**
     * La rubrica (o conjunto) a la que se le escribe una version.
     *
     * @param kind           rubrica o conjunto de penalizaciones
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param rubricId       la cabecera
     */
    private record Target(LibraryKind kind, UUID organizationId, UUID cohortId, UUID rubricId) {
    }
}
