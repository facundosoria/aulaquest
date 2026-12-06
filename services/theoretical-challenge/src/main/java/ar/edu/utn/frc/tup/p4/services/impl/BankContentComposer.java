package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository.OriginCount;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.ChallengeOriginPort;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Compone un contenido teorico con preguntas del banco propio del profesor (HU14).
 *
 * <p>Todo o nada: la transaccion abarca la validacion y el guardado, asi que un
 * pedido rechazado no deja ni el contenido ni una sola de sus preguntas (CA2).</p>
 *
 * <p>CI-72 (HU50): cada pregunta fija se copia al componer y el contenido apunta a
 * la copia, no a la version del banco. Asi cada copia pertenece a un solo
 * contenido (CI-05), y arreglarla en una comision no cambia las notas de otra.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class BankContentComposer implements ContentComposer {

    /** HU74: el mago se juega por sus propias rutas, asi que no se puede presentar como arcade. */
    static final String WIZARD_NOT_ARCADE = "presentation_mode: content.wizard.arcade_not_allowed";

    /** Por donde se leen las versiones de pregunta del banco (HU10). */
    private final ItemVersionRepository itemVersionRepository;

    /** HU50: donde se guardan las copias de las preguntas fijas. */
    private final ItemRepository itemRepository;

    /** HU50 y HU34: el alta de cada copia queda auditada como cualquier alta del banco. */
    private final ItemAuditRepository itemAuditRepository;

    /** Donde se guarda el contenido compuesto. */
    private final ContentRepository contentRepository;

    /** HU64: el profesor dueno de cada desafio. */
    private final ChallengeOwnerRepository owners;

    /** HU64: avisa al motor que el desafio ya tiene contenido. */
    private final ContentPersistedNotifier notifier;

    /** HU78: las reglas de armado del cuestionario del mago. */
    private final WizardQuizRules wizardRules;

    /** HU51: la cohorte de Cursos del contenido, validada e inmutable. */
    private final CourseCohortBinding cohortBinding;

    /** Si el profesor es docente del curso de una pregunta del banco. */
    private final CourseBankGuard courseBankGuard;

    /** Auditoria en la transaccion de composicion. */
    private final ChallengeHistoryService history;

    /** Permisos para restaurar una version historica. */
    private final ContentAccessGuard access;

    /** Serializacion con la baja definitiva. */
    private final ChallengeLifecycleService lifecycle;

    /** El Motor confirma el desafio antes de su primer contenido. */
    private final ChallengeOriginPort origin;

    /** Reparto equitativo: lo recibido por las entradas del desafio, para el conteo inicial de una pregunta nueva. */
    private final AttemptDrawnItemRepository drawnItems;

    /**
     * Valida contra el banco, calcula puntaje y correccion, y guarda.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId el profesor que trae el gateway
     * @param request   las preguntas con su orden y su puntaje
     * @return el contenido creado, con su id, su puntaje total y su correccion
     */
    @Override
    public ComposedContentResponse compose(final UUID organizationId, final String teacherId,
                                           final ComposeContentRequest request) {
        return composeVersion(organizationId, teacherId, request, null, true);
    }

    /**
     * Compone para la edicion, que registra el historial despues de modificar las preguntas copiadas.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId escritor
     * @param request contenido nuevo
     * @return version creada
     */
    @Override
    public ComposedContentResponse composeForEdit(final UUID organizationId, final String teacherId,
                                                  final ComposeContentRequest request) {
        return composeVersion(organizationId, teacherId, request, null, false);
    }

    /**
     * Compone otra version con las preguntas exactas de la version elegida.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId escritor del curso
     * @param challengeId desafio
     * @param sourceId version elegida
     * @param historyId entrada elegida del historial, o null; si viene, sus puntajes son los que se restauran (H-63)
     * @return nueva version
     */
    @Override
    public ComposedContentResponse restore(final UUID organizationId, final String teacherId,
                                           final UUID challengeId, final UUID sourceId, final Long historyId) {
        // Primero el lock: la version fuente se lee despues de cualquier cambio de puntajes en curso.
        lifecycle.requireActive(challengeId);
        final ContentEntity source = contentRepository.findById(sourceId)
                .filter(content -> challengeId.equals(content.getChallengeId())
                        && organizationId.equals(content.getOrganizationId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la version del desafio"));
        final ContentEntity current = contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .filter(content -> organizationId.equals(content.getOrganizationId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "el desafio no tiene cuestionario"));
        access.requireContentEditor(current, teacherId);
        // H-63: una edicion de puntajes cambia la version en su lugar; los puntajes que se restauran son los de la
        // entrada elegida, no los actuales.
        final Map<Long, BigDecimal> pointsOfEntry = historyId == null ? null
                : history.pointsAfter(organizationId, challengeId, sourceId, historyId);
        if (pointsOfEntry != null && source.getItems().stream()
                .anyMatch(item -> !pointsOfEntry.containsKey(item.getItemVersion().getId()))) {
            // Un snapshot que no cubre todas las preguntas mezclaria dos momentos: se rechaza entero.
            throw new TheoryException(TheoryErrorCode.THEORY_HISTORY_SNAPSHOT_INVALID,
                    "history_id: history.snapshot.invalid", Map.of());
        }
        final ComposeContentRequest request = new ComposeContentRequest(challengeId, source.getItems().stream()
                .map(item -> new ContentItemRequest(item.getItemVersion().getId(), item.getOrder(),
                        pointsOfEntry == null ? item.getPoints() : pointsOfEntry.get(item.getItemVersion().getId()),
                        item.getDrawRule() == null ? null : item.getDrawRule().getRuleNumber())).toList(),
                source.getGradeScale(), source.getQuizMode().name(), source.getPresentationMode(), source.getNavigation(),
                source.getLevelKind(), source.getCourseCohortId(), source.isShuffleQuestions(),
                source.getDrawRules().stream().filter(rule -> !rule.isDeleted())
                        .map(rule -> new DrawRuleRequest(rule.getRuleNumber(), rule.getDrawCount(),
                                rule.getDistributionMode())).toList(),
                source.isShowCorrection());
        return composeVersion(organizationId, teacherId, request, source, true);
    }

    private ComposedContentResponse composeVersion(final UUID organizationId, final String teacherId,
                                                   final ComposeContentRequest request,
                                                   final ContentEntity restoredFrom, final boolean recordHistory) {
        lifecycle.requireActive(request.challengeId());
        // Antes que nada: una escala invalida ni siquiera reclama el desafio (HU71 CA2).
        final int gradeScale = ContentCompositionRules.gradeScaleOf(request.gradeScale());
        final QuizMode quizMode = ContentCompositionRules.quizModeOf(request.quizMode());
        // HU74 + HU78: la vista comun del alumno responde 409 en el mago, asi que un mago en arcade no se podria jugar.
        if (quizMode == QuizMode.WIZARD && request.presentationModeOrDefault() == PresentationMode.ARCADE) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_WIZARD_ARCADE_NOT_ALLOWED, WIZARD_NOT_ARCADE);
        }
        final List<ItemVersionEntity> versions = ownVersionsOf(organizationId, teacherId, request.challengeId(),
                request.items(), restoredFrom);
        // HU78: antes de reclamar el desafio y de copiar, para que un rechazo no deje nada.
        // Se valida la version elegida; la copia (HU50) tiene el mismo payload y criterio.
        if (quizMode == QuizMode.WIZARD) {
            wizardRules.requireCompatible(request.items().stream().map(ContentItemRequest::itemVersionId).toList(),
                    versions);
        }

        // CI-73 sobre las preguntas de verdad, no sobre lo que haya mandado el
        // cliente (CA3): el tipo de cada version guardada decide. Con una sola
        // respuesta abierta (HU13) el contenido entero es DEFERRED.
        final CorrectionMode correction = CorrectionMode.requiredBy(versions.stream()
                .map(ItemVersionEntity::getType)
                .toList());
        // Bolsa de preguntas: lo que suma 100 es lo que recibe cada intento, no la bolsa entera.
        // Una abierta dentro de la bolsa es valida: el modo se decide por intento (ver EvaluationService).
        final BigDecimal totalPoints = FullScoreRule.requireFullScore(QuestionPoolRules.receivedPoints(request, quizMode));

        // HU64 CA3: solo la composicion que reclama el desafio avisa al motor.
        final boolean firstForChallenge = claim(organizationId, teacherId, request.challengeId());
        // El primer reclamo no le cree al pedido: la organizacion, el autor y el curso del desafio los sabe el Motor.
        // Si el Motor rechaza, la transaccion se revierte con la fila de challenge_owner.
        final UUID requestedCohort = firstForChallenge
                ? origin.confirmFirstClaim(organizationId, request.challengeId(), teacherId, request.courseCohortId())
                : request.courseCohortId();
        // HU51 (CI-54): despues del reclamo, para que solo el duenio del desafio llegue a preguntarle a Cursos.
        final UUID courseCohortId = cohortBinding.resolve(organizationId, teacherId, request.challengeId(),
                requestedCohort);
        // An agent only composes on a DRAFT challenge, on every composition and not only the first one. It runs after
        // the ownership and cohort checks so that another professor's challenge answers 404 like an unknown one and
        // its state is never revealed. If the Engine does not answer, the composition fails closed (503) and the
        // transaction rolls back the claim.
        if (AgentContext.isAgent()) {
            origin.requireDraft(organizationId, request.challengeId());
        }

        final Instant composedAt = compositionTimeFor(request.challengeId());
        final List<ItemVersionEntity> copies = copiesOf(versions, teacherId, composedAt);
        final ContentEntity content = new ContentEntity(organizationId, UUID.randomUUID(), teacherId, composedAt);
        content.setChallengeId(request.challengeId());
        content.setTotalPoints(totalPoints);
        content.setCorrection(correction);
        content.setGradeScale(gradeScale);
        content.setQuizMode(quizMode);
        content.setPresentationMode(request.presentationModeOrDefault());
        content.setNavigation(request.navigationOrDefault());
        content.setShuffleQuestions(request.shuffleQuestionsOrDefault());
        content.setShowCorrection(request.showCorrectionOrDefault());
        content.setLevelKind(request.levelKindOrDefault());
        content.setCourseCohortId(courseCohortId);
        // F-01: la version nueva nace de la cohorte cuando el desafio tiene curso; si no, del profesor.
        content.assignOwnership(courseCohortId, teacherId);
        final Map<Integer, ContentDrawRuleEntity> rules = request.drawRulesOrEmpty().stream()
                .collect(Collectors.toMap(DrawRuleRequest::rule,
                        rule -> content.addDrawRule(rule.rule(), rule.drawCount(), rule.distributionModeOrDefault())));
        for (int i = 0; i < request.items().size(); i++) {
            final ContentItemRequest item = request.items().get(i);
            final ContentItemEntity question = content.addItem(copies.get(i), item.order(), item.points());
            question.setDrawRule(item.drawRule() == null ? null : rules.get(item.drawRule()));
            // llm 4.109.0: la pregunta arranca con los terminos que el profesor dejo en el banco.
            question.setKeyTerms(copies.get(i).getItem().getKeyTerms());
        }

        final Optional<ContentEntity> previous = contentRepository
                .findFirstByChallengeIdOrderByCreatedAtDesc(request.challengeId());
        // Reparto equitativo: lifecycle.requireActive ya bloqueo al dueno del desafio, asi que lo recibido no
        // cambia mientras se calcula. El primer contenido de un desafio arranca en 0, que es el valor por defecto.
        if (previous.isPresent() && content.hasBalancedRules()) {
            BalancedDistributionOffsets.assign(content, previous.get(),
                    drawnItems.countReceivedByOrigin(request.challengeId()).stream()
                            .collect(Collectors.toMap(OriginCount::originItemId, OriginCount::received)));
        }
        final ContentEntity saved = contentRepository.saveAndFlush(content);
        if (recordHistory) {
            recordComposition(teacherId, request, restoredFrom, previous, saved);
        }
        if (firstForChallenge) {
            notifier.contentPersisted(saved);
        }
        return new ComposedContentResponse(saved.getId(), saved.getTotalPoints(), saved.getCorrection(),
                saved.getGradeScale(), saved.getQuizMode(), saved.getPresentationMode(), saved.getNavigation(),
                saved.getLevelKind());
    }

    /**
     * Reclama el desafio para el profesor, o confirma que ya era suyo.
     *
     * <p>Sin esto, cualquier profesor podia componer sobre el {@code challengeId} de
     * otro y los intentos nuevos pasaban a recibir su cuestionario, porque el motor
     * abre sobre el contenido mas nuevo. La clave primaria de {@code challenge_owner}
     * hace el reclamo atomico: de dos composiciones simultaneas del mismo desafio
     * nuevo gana una, y la otra recibe 409 y puede reintentar.</p>
     *
     * <p>HU112: a challenge already claimed in another organization answers 404, the same as a challenge
     * that does not exist for the caller, so its owner is not revealed. A challenge nobody claimed yet is
     * confirmed with the engine right after this claim ({@link ChallengeOriginPort}).</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId   el profesor que compone
     * @param challengeId el desafio del motor
     * @return si este llamado reclamo el desafio, o sea si es su primer contenido
     */
    private boolean claim(final UUID organizationId, final String teacherId, final UUID challengeId) {
        final Optional<ChallengeOwnerEntity> owner = owners.findLockedByChallengeId(challengeId);
        if (owner.isPresent()) {
            if (!organizationId.equals(owner.get().getOrganizationId())) {
                throw new OwnershipDeniedException(HttpStatus.NOT_FOUND, "no existe el desafio " + challengeId);
            }
            final ContentEntity previous = contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                    .orElseThrow();
            // F-01: un desafio con cohorte es del cuerpo docente; el autor ya no es la regla de acceso.
            if (previous.cohortIdForAccess() == null && !teacherId.equals(previous.getAuthorId())) {
                throw new OwnershipDeniedException(HttpStatus.NOT_FOUND, "no existe el desafio " + challengeId);
            }
            return false;
        }
        try {
            owners.saveAndFlush(new ChallengeOwnerEntity(challengeId, organizationId, teacherId, Instant.now()));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "otro pedido esta componiendo el mismo desafio, reintenta", ex);
        }
        return true;
    }

    /**
     * HU50 (CI-72), issue #102: una recomposicion siempre sucede a la anterior en la precision de la base.
     *
     * <p>Los lotes pueden terminar dentro del mismo tick del reloj. En una recomposicion, la fila
     * existente del propietario queda bloqueada y serializa la eleccion de la marca temporal.
     * En dos primeras composiciones simultaneas no hay una fila previa que bloquear: la PK de
     * {@code challenge_owner} rechaza uno de los reclamos y su transaccion se revierte completa.
     * Asi se conserva un unico contenido vigente tambien en ese caso.</p>
     *
     * @param challengeId desafio cuya version vigente se reemplaza
     * @return instante en microsegundos, estrictamente posterior al ultimo contenido del desafio
     */
    private Instant compositionTimeFor(final UUID challengeId) {
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .map(ContentEntity::getCreatedAt)
                .filter(previous -> !previous.isBefore(now))
                .map(previous -> previous.plus(1, ChronoUnit.MICROS))
                .orElse(now);
    }

    /**
     * CI-72 - Copia cada pregunta fija y devuelve la version que va a usar el
     * contenido (HU50).
     *
     * <p>Corre en la transaccion de la composicion: si algo falla despues, no queda
     * ni el contenido ni una copia suelta. Las copias son del profesor que compone,
     * que es tambien el dueno de las preguntas del banco que se eligieron.</p>
     *
     * <p>Cada copia deja su {@code CREATE} en {@code item_audit}, igual que un alta
     * desde el banco: si despues se edita, el historial (HU34) no tiene un item
     * editado que nunca se creo.</p>
     *
     * @param versions   las versiones elegidas, en el orden del pedido
     * @param teacherId  el profesor que compone
     * @param composedAt el instante de la composicion
     * @return la version 1 de cada copia, alineada una a una con {@code versions}
     */
    private List<ItemVersionEntity> copiesOf(final List<ItemVersionEntity> versions, final String teacherId,
                                             final Instant composedAt) {
        final List<ItemEntity> copies = versions.stream()
                .map(version -> ItemEntity.copyOf(version, teacherId, composedAt))
                .toList();
        final List<ItemEntity> saved = itemRepository.saveAll(copies);
        itemAuditRepository.saveAll(saved.stream()
                .map(copy -> new ItemAuditEntity(copy.getId(), teacherId, AuditOperation.CREATE, composedAt))
                .toList());
        return saved.stream()
                .map(ItemEntity::getLatestVersion)
                .toList();
    }

    /**
     * Las versiones pedidas, en el mismo orden del pedido, si todas estan en el banco del profesor.
     *
     * <p>Una pregunta sin curso es del banco de su autor. Una con curso es del banco de todos los docentes del
     * curso, autores o no: Cursos decide, ahora y para cada curso, si el profesor lo es. Va aca y no despues de
     * resolver la cohorte del contenido, para que quien no es docente reciba el mismo rechazo con una pregunta
     * ajena, una inexistente o una dada de baja. Quien dejo el curso deja de poder componer con lo que escribio
     * ahi.</p>
     *
     * <p>Una sola consulta para todas las preguntas, no una por pregunta.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId el profesor que compone
     * @param challengeId desafio cuyo cuestionario se recompone
     * @param items     las preguntas pedidas
     * @param restoredFrom origen autorizado de restauracion, o null
     * @return las versiones, alineadas una a una con {@code items}
     */
    private List<ItemVersionEntity> ownVersionsOf(final UUID organizationId, final String teacherId,
                                                  final UUID challengeId, final List<ContentItemRequest> items,
                                                  final ContentEntity restoredFrom) {
        final Set<Long> composedItems = contentRepository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .map(content -> content.getItems().stream().map(question -> question.getItemVersion().getItem().getId())
                        .collect(Collectors.toSet())).orElse(Set.of());
        final Set<Long> restoredVersions = restoredFrom == null ? Set.of() : restoredFrom.getItems().stream()
                .map(item -> item.getItemVersion().getId()).collect(Collectors.toSet());
        final List<Long> ids = items.stream().map(ContentItemRequest::itemVersionId).toList();
        final Map<Long, ItemVersionEntity> found = itemVersionRepository.findAllByIdInFetchingItem(ids).stream()
                .collect(Collectors.toMap(ItemVersionEntity::getId, Function.identity()));
        final Set<UUID> coursesOfTeacher = new HashSet<>();

        return ids.stream().map(id -> {
            final ItemVersionEntity version = found.get(id);
            // Una pregunta que no existe y una que es de otro profesor reciben la
            // misma respuesta a proposito: distinguirlas convertiria el endpoint
            // en una forma de averiguar que ids existen en el banco ajeno. Del
            // enunciado no se dice nada, ni siquiera que no se puede leer.
            // HU112: a question of another organization is not in the bank either.
            if (version == null || !organizationId.equals(version.getItem().getOrganizationId())
                    || !inBankOf(version, id, teacherId, composedItems, restoredVersions, coursesOfTeacher)) {
                throw new OwnershipDeniedException("la pregunta " + id + " no esta en tu banco");
            }
            // La dada de baja si se nombra, y es otro caso: la pregunta es suya y
            // el profesor tiene derecho a saber cual de las que eligio ya no sirve
            // (escenario 3). La baja vive en el item y no en la version (HU11),
            // asi que se mira el item del que cuelga.
            if (version.getItem().getDeletedAt() != null && !restoredVersions.contains(id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "la pregunta " + id + " esta dada de baja");
            }
            return version;
        }).toList();
    }

    /**
     * Si la version esta en el banco del profesor: ya es de este cuestionario, es de su curso, o es suya y no tiene
     * curso.
     *
     * @param version          la version pedida
     * @param versionId        su id, tal como se pidio
     * @param teacherId        el profesor que compone
     * @param composedItems    las preguntas que ya tiene el cuestionario que se recompone
     * @param restoredVersions las versiones de la restauracion en curso
     * @param coursesOfTeacher los cursos de los que Cursos ya confirmo que es docente, para no preguntar dos veces
     * @return {@code true} si la pregunta esta en el banco del profesor
     */
    private boolean inBankOf(final ItemVersionEntity version, final Long versionId, final String teacherId,
                             final Set<Long> composedItems, final Set<Long> restoredVersions,
                             final Set<UUID> coursesOfTeacher) {
        final ItemEntity item = version.getItem();
        if (composedItems.contains(item.getId()) || restoredVersions.contains(versionId)) {
            return true;
        }
        final UUID course = item.getCourseCohortId();
        if (course == null) {
            return teacherId.equals(item.getAuthorId());
        }
        if (coursesOfTeacher.contains(course)) {
            return true;
        }
        try {
            courseBankGuard.requireItemReader(item.getOrganizationId(), course, teacherId,
                    () -> new OwnershipDeniedException("no es docente del curso"));
        } catch (OwnershipDeniedException notTeacher) {
            return false;
        }
        coursesOfTeacher.add(course);
        return true;
    }

    private void recordComposition(final String teacherId, final ComposeContentRequest request,
                                   final ContentEntity restoredFrom, final Optional<ContentEntity> previous,
                                   final ContentEntity saved) {
        final ChallengeOperation operation = restoredFrom != null ? ChallengeOperation.RESTORE
                : previous.isEmpty() ? ChallengeOperation.CREATE
                : ContentCompositionRules.sameQuestions(previous.get(), request)
                        && ContentCompositionRules.configurationChanged(previous.get(), saved)
                        ? ChallengeOperation.EDIT_CONFIG : ChallengeOperation.EDIT_QUESTIONS;
        history.record(saved, operation, teacherId, restoredFrom == null ? null : restoredFrom.getId(),
                Map.of("before", previous.map(ChallengeHistoryService::snapshot).orElse(Map.of()),
                        "after", ChallengeHistoryService.snapshot(saved)));
    }
}
