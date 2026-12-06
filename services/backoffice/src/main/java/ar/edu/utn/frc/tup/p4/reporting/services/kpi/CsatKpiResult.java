package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.math.BigDecimal;
import java.util.List;

// Checkstyle JavadocType requires one @param per record component, which cannot fit
// PMD CommentSize's six-line limit, so that single rule is suppressed here.
/**
 * CSAT, NPS and participation KPIs of one course or of the whole platform.
 *
 * @param status why the values are shown or hidden
 * @param responses emitted answers; always visible
 * @param abstentions abstentions reported apart, or null while hidden
 * @param distribution answers from 1 to 5 stars, or empty while hidden
 * @param satisfactionPercent share of 4 and 5 stars (KPI-01), null while hidden
 * @param detractorsPercent share of 1 and 2 stars (KPI-02), null while hidden
 * @param satisfactionTarget reference target for the satisfaction
 * @param detractorsTarget reference target for the detractors
 * @param participation participation metrics
 * @param nps Net Promoter Score metrics
 * @param targets reference targets
 */
@SuppressWarnings("PMD.CommentSize")
public record CsatKpiResult(KpiStatus status, int responses, Integer abstentions, List<Integer> distribution,
                            BigDecimal satisfactionPercent, BigDecimal detractorsPercent,
                            BigDecimal satisfactionTarget, BigDecimal detractorsTarget,
                            ParticipationKpi participation, NpsKpi nps, CsatTargets targets) {
}
