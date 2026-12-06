package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import ar.edu.utn.frc.tup.p4.services.ContentEditor;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Edita un cuestionario creando una version nueva: la reciben los intentos que se abran despues, y los
 * intentos abiertos y entregados siguen con la suya.
 *
 * <p>Un intento queda atado al contenido con el que se abrio ({@code draft_attempt.content_id}): la vista
 * del alumno, el autoguardado y el cierre leen ese contenido, y la apertura toma el vigente mas nuevo
 * (HU64). Por eso la edicion compone un contenido nuevo con {@link ContentComposer}, con las mismas
 * validaciones que al componer, y nunca toca el anterior:</p>
 * <ul>
 *   <li>el anterior se da de baja solo si no tiene intentos; con intentos queda vivo para ellos, porque
 *   el cierre bloquea el contenido del intento y no encuentra uno dado de baja;</li>
 *   <li>las preguntas cambiadas se editan en las copias del contenido nuevo y, si el anterior se conserva
 *   por sus intentos, tambien en las suyas (D23): las entregas contestaron esa copia, asi que el recalculo
 *   (HU53) y la nota puesta a mano (O-6) tienen que verla; si solo se editara la copia nueva, el recalculo
 *   encontraria 0 entregas aunque el aviso previo haya dicho otra cosa. El contenido anterior no cambia
 *   de version: las entregas se recalculan, y un intento en curso se corrige con la clave vigente, como en
 *   cualquier edicion del banco.</li>
 * </ul>
 * <p>Todo va en una transaccion: un rechazo no deja ni el contenido nuevo ni la baja del anterior.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class JpaContentEditor implements ContentEditor {

    /** Largo maximo del enunciado que el historial guarda de cada pregunta editada. */
    private static final int STATEMENT_LIMIT = 120;

    /** Permisos del curso del cuestionario. */
    private final ContentAccessGuard access;

    /** Serializacion con la baja definitiva. */
    private final ChallengeLifecycleService lifecycle;

    /** Auditoria de las preguntas editadas. */
    private final ChallengeHistoryService history;

    /** Donde se lee, bloquea y da de baja el contenido. */
    private final ContentRepository contents;

    /** D23: el cambio de tipo no se admite con intentos abiertos. */
    private final OpenAttemptTypeGuard openAttemptTypeGuard;

    /** Si el contenido anterior tiene intentos que lo siguen usando. */
    private final ContentEditability editability;

    /** Las reglas de composicion, que la edicion no duplica. */
    private final ContentComposer composer;

    /** Las reglas de edicion de una pregunta, que se aplican igual a las copias del contenido nuevo. */
    private final ItemService items;

    /** De que copia es cada version que nombra el pedido. */
    private final ItemVersionRepository versions;

    /** La copia que nombra cada edicion, para buscar las anteriores. */
    private final ItemRepository itemRepository;

    /** D23 (D-B): las copias de versiones mas viejas que todavia contestan intentos. */
    private final EarlierQuestionCopies earlierCopies;

    /** Instante de la baja del contenido anterior. */
    private final Clock clock;

    /**
     * Crea la version nueva del cuestionario vigente.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId quien edita: el id que trae el gateway, nunca uno del body
     * @param contentId el contenido vigente que se edita
     * @param request   el cuestionario completo y las preguntas guardadas que cambiaron
     * @return el contenido nuevo, con su id, su puntaje total y su correccion
     */
    @Override
    public ComposedContentResponse edit(final UUID organizationId, final String teacherId, final UUID contentId,
                                        final EditContentRequest request) {
        final ComposeContentRequest content = request.content();
        lifecycle.requireActive(content.challengeId());
        final ContentEntity current = contents.lockById(contentId).orElseThrow(() -> missing(contentId));
        // HU11, D8: un docente de otra cohorte recibe 404 y no se entera de que el contenido existe.
        access.requireContentEditor(current, teacherId);
        if (!content.challengeId().equals(current.getChallengeId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "el challenge_id no es el del contenido");
        }
        final boolean isLatest = contents
                .findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(current.getChallengeId())
                .map(latest -> latest.getId().equals(contentId))
                .orElse(false);
        if (!isLatest) {
            throw notLatest();
        }
        final List<QuestionEdit> edits = request.questionEditsOrEmpty();
        final Map<Long, Long> copyOfVersion = edits.isEmpty() ? Map.of() : copyOfEachVersion(content);
        requireEditsInContent(current, copyOfVersion, edits);
        openAttemptTypeGuard.requireSameTypeInChallenge(organizationId, current.getChallengeId(), edits);

        final boolean keepsEarlier = editability.hasAttempts(organizationId, current.getChallengeId());
        if (!keepsEarlier) {
            current.markDeleted(clock.instant());
            contents.saveAndFlush(current);
        }
        final ComposedContentResponse edited = composer.composeForEdit(organizationId, teacherId, content);
        applyQuestionEdits(organizationId, teacherId, edited.contentId(), copyOfVersion, edits);
        if (keepsEarlier) {
            editEarlierCopies(organizationId, teacherId, edits);
        }
        final ContentEntity result = contents.findById(edited.contentId()).orElseThrow();
        final ChallengeOperation operation = !edits.isEmpty() ? ChallengeOperation.EDIT_QUESTION_TEXT
                : ContentCompositionRules.sameQuestions(current, content) ? ChallengeOperation.EDIT_CONFIG
                : ChallengeOperation.EDIT_QUESTIONS;
        history.record(result, operation, teacherId, null,
                Map.of("before", ChallengeHistoryService.snapshot(current),
                        "after", ChallengeHistoryService.snapshot(result),
                        "edited_item_ids", edits.stream().map(QuestionEdit::itemId).toList(),
                        "edited_questions", editedQuestions(result, copyOfVersion, edits)));
        return edited;
    }

    /**
     * Las preguntas editadas tal como quedaron en el contenido nuevo, para que el historial diga cual cambio: los ids
     * de copia cambian en cada version, y el resumen no trae enunciados.
     *
     * <p>Cada edicion se busca en el contenido nuevo por la copia de la que sale su pregunta
     * ({@code copyOfVersion}, la misma relacion que usa {@link #applyQuestionEdits}). Una que no se encuentra se
     * omite.</p>
     *
     * @param result        el contenido nuevo, con las ediciones ya aplicadas
     * @param copyOfVersion la copia anterior de cada version del pedido
     * @param edits         las preguntas guardadas que cambiaron
     * @return el orden y el enunciado, recortado a 120 caracteres, de cada pregunta editada
     */
    private static List<Map<String, Object>> editedQuestions(final ContentEntity result,
                                                             final Map<Long, Long> copyOfVersion,
                                                             final List<QuestionEdit> edits) {
        if (edits.isEmpty()) {
            return List.of();
        }
        final Map<Long, ContentItemEntity> questionOfCopy = new HashMap<>();
        for (final ContentItemEntity question : result.getItems()) {
            final Long copy = copyOfVersion.get(question.getItemVersion().getItem().getSourceItemVersionId());
            if (copy != null) {
                questionOfCopy.putIfAbsent(copy, question);
            }
        }
        final List<Map<String, Object>> questions = new ArrayList<>();
        for (final QuestionEdit edit : edits) {
            final ContentItemEntity question = questionOfCopy.get(edit.itemId());
            if (question != null) {
                questions.add(Map.of("order", question.getOrder(),
                        "statement", truncated(question.getItemVersion().getStatement())));
            }
        }
        return questions;
    }

    /**
     * El enunciado recortado a {@link #STATEMENT_LIMIT} caracteres, sin partir un par sustituto.
     *
     * @param statement el enunciado de la pregunta
     * @return el enunciado, o sus primeros caracteres si es mas largo
     */
    private static String truncated(final String statement) {
        return statement.codePointCount(0, statement.length()) <= STATEMENT_LIMIT ? statement
                : statement.substring(0, statement.offsetByCodePoints(0, STATEMENT_LIMIT));
    }

    /**
     * La copia a la que pertenece cada version que nombra el pedido.
     *
     * @param content el cuestionario pedido
     * @return el item de cada version
     */
    private Map<Long, Long> copyOfEachVersion(final ComposeContentRequest content) {
        return versions.findAllByIdInFetchingItem(content.items().stream()
                        .map(ContentItemRequest::itemVersionId).toList()).stream()
                .collect(Collectors.toMap(ItemVersionEntity::getId, version -> version.getItem().getId()));
    }

    /**
     * Solo se editan por aca las copias del cuestionario que se reemplaza y que siguen en el pedido: una
     * pregunta del banco se edita por el banco, y una que se saca del cuestionario no tiene que cambiar.
     *
     * @param current       el cuestionario que se reemplaza
     * @param copyOfVersion la copia de cada version del pedido
     * @param edits         las preguntas guardadas que cambiaron
     */
    private static void requireEditsInContent(final ContentEntity current, final Map<Long, Long> copyOfVersion,
                                              final List<QuestionEdit> edits) {
        final Set<Long> copies = current.getItems().stream()
                .map(question -> question.getItemVersion().getItem().getId())
                .collect(Collectors.toSet());
        for (final QuestionEdit edit : edits) {
            if (!copies.contains(edit.itemId()) || !copyOfVersion.containsValue(edit.itemId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "la pregunta editada " + edit.itemId() + " no esta en el cuestionario");
            }
        }
    }

    /**
     * Aplica los cambios de las preguntas guardadas a las copias del contenido nuevo.
     *
     * <p>Cada cambio pasa por la edicion del banco (validacion por tipo, curso archivado, confirmacion del
     * recalculo) y crea una version de la copia nueva; la pregunta del contenido nuevo pasa a esa version,
     * que es la que ve el alumno. El contenido nuevo todavia no tiene intentos, asi que nadie la vio antes.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId     el profesor que edita
     * @param contentId     el contenido nuevo
     * @param copyOfVersion la copia anterior de cada version del pedido
     * @param edits         las preguntas guardadas que cambiaron, ya validadas
     */
    private void applyQuestionEdits(final UUID organizationId, final String teacherId, final UUID contentId,
                                    final Map<Long, Long> copyOfVersion, final List<QuestionEdit> edits) {
        if (edits.isEmpty()) {
            return;
        }
        final Map<Long, QuestionEdit> editOfCopy = edits.stream()
                .collect(Collectors.toMap(QuestionEdit::itemId, edit -> edit));
        final ContentEntity edited = contents.findById(contentId).orElseThrow();
        for (final ContentItemEntity question : edited.getItems()) {
            final QuestionEdit edit = editOfCopy.get(copyOfVersion.get(question.getItemVersion().getItem()
                    .getSourceItemVersionId()));
            if (edit != null) {
                final Long version = items.updateItem(organizationId,
                        question.getItemVersion().getItem().getId(), edit.question(), teacherId).getItemVersionId();
                question.setItemVersion(versions.getReferenceById(version));
            }
        }
        contents.saveAndFlush(edited);
    }

    /**
     * D23: el mismo cambio, en las copias del contenido anterior que se conserva por sus intentos.
     *
     * <p>Las entregas contestaron esas copias: editarlas publica el pedido de recalculo sobre ellas (HU53) y
     * es lo que mide el aviso previo (HU51). Pasa por la edicion del banco, con la misma confirmacion y las
     * mismas validaciones que la copia nueva.</p>
     *
     * <p>D-B: la clave corregida llega tambien a las copias de versiones mas viejas que siguen con intentos
     * ({@link EarlierQuestionCopies}). Sin esto, desde la segunda edicion la correccion quedaba en la copia
     * del contenido reemplazado y las entregas de la primera version conservaban la clave anterior.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId el profesor que edita
     * @param edits     las preguntas guardadas que cambiaron, ya validadas contra el contenido anterior
     */
    private void editEarlierCopies(final UUID organizationId, final String teacherId, final List<QuestionEdit> edits) {
        for (final QuestionEdit edit : edits) {
            // Antes de editar la nombrada: la cadena se lee con las copias como estaban.
            final List<ItemEntity> older = earlierCopies.withAttempts(organizationId,
                    namedCopy(organizationId, edit.itemId()));
            items.updateItem(organizationId, edit.itemId(), edit.question(), teacherId);
            for (final ItemEntity earlier : older) {
                items.updateItem(organizationId, earlier.getId(), edit.question(), teacherId);
            }
        }
    }

    /**
     * La copia que nombra una edicion. {@code requireEditsInContent} ya la valido; si faltara, el 404 es el mismo
     * que daria {@code updateItem}.
     *
     * @param organizationId HU112: the caller's organization
     * @param itemId         la copia nombrada
     * @return la copia, viva y de la organizacion
     */
    private ItemEntity namedCopy(final UUID organizationId, final Long itemId) {
        return itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "no existe la pregunta " + itemId));
    }

    /**
     * Un contenido que no se pudo bloquear: si existe, otra edicion ya lo reemplazo.
     *
     * @param contentId el contenido pedido
     * @return 409 si ya no es el vigente, 404 si nunca existio
     */
    private ResponseStatusException missing(final UUID contentId) {
        return contents.existsById(contentId)
                ? notLatest()
                : new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido");
    }

    private static ResponseStatusException notLatest() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "el contenido no es el vigente del desafio");
    }
}
