package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CI-73 - El modo de correccion sale de las preguntas, no del cliente.
 *
 * <p>Las preguntas son lambdas de {@link Gradable} y no los tipos reales porque
 * esos son de HU12. El escenario 4 de HU14 necesita una pregunta que exija
 * correccion diferida, y en este sprint no hay ninguna (las abiertas son HU13):
 * sin esta interfaz ese escenario no se podria probar hasta el sprint que viene.</p>
 */
class CorrectionModeTest {

    private static final Gradable AUTOGRADED = () -> false;
    private static final Gradable TEACHER_GRADED = () -> true;

    @Test
    void ci73OnlyAutogradedItemsAreImmediate() {
        assertEquals(CorrectionMode.IMMEDIATE,
                CorrectionMode.requiredBy(List.of(AUTOGRADED, AUTOGRADED, AUTOGRADED)));
    }

    @Test
    void ci73OneItemThatNeedsATeacherMakesTheWholeContentDeferred() {
        assertEquals(CorrectionMode.DEFERRED,
                CorrectionMode.requiredBy(List.of(AUTOGRADED, TEACHER_GRADED, AUTOGRADED)));
    }

    @Test
    void ci73TheOrderOfTheItemsDoesNotChangeTheMode() {
        assertEquals(CorrectionMode.DEFERRED,
                CorrectionMode.requiredBy(List.of(TEACHER_GRADED, AUTOGRADED)));
        assertEquals(CorrectionMode.DEFERRED,
                CorrectionMode.requiredBy(List.of(AUTOGRADED, TEACHER_GRADED)));
    }

    @Test
    void ci73OnlyTeacherGradedItemsAreDeferred() {
        assertEquals(CorrectionMode.DEFERRED, CorrectionMode.requiredBy(List.of(TEACHER_GRADED)));
    }

    /** Un contenido vacio se rechaza (HU14): devolver IMMEDIATE lo dejaria pasar como valido. */
    @Test
    void anEmptyContentHasNoCorrectionMode() {
        List<Gradable> none = List.of();

        assertThrows(IllegalArgumentException.class, () -> CorrectionMode.requiredBy(none));
    }

    /** HU13 - D4: la correccion humana sale del tipo, y la respuesta abierta es el unico que la pide. */
    @Test
    void ci73OnlyTheOpenAnswerNeedsATeacher() {
        for (final ItemType type : ItemType.values()) {
            assertEquals(type == ItemType.OPEN_ANSWER, type.needsTeacherReview(), type.name());
        }
        assertEquals(CorrectionMode.DEFERRED,
                CorrectionMode.requiredBy(List.of(ItemType.MULTIPLE_CHOICE, ItemType.OPEN_ANSWER)));
        assertEquals(CorrectionMode.IMMEDIATE,
                CorrectionMode.requiredBy(List.of(ItemType.MULTIPLE_CHOICE, ItemType.CLOZE)));
    }

    @Test
    void theValuesAreTheOnesInTheContractWithG09() {
        assertEquals("IMMEDIATE", CorrectionMode.IMMEDIATE.name());
        assertEquals("DEFERRED", CorrectionMode.DEFERRED.name());
    }
}
