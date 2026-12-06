package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Net Promoter Score (NPS) KPI calculation result.
 *
 * @param score NPS score (-100 to 100) rounded to 1 decimal
 * @param promotersPercent promoters percentage rounded to 1 decimal
 * @param passivesPercent passives percentage rounded to 1 decimal
 * @param detractorsPercent detractors percentage rounded to 1 decimal
 * @param responses total NPS responses
 * @param distribution counts per score from 1 to 10
 */
@SuppressWarnings("PMD.CommentSize")
public record NpsKpi(BigDecimal score, BigDecimal promotersPercent, BigDecimal passivesPercent,
                     BigDecimal detractorsPercent, int responses, Map<String, Long> distribution) {
}
