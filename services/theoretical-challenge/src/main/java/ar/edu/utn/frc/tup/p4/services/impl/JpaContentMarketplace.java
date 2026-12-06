package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentCopyEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentCopyRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.ContentMarketplace;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * HU89: la copia y la vista previa del contenido de un desafio publicado en el marketplace del
 * motor (G09-HU46, contrato de la issue #82).
 *
 * <p>La copia es idempotente por desafio destino. Primero se busca una copia ya hecha para ese
 * destino, antes de mirar el origen: si el motor perdio la respuesta y reintenta despues de que
 * el autor edito o retiro el original, todavia recupera la copia que se hizo. Una copia nueva
 * guarda contenido, preguntas, versiones, dueno del desafio, registro de la copia y aviso al
 * motor en una sola transaccion: o queda todo o no queda nada.</p>
 *
 * <p>Cada pregunta se copia desde su version vigente, la de la clave con la que se corrige
 * (CI-68), con {@link ItemEntity#copyOf}: queda como la copia de un contenido (CI-72), del
 * profesor que copia, y sin vinculo con la del autor original.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class JpaContentMarketplace implements ContentMarketplace {

    /** TIP-02: mezcla privada y estable entre lecturas. */
    private final ShuffleSeed shuffleSeed;

    /** La revision pedida ya no es la del contenido vigente: el motor no copia otra definicion. */
    static final String STALE_REVISION = "source_revision: content.copy.stale_revision";

    /** El destino ya tiene una copia con otros datos, o ya tiene contenido propio. */
    static final String DESTINATION_TAKEN = "new_challenge_id: content.copy.destination_taken";

    /** El desafio no tiene contenido vigente. */
    private static final String NO_CONTENT = OrganizationGuard.NO_CHALLENGE_CONTENT;

    /** Contenidos y su bloqueo. */
    private final ContentRepository contents;

    /** Las copias confirmadas, por destino. */
    private final ContentCopyRepository copies;

    /** HU64: el dueno de cada desafio. */
    private final ChallengeOwnerRepository owners;

    /** Donde se guardan las preguntas copiadas. */
    private final ItemRepository items;

    /** HU34: el alta de cada pregunta copiada queda auditada. */
    private final ItemAuditRepository audits;

    /** HU64: el aviso de primer contenido. */
    private final ContentPersistedNotifier notifier;

    /** Para leer el payload y el criterio guardados como texto. */
    private final JsonMapper mapper;

    /** La hora de la aplicacion (CI-76). */
    private final Clock clock;

    /** F-01: valida la cohorte destino contra Cursos. */
    private final CourseBankGuard courseBankGuard;

    /**
     * Copia el contenido vigente, o devuelve la copia que ya se hizo para ese destino.
     *
     * @param sourceChallengeId el desafio publicado
     * @param request           revision esperada, destino y profesor
     * @return la copia, y si se creo en este llamado
     */
    @Override
    public Copy copy(final UUID sourceChallengeId, final ContentCopyRequest request) {
        final String target = request.targetProfessorId().toString();
        final UUID destinationCohort = request.destinationCourseCohortId();
        final Optional<ContentCopyEntity> previous = confirmedCopy(request.newChallengeId());
        if (previous.isPresent()) {
            return replay(previous.get(), sourceChallengeId, request.sourceRevision(), target, destinationCohort);
        }

        // F-01: la llamada a Cursos va antes del bloqueo del origen, para que un Cursos lento no deje la fila
        // bloqueada. Con la organizacion de la peticion alcanza; sin ella se valida despues, con la del origen.
        final UUID callerOrganization = callerOrganization();
        final boolean destinationChecked = destinationCohort != null && callerOrganization != null;
        if (destinationChecked) {
            courseBankGuard.requireWriter(callerOrganization, destinationCohort, target);
        }
        final ContentEntity source = contents.findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(
                        sourceChallengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NO_CONTENT));
        // Dos pedidos identicos simultaneos se ordenan en el bloqueo: cuando este lo obtiene, el otro ya
        // confirmo su copia. Es un reintento y se contesta como tal (200), no como un destino ocupado.
        final Optional<ContentCopyEntity> raced = confirmedCopy(request.newChallengeId());
        if (raced.isPresent()) {
            return replay(raced.get(), sourceChallengeId, request.sourceRevision(), target, destinationCohort);
        }
        final String revision = ContentRevision.of(source);
        if (!revision.equals(request.sourceRevision())) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COPY_STALE_REVISION, STALE_REVISION);
        }

        if (destinationCohort != null && !destinationChecked) {
            // F-01: el id viene del motor y pasa a ser el dueno del contenido; Cursos confirma que la cohorte
            // existe en la organizacion y que quien copia la escribe. Antes de reclamar el destino.
            courseBankGuard.requireWriter(source.getOrganizationId(), destinationCohort, target);
        }
        final Instant now = clock.instant();
        claim(request.newChallengeId(), source.getOrganizationId(), target, now);
        final ContentEntity copy = copyOf(source, request.newChallengeId(), target, destinationCohort, revision, now);
        try {
            copies.saveAndFlush(new ContentCopyEntity(request.newChallengeId(), sourceChallengeId, source.getId(),
                    revision, target, destinationCohort, copy.getId(), now));
        } catch (DataIntegrityViolationException ex) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN, DESTINATION_TAKEN, ex);
        }
        notifier.contentPersisted(copy);
        return new Copy(new ContentCopyResponse(request.newChallengeId(), copy.getId(), target), true);
    }

    /**
     * La copia confirmada para un destino; una dada de baja no cuenta.
     *
     * @param newChallengeId el desafio destino
     * @return la copia, o vacio
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<ContentCopyResponse> findCopy(final UUID newChallengeId) {
        return confirmedCopy(newChallengeId).map(JpaContentMarketplace::responseOf);
    }

    /**
     * La copia viva de un destino. El POST y la consulta la buscan igual, asi nunca contestan
     * distinto sobre el mismo destino.
     *
     * @param newChallengeId el desafio destino
     * @return la copia sin dar de baja, o vacio
     */
    private Optional<ContentCopyEntity> confirmedCopy(final UUID newChallengeId) {
        return copies.findById(newChallengeId).filter(found -> !found.isDeleted());
    }

    /**
     * El contenido vigente con su revision, armado como lo veria un alumno.
     *
     * @param challengeId el desafio del motor
     * @return la vista previa y la revision
     */
    @Override
    @Transactional(readOnly = true)
    public ContentDescriptorResponse describe(final UUID challengeId) {
        final ContentEntity content = contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NO_CONTENT));
        final List<ContentDescriptorResponse.Question> questions = ContentRevision.activeQuestions(content).stream()
                .map(this::describe)
                .toList();
        return new ContentDescriptorResponse(challengeId, content.getId(), ContentRevision.of(content),
                content.getTotalPoints(), content.getCorrection(), content.getGradeScale(), content.getQuizMode(),
                content.getPresentationMode(), content.getNavigation(), content.getLevelKind(), questions,
                content.isShuffleQuestions(), content.getDrawRules().stream().filter(rule -> !rule.isDeleted())
                        .map(rule -> new DrawRuleRequest(rule.getRuleNumber(), rule.getDrawCount(),
                                rule.getDistributionMode())).toList());
    }

    /**
     * Un reintento del motor: el mismo pedido devuelve la misma copia, sin mirar el origen.
     *
     * @param previous          la copia ya confirmada para el destino
     * @param sourceChallengeId el origen pedido ahora
     * @param sourceRevision    la revision pedida ahora
     * @param target            el profesor pedido ahora
     * @param destinationCohort F-01: la cohorte destino pedida ahora, o {@code null}
     * @return la copia existente
     */
    private static Copy replay(final ContentCopyEntity previous, final UUID sourceChallengeId,
                               final String sourceRevision, final String target, final UUID destinationCohort) {
        if (!previous.getSourceChallengeId().equals(sourceChallengeId)
                || !previous.getSourceRevision().equals(sourceRevision)
                || !previous.getTargetProfessorId().equals(target)
                || !Objects.equals(previous.getDestinationCourseCohortId(), destinationCohort)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN, DESTINATION_TAKEN);
        }
        return new Copy(responseOf(previous), false);
    }

    /**
     * HU64: el desafio destino queda del profesor que copia. Un destino que ya tiene dueno ya
     * tiene contenido propio, y la copia no lo pisa.
     *
     * <p>HU112: the destination belongs to the organization of the source content. Copying between
     * organizations is out of scope until the engine asserts the target organization (plan F2).</p>
     *
     * @param newChallengeId el desafio destino
     * @param organizationId HU112: the organization of the source content
     * @param target         el profesor que copia
     * @param now            el instante de la copia
     */
    private void claim(final UUID newChallengeId, final UUID organizationId, final String target,
                       final Instant now) {
        if (owners.existsById(newChallengeId)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN, DESTINATION_TAKEN);
        }
        try {
            owners.saveAndFlush(new ChallengeOwnerEntity(newChallengeId, organizationId, target, now));
        } catch (DataIntegrityViolationException ex) {
            // Dos copias simultaneas al mismo destino: gana una y la otra lo reintenta como replay.
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_COPY_DESTINATION_TAKEN, DESTINATION_TAKEN, ex);
        }
    }

    /**
     * Arma y guarda el contenido nuevo, con la misma configuracion, orden y puntajes que el
     * origen, apuntando a copias de sus preguntas.
     *
     * @param source         el contenido vigente del desafio publicado, bloqueado
     * @param newChallengeId el desafio destino
     * @param target         el profesor que copia
     * @param destinationCohort F-01: la cohorte destino de la copia, o {@code null} para el banco personal
     * @param revision       la revision que se verifico y se guarda como provenance
     * @param now            el instante de la copia
     * @return el contenido nuevo, guardado
     */
    private ContentEntity copyOf(final ContentEntity source, final UUID newChallengeId, final String target,
                                 final UUID destinationCohort, final String revision, final Instant now) {
        final List<ContentItemEntity> questions = ContentRevision.activeQuestions(source);
        final List<ItemEntity> copiedItems = items.saveAll(questions.stream()
                .map(question -> ItemEntity.copyOf(question.getItemVersion().gradingVersion(), target, now))
                .toList());
        audits.saveAll(copiedItems.stream()
                .map(item -> new ItemAuditEntity(item.getId(), target, AuditOperation.CREATE, now))
                .toList());

        // HU112: the copy stays in the source's organization, like the copied questions (ItemEntity.copyOf).
        final ContentEntity copy = new ContentEntity(source.getOrganizationId(), UUID.randomUUID(), target, now);
        copy.setChallengeId(newChallengeId);
        // F-01: la copia con cohorte destino pertenece a esa cohorte; sin cohorte, al profesor que copia.
        copy.setCourseCohortId(destinationCohort);
        copy.assignOwnership(destinationCohort, target);
        copy.recordProvenance(source, revision);
        copy.setTotalPoints(source.getTotalPoints());
        copy.setCorrection(source.getCorrection());
        copy.setGradeScale(source.getGradeScale());
        copy.setQuizMode(source.getQuizMode());
        copy.setPresentationMode(source.getPresentationMode());
        copy.setNavigation(source.getNavigation());
        copy.setShuffleQuestions(source.isShuffleQuestions());
        copy.setShowCorrection(source.isShowCorrection());
        copy.setLevelKind(source.getLevelKind());
        // Bolsa de preguntas: la copia sortea igual que el origen. Es otro desafio, asi que el reparto
        // equitativo arranca de cero: no se copian los desplazamientos.
        final Map<Integer, ContentDrawRuleEntity> rules = source.getDrawRules().stream()
                .filter(rule -> !rule.isDeleted())
                .collect(Collectors.toMap(ContentDrawRuleEntity::getRuleNumber,
                        rule -> copy.addDrawRule(rule.getRuleNumber(), rule.getDrawCount(), rule.getDistributionMode())));
        for (int i = 0; i < questions.size(); i++) {
            final ContentItemEntity question = questions.get(i);
            final ContentItemEntity copied = copy.addItem(copiedItems.get(i).getLatestVersion(), question.getOrder(),
                    question.getPoints());
            copied.setDrawRule(question.getDrawRule() == null ? null : rules.get(question.getDrawRule().getRuleNumber()));
            // llm 4.109.0: la copia conserva los terminos del profesor.
            copied.setKeyTerms(question.getKeyTerms());
        }
        return contents.save(copy);
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private ContentDescriptorResponse.Question describe(final ContentItemEntity question) {
        final ItemVersionEntity version = question.getItemVersion().gradingVersion();
        final ReadableContent.Question readable = new ReadableContent.Question(version.getId(),
                version.getStatement(), version.getType().name(), question.getPoints(),
                mapper.readTree(version.getPayload()), mapper.readTree(version.getCriterion()));
        return new ContentDescriptorResponse.Question(question.getOrder(), question.getPoints(),
                readable.type(), readable.statement(),
                VisiblePayload.preview(readable, shuffleSeed.derive("preview:" + readable.itemVersionId())),
                question.getDrawRule() == null ? null : question.getDrawRule().getRuleNumber());
    }

    private static ContentCopyResponse responseOf(final ContentCopyEntity copy) {
        return new ContentCopyResponse(copy.getNewChallengeId(), copy.getContentId(), copy.getTargetProfessorId());
    }

    /**
     * La organizacion de la peticion en curso.
     *
     * @return la organizacion del principal del gateway, o {@code null} si no hay
     */
    private static UUID callerOrganization() {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof GatewayPrincipal principal
                ? principal.organizationId() : null;
    }
}
