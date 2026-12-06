package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermDto;
import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermsResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * llm 4.109.0 - Lo que el profesor deja para el corrector sin IA del Tema 07 mientras corrige: los terminos clave de
 * una pregunta abierta (con sus sinonimos).
 *
 * <p>Los terminos valen para todas las entregas de la pregunta en el cuestionario y se copian a la pregunta del
 * banco, asi el proximo cuestionario que la use arranca con ellos. Al cambiar algo, las respuestas que siguen
 * esperando al profesor vuelven a pedir la sugerencia, con una clave nueva; las que ya tienen nota no cambian.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KeyTermsService {

    /** Las sugerencias que se vuelven a pedir: las que habia, las pedidas y las que no se consiguieron. */
    static final Set<SuggestionStatus> SUGGEST_AGAIN = Set.of(SuggestionStatus.SUGGESTED, SuggestionStatus.REQUESTED,
            SuggestionStatus.UNAVAILABLE);

    /** El mensaje de una correccion que no existe o es ajena. */
    private static final String CORRECTION_NOT_FOUND = "no existe la correccion";

    /** Las correcciones manuales. */
    private final ManualCorrectionRepository corrections;

    /** El banco, para guardar los terminos en la pregunta de origen. */
    private final ItemRepository items;

    /** Quien puede corregir el cuestionario. */
    private final ContentAccessGuard access;

    /** Para leer y escribir el JSON guardado. */
    private final JsonMapper mapper;

    /** El reloj de la aplicacion. */
    private final Clock clock;

    /**
     * Los terminos de la pregunta de una correccion.
     *
     * @param teacherId    quien corrige
     * @param correctionId la correccion
     * @return los terminos guardados; vacia si los elige el Tema 07
     */
    @Transactional(readOnly = true)
    public KeyTermsResponse read(final String teacherId, final UUID correctionId) {
        final ContentItemEntity question = openQuestionOf(teacherId, correctionId);
        return new KeyTermsResponse(question.getId(), TeacherCorrectorInputs.keyTerms(mapper, question.getKeyTerms()),
                question.getKeyTermsRevision(), 0);
    }

    /**
     * Reemplaza los terminos de la pregunta de una correccion, para todas sus entregas, y vuelve a pedir la sugerencia
     * de las que siguen esperando al profesor.
     *
     * @param teacherId    quien corrige
     * @param correctionId la correccion desde la que los cambio
     * @param terms        los terminos; vacia vuelve a los del Tema 07
     * @return los terminos guardados y cuantas respuestas vuelven a pedir la sugerencia
     */
    @Transactional
    public KeyTermsResponse replace(final String teacherId, final UUID correctionId, final List<KeyTermDto> terms) {
        final ContentItemEntity question = openQuestionOf(teacherId, correctionId);
        final String json = TeacherCorrectorInputs.keyTermsJson(mapper, terms);
        question.replaceKeyTerms(json);
        saveInBank(question.getItemVersion().getItem(), json);
        final int requested = suggestAgain(List.of(question.getId()));
        log.info("[TERMINOS] Terminos del profesor guardados | contentItemId={} terminos={} revision={} "
                        + "pedidasDeNuevo={}", question.getId(), terms.size(), question.getKeyTermsRevision(), requested);
        return new KeyTermsResponse(question.getId(), TeacherCorrectorInputs.keyTerms(mapper, json),
                question.getKeyTermsRevision(), requested);
    }

    // La pregunta abierta de la correccion, si quien llama la corrige. Una correccion ajena es 404, como al
    // re-analizar: no se revela que existe.
    private ContentItemEntity openQuestionOf(final String teacherId, final UUID correctionId) {
        final ManualCorrectionRepository.Target target = corrections.findTarget(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        final ContentEntity content = access.forEvaluation(target.evaluationId());
        access.requireCorrector(content, teacherId);
        final ContentItemEntity question = content.getItems().stream()
                .filter(item -> item.getId().equals(target.contentItemId()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        if (question.getItemVersion().getType() != ItemType.OPEN_ANSWER) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "los terminos clave son solo para preguntas abiertas");
        }
        return question;
    }

    // Los terminos tambien quedan en la pregunta del banco de la que salio la copia del cuestionario: el proximo
    // cuestionario que la use arranca con ellos.
    private void saveInBank(final ItemEntity copy, final String json) {
        copy.setKeyTerms(json);
        if (copy.getSourceItemId() != null) {
            items.findById(copy.getSourceItemId()).ifPresent(bank -> bank.setKeyTerms(json));
        }
    }

    private int suggestAgain(final Collection<Long> contentItemIds) {
        if (contentItemIds.isEmpty()) {
            return 0;
        }
        final Instant now = clock.instant();
        final List<ManualCorrectionEntity> pending = corrections.findToSuggestAgain(contentItemIds, SUGGEST_AGAIN, now);
        pending.forEach(correction -> correction.requestSuggestionAgain(now));
        return pending.size();
    }
}
