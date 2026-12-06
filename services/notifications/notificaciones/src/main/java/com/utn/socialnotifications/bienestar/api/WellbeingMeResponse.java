package com.utn.socialnotifications.bienestar.api;

import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read response of the wellbeing of the authenticated student in one course.
 *
 * <p>When there is not enough data the score, the state and both feedback lists come empty or null
 * and {@code motivo} explains it; that is a 200, never an error. Field names travel in snake_case.
 * {@code estado} is the thermometer state in lowercase. The two lists classify each metric on its
 * own, independently of that state.</p>
 *
 * @param cursoId course identifier.
 * @param puntajeGeneral final score; null when there is no data.
 * @param estado resulting state in lowercase; null when there is no data.
 * @param faltaParaSiguienteEstado points missing for the next state up; null without data.
 * @param componentes the four components, excluded ones included.
 * @param componenteFlojo weakest component; null when the student is balanced.
 * @param loQueEstaBien praises of the metrics at or above the cut.
 * @param aMejorar suggestions of the metrics below the cut.
 * @param calculadoEn moment of the last calculation; null without data.
 * @param motivo why there is no data; null when there is.
 * @param resumenSemanal weekly score/XP/activity summary; null without data.
 * @param evolucion seven-day score history; null without data.
 * @param balancePilares quick balance of the four pillars; null without data.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingMeResponse(
        UUID cursoId,
        Integer puntajeGeneral,
        String estado,
        Integer faltaParaSiguienteEstado,
        List<WellbeingComponentView> componentes,
        String componenteFlojo,
        List<WellbeingFeedbackItem> loQueEstaBien,
        List<WellbeingFeedbackItem> aMejorar,
        Instant calculadoEn,
        String motivo,
        WellbeingWeeklySummary resumenSemanal,
        WellbeingEvolution evolucion,
        WellbeingPillarBalance balancePilares) {
}
