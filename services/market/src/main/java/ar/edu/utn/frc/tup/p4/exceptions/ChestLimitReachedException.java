package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import org.springframework.http.HttpStatus;

/**
 * Thrown when the student already bought a chest as many times as its
 * per-student limit allows in the current period (DEC-032, DEC-045), before
 * any order or hold exists (US-12004 T03 / Task #12018). Surfaced as HTTP
 * 422 {@code chest-limit-reached}, like the life cap: the student is never
 * charged.
 */
public class ChestLimitReachedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given chest and limit.
     *
     * @param chestId identifier of the chest
     * @param maxPerStudent purchases allowed per student in the period
     * @param period period of the limit
     */
    public ChestLimitReachedException(Long chestId, int maxPerStudent, ChestLimitPeriod period) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, MarketErrorCode.MARKET_CHEST_LIMIT_REACHED,
                params("chestId", chestId, "maxPerStudent", maxPerStudent, "period", period.name()),
                String.format("Ya llegaste al máximo de %d %s %s de este cofre. No se te cobró nada.",
                        maxPerStudent, maxPerStudent == 1 ? "compra" : "compras", periodText(period)));
    }

    /**
     * Says the period in the student's words.
     *
     * @param period period of the limit
     * @return «por día», «por semana» or «en la cursada»
     */
    private static String periodText(ChestLimitPeriod period) {
        return switch (period) {
            case DAY -> "por día";
            case WEEK -> "por semana";
            case COHORT -> "en la cursada";
        };
    }
}
