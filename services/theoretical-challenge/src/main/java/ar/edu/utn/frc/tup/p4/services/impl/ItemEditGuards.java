package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import ar.edu.utn.frc.tup.p4.models.OptionList;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Lo que impide guardar la edicion de una pregunta, en el orden en que se verifica (HU48, HU51, HU52).
 *
 * <p>Primero los 409, que dicen que la edicion no se puede hacer sobre esta pregunta: curso archivado
 * (CI-54), correccion humana en un contenido inmediato (CI-73), las reglas del mago (HU52) y la opcion
 * reutilizada con otro significado (HU48). Despues, y solo para el {@code PUT}, la confirmacion del
 * recalculo (CI-66, 428): se le pide confirmar al profesor solo una edicion que se podria guardar.</p>
 *
 * <p>Lo usan el {@code PUT} y la vista del impacto, para que el aviso y el guardado rechacen lo mismo.</p>
 */
@Component
@RequiredArgsConstructor
public class ItemEditGuards {

    /** HU51 (CI-66): el rechazo de un recalculo sin confirmar, con el campo que lo causa. */
    static final String CONFIRMATION_REQUIRED = "recalculation_confirmed: item.edit.recalculation_confirmation_required";

    /** El rechazo por reutilizar el id de una opcion, sin el campo (HU48, CA3). */
    private static final String OPTION_REUSED = "item.edit.option_id_reused";

    /** HU51 (CI-54): ninguna edicion sobre una pregunta de un curso archivado. */
    private final ArchivedCourseGuard archivedCourseGuard;

    /** CI-73: un contenido inmediato no pasa a esperar a un profesor. */
    private final ImmediateContentGuard immediateContentGuard;

    /** HU52: las reglas del cuestionario del mago y sus intentos abiertos. */
    private final WizardContentGuard wizardContentGuard;

    /** HU48: un id de opcion no cambia de significado. */
    private final OptionReuseDetector optionReuseDetector;

    /**
     * Los 409 que impiden la edicion; un rechazo no crea version ni auditoria.
     *
     * @param itemId         la pregunta
     * @param history        las versiones que ya tiene
     * @param edited         la version propuesta, con payload y clave normalizados
     * @param classification errata o recalculo (HU48)
     * @param preview        si es la vista del impacto, que no bloquea la pregunta
     * @throws TheoryException 409 con la clave del primer rechazo que aplica
     */
    public void rejectUneditable(final Long itemId, final List<ItemVersionView> history, final ItemVersionView edited,
                                 final EditClassification classification, final boolean preview) {
        final ItemType type = edited.type();
        final JsonNode payload = edited.payload();
        final JsonNode criterion = edited.criterion();
        archivedCourseGuard.check(itemId);
        immediateContentGuard.check(itemId, type);
        if (preview) {
            wizardContentGuard.preview(itemId, type, payload, criterion, classification);
        } else {
            wizardContentGuard.check(itemId, type, payload, criterion, classification);
        }
        rejectReusedOptions(type, optionReuseDetector.reusedOptions(history, edited));
    }

    /**
     * CI-66 (HU51, CA2): un recalculo se guarda solo si el profesor confirmo el impacto. Una errata no pregunta.
     *
     * @param classification la clasificacion calculada por el servicio
     * @param confirmed      el {@code recalculation_confirmed} del pedido, o {@code null}
     * @throws TheoryException 428 si recalcula sin confirmacion
     */
    public void requireConfirmation(final EditClassification classification, final Boolean confirmed) {
        if (classification == EditClassification.RECALCULATION && !Boolean.TRUE.equals(confirmed)) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_RECALCULATION_NOT_CONFIRMED, CONFIRMATION_REQUIRED);
        }
    }

    /**
     * HU48 (CA3, escenario 3): reutilizar el id de una opcion con otro significado pide una pregunta nueva.
     *
     * @param type   el tipo de la version nueva
     * @param reused el lugar de cada opcion reutilizada ({@code options/b}), vacia si no hay
     * @throws TheoryException 409 con el campo de los ids y la clave i18n
     */
    private static void rejectReusedOptions(final ItemType type, final List<String> reused) {
        if (reused.isEmpty()) {
            return;
        }
        final String list = reused.getFirst().substring(0, reused.getFirst().indexOf('/'));
        final String field = OptionList.of(type).stream()
                .filter(option -> option.field().equals(list))
                .map(OptionList::idsField)
                .findFirst()
                .orElse("option_ids");
        throw new TheoryException(TheoryErrorCode.THEORY_ITEM_OPTION_ID_REUSED, "payload." + field + ": " + OPTION_REUSED,
                Map.of("field", "payload." + field));
    }
}
