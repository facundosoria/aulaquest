package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository.OpenAnswers;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

/**
 * HU52 (CI-68) - Lo que una edicion no puede hacerle a una pregunta de un cuestionario del mago (HU78).
 *
 * <p>Desde HU52 la correccion usa la version vigente de la copia, asi que editarla cambia como se
 * corrige el mago. Dos reglas, las dos con 409 y sin crear la version, como la otra promesa de un
 * contenido que una edicion no puede romper (CI-73, {@link ImmediateContentGuard}):</p>
 * <ul>
 *   <li><strong>Las reglas del mago:</strong> la pregunta tiene que seguir siendo de opcion multiple,
 *       con 4 opciones o mas, una sola correcta y sin penalizacion ({@link WizardQuizRules}, la misma
 *       regla que al componer). La clave del rechazo es la de la composicion.</li>
 *   <li><strong>Opcion C, elegida por el grupo:</strong> no se cambia la correccion
 *       ({@link EditClassification#RECALCULATION}) de una pregunta que un intento todavia abierto ya
 *       confirmo. El mago le informa al alumno si acerto en el momento, y eso dispara un hechizo que
 *       ayuda o dificulta la pregunta siguiente; si la clave cambiara antes del cierre, la nota saldria
 *       con otra clave que la que ya decidio el juego. Una errata ({@code ERRATUM}) no cambia ningun
 *       resultado y se permite siempre. Si el alumno todavia no llego a la pregunta, la va a confirmar
 *       con la clave arreglada, igual que el cierre, y tampoco se rechaza.</li>
 * </ul>
 *
 * <p>Para que una confirmacion no se cuele entre el chequeo y el commit, la edicion bloquea en
 * exclusiva la fila de la pregunta antes de mirar los borradores, y cada confirmacion del mago la
 * bloquea en modo compartido antes de corregir ({@code ItemRepository.lockForGrading}). Vale tambien
 * para un intento que se abre durante la edicion: no depende de que su borrador ya exista.</p>
 */
@Component
@RequiredArgsConstructor
public class WizardContentGuard {

    /** El campo que nombra el rechazo: la regla es del modo del cuestionario, no de la pregunta. */
    static final String FIELD = "quiz_mode";

    /** Opcion C: un intento abierto ya confirmo la pregunta con la clave de ahora. */
    static final String ATTEMPTS_IN_PROGRESS = "content.wizard.attempts_in_progress";

    /** El campo de cada respuesta del borrador que nombra su pregunta (HU7281: snake_case). */
    private static final String ITEM_VERSION_ID = "item_version_id";

    /** Para saber si la pregunta esta en un cuestionario del mago activo. */
    private final ContentRepository contentRepository;

    /** Los borradores abiertos del mago que usan la pregunta. */
    private final DraftAttemptRepository drafts;

    /** El bloqueo de la pregunta que ordena la edicion y las confirmaciones. */
    private final ItemRepository items;

    /** Las reglas del mago, las mismas que al componer. */
    private final WizardQuizRules rules;

    /** Para leer las respuestas guardadas en el borrador. */
    private final JsonMapper mapper;

    /**
     * Rechaza la edicion si la pregunta esta en un cuestionario del mago activo y la version nueva no
     * lo cumple, o si cambia la correccion de una pregunta que un intento abierto ya confirmo.
     *
     * @param itemId         la pregunta que se edita
     * @param type           el tipo de la version nueva
     * @param payload        su payload, ya normalizado
     * @param criterion      su clave, ya normalizada
     * @param classification si la edicion cambia la correccion (HU48)
     * @throws TheoryException 409 si rompe una regla del mago o hay un intento abierto que ya confirmo la pregunta
     */
    public void check(final Long itemId, final ItemType type, final JsonNode payload, final JsonNode criterion,
                      final EditClassification classification) {
        verify(itemId, type, payload, criterion, classification, true);
    }

