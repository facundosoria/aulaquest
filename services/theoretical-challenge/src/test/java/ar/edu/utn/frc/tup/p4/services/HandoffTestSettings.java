package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Set;

/**
 * HU96 - Los valores por defecto de {@link CorrectionHandoffSettings}, los mismos de
 * {@code application.properties}, para los tests que arman las clases a mano.
 */
final class HandoffTestSettings {

    /** Los motivos promovibles por defecto: solo el juez seguro (review del PR #108). */
    static final Set<ReviewReason> PROMOTABLE = Set.of(ReviewReason.JUDGED_CONFIDENT);

    /** El detalle de la HU91 de una sugerencia promovible: camino con IA, sin revision y que corrigio (D20). */
    static final String JUDGE_DETAIL = "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"APPLIED\"}";

    /** El detalle de la HU91 de una sugerencia del camino sin IA, que siempre pide revision. */
    static final String NO_AI_DETAIL = "{\"correction_path\":\"NO_AI\",\"needs_review\":true}";

    private HandoffTestSettings() {
    }

    /**
     * La politica de promocion con un lector de JSON comun.
     *
     * @param settings la configuracion
     * @return la politica
     */
    static SuggestionPromotionPolicy policy(final CorrectionHandoffSettings settings) {
        return new SuggestionPromotionPolicy(settings, JsonMapper.builder().build());
    }

    /**
     * Los valores por defecto, con los avisos apagados.
     *
     * @return la configuracion
     */
    static CorrectionHandoffSettings defaults() {
        return withNotifications(false);
    }

    /**
     * Los valores por defecto, con los avisos encendidos o apagados.
     *
     * @param enabled si se escriben los avisos
     * @return la configuracion
     */
    static CorrectionHandoffSettings withNotifications(final boolean enabled) {
        return new CorrectionHandoffSettings(Duration.ofHours(23), Duration.ofHours(24), Duration.ofMinutes(10),
                50, 200, enabled, "notifications.events", ZoneId.of("America/Argentina/Buenos_Aires"),
                "/challenges/theoretical/corrections", PROMOTABLE);
    }
}
