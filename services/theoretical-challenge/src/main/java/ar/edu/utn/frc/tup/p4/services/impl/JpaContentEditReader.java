package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.EditableContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.TeacherContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ContentEditReader;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Arma la vista de edicion: la del profesor sobre el contenido mas nuevo del desafio, mas cuantos
 * intentos tiene (que siguen con su version si se edita).
 *
 * <p>El desafio es lo que conoce el front del listado; el contenido cambia con cada edicion, asi que
 * la lectura siempre parte del mas nuevo vigente. La propiedad la verifica la vista del profesor.</p>
 */
@Service
@RequiredArgsConstructor
public class JpaContentEditReader implements ContentEditReader {

    /** Donde se busca el contenido mas nuevo del desafio. */
    private final ContentRepository contents;

    /** La vista del profesor, que ya valida que el contenido sea suyo. */
    private final ContentReader reader;

    /** La regla de "tiene intentos". */
    private final ContentEditability editability;

    /** De donde sale el item (la copia) al que pertenece cada version del contenido. */
    private final ItemVersionRepository versions;

    /** Lee el payload y el criterio guardados como JSON. */
    private final JsonMapper mapper;

    /**
     * El contenido mas nuevo del desafio, con sus claves, y cuantos intentos tiene.
     *
     * @param teacherId   quien lee: el id que trae el gateway, nunca uno del body
     * @param challengeId el desafio del motor
     * @return la vista del profesor y cuantos intentos tiene
     */
    @Override
    @Transactional(readOnly = true)
    public EditableContentResponse forChallenge(final String teacherId, final UUID challengeId) {
        final ContentEntity latest = contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "el desafio no tiene cuestionario"));
        final TeacherContentResponse view = withLatestCopies(reader.teacher(teacherId, latest.getId()));
        final ContentEditability.AttemptCounts attempts = editability.attempts(challengeId);
        return new EditableContentResponse(challengeId, view, attempts.open(), attempts.submitted(),
                latest.getCourseCohortId());
    }

    /**
     * Cada pregunta como se corrige hoy y con el id de su copia.
     *
     * <p>La vista del profesor muestra la version con la que se compuso, pero una copia sigue a su ultima
     * version ({@link ItemVersionEntity#gradingVersion()}): si una pregunta del cuestionario ya se edito, el
     * compositor abriria el texto viejo y guardar la edicion volveria el cuestionario a esa version. El id de la
     * copia es lo que el compositor necesita para cambiar el enunciado o las opciones de una pregunta guardada.</p>
     *
     * @param view la vista del profesor
     * @return la misma vista con la version vigente y el {@code item_id} de cada pregunta
     */
    private TeacherContentResponse withLatestCopies(final TeacherContentResponse view) {
        final Map<Long, ItemVersionEntity> composed = versions.findAllByIdInFetchingItem(view.questions().stream()
                        .map(TeacherContentResponse.Question::itemVersionId).toList()).stream()
                .collect(Collectors.toMap(ItemVersionEntity::getId, Function.identity(), (first, second) -> first));
        return new TeacherContentResponse(view.contentId(), view.gradeScale(), view.quizMode(),
                view.questions().stream().map(question -> latestOf(question, composed.get(question.itemVersionId())))
                        .toList(),
                view.presentationMode(), view.navigation(), view.levelKind(), view.shuffleQuestions(),
                view.showCorrection(), view.drawRules());
    }

    private TeacherContentResponse.Question latestOf(final TeacherContentResponse.Question question,
                                                     final ItemVersionEntity composed) {
        if (composed == null) {
            return question;
        }
        final ItemVersionEntity grading = composed.gradingVersion();
        return new TeacherContentResponse.Question(grading.getId(), grading.getStatement(), grading.getType().name(),
                question.points(), mapper.readTree(grading.getPayload()), mapper.readTree(grading.getCriterion()),
                composed.getItem().getId(), question.drawRule());
    }
}