    /**
     * HU51: las mismas reglas que {@link #check}, sin bloquear la pregunta, para la vista del impacto.
     *
     * <p>La vista es de solo lectura y no puede tomar {@code FOR UPDATE}; es un aviso. El {@code PUT} vuelve a
     * verificar con el bloqueo, asi que una confirmacion que entre entre la vista y el guardado igual se rechaza.</p>
     *
     * @param itemId         la pregunta que se edita
     * @param type           el tipo de la version propuesta
     * @param payload        su payload, ya normalizado
     * @param criterion      su clave, ya normalizada
     * @param classification si la edicion cambia la correccion (HU48)
     * @throws TheoryException 409 en los mismos casos que {@link #check}
     */
    public void preview(final Long itemId, final ItemType type, final JsonNode payload, final JsonNode criterion,
                        final EditClassification classification) {
        verify(itemId, type, payload, criterion, classification, false);
    }

    /**
     * Las reglas del mago y, si la edicion recalcula, los intentos abiertos que ya confirmaron la pregunta.
     *
     * @param itemId         la pregunta que se edita
     * @param type           el tipo de la version nueva
     * @param payload        su payload, ya normalizado
     * @param criterion      su clave, ya normalizada
     * @param classification si la edicion cambia la correccion (HU48)
     * @param lock           si se bloquea la pregunta antes de mirar los intentos (solo al guardar)
     */
    private void verify(final Long itemId, final ItemType type, final JsonNode payload, final JsonNode criterion,
                        final EditClassification classification, final boolean lock) {
        final Optional<String> broken = rules.brokenRuleOf(type, payload, criterion);
        final boolean recalculation = classification == EditClassification.RECALCULATION;
        if ((broken.isEmpty() && !recalculation)
                || !contentRepository.existsActiveContentUsingItemInQuizMode(itemId, QuizMode.WIZARD)) {
            return;
        }
        if (broken.isPresent()) {
            throw conflict(broken.get());
        }
        if (lock) {
            items.lockForEdit(itemId);
        }
        if (confirmedByAnOpenAttempt(itemId)) {
            throw conflict(ATTEMPTS_IN_PROGRESS);
        }
    }

    /**
     * Si algun intento abierto del mago ya guardo una respuesta para la pregunta. Se lee despues de
     * bloquear la pregunta: las confirmaciones en curso ya terminaron y las nuevas esperan.
     *
     * @param itemId la pregunta
     * @return {@code true} si un borrador abierto tiene la version de la pregunta entre sus respuestas
     */
    private boolean confirmedByAnOpenAttempt(final Long itemId) {
        return drafts.openAnswersUsingItem(itemId, QuizMode.WIZARD).stream().anyMatch(this::confirms);
    }

    /**
     * Si un borrador tiene una respuesta para la version de la pregunta en su contenido.
     *
     * @param open el borrador abierto y la version de la pregunta en ese contenido
     * @return {@code true} si la confirmo; un borrador vacio no confirmo nada, y uno ilegible cuenta
     *         como confirmado: ante la duda, no se cambia la clave
     */
    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private boolean confirms(final OpenAnswers open) {
        if (open.answers() == null) {
            return false;
        }
        try {
            for (final JsonNode answer : mapper.readTree(open.answers())) {
                if (answer.path(ITEM_VERSION_ID).canConvertToLong()
                        && answer.path(ITEM_VERSION_ID).asLong() == open.itemVersionId()) {
                    return true;
                }
            }
        } catch (JacksonException ex) {
            return true;
        }
        return false;
    }

    private static TheoryException conflict(final String key) {
        final TheoryErrorCode code = ATTEMPTS_IN_PROGRESS.equals(key)
                ? TheoryErrorCode.THEORY_CONTENT_WIZARD_ATTEMPTS_IN_PROGRESS
                : WizardQuizRules.codeOf(key);
        return new TheoryException(code, FIELD + ": " + key, WizardQuizRules.paramsOf(key));
    }
}
