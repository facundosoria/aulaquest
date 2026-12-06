package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatTargetsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.NpsKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.ParticipationKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiResult;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatTargets;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.KpiStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsKpi;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.ParticipationKpi;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mapper component that turns the CSAT, NPS and participation calculation into
 * the DTO of HU13 (contract §7.3).
 */
@Component
@NoArgsConstructor
public class CsatKpiMapper {

    /**
     * Maps one calculation result to the DTO.
     * @param courseId course the KPIs belong to
     * @param result the calculation result
     * @param freshness freshness of the data behind the report
     * @return the DTO
     */
    public CsatKpiDto toDto(String courseId, CsatKpiResult result, DataFreshnessDto freshness) {
        if (result == null) {
            return null;
        }
        ParticipationKpiDto participationDto = toParticipationDto(result.participation());
        NpsKpiDto npsDto = toNpsDto(result.nps());
        CsatTargetsDto targetsDto = toTargetsDto(result.targets());

        return CsatKpiDto.builder()
                .courseId(courseId)
                .status(result.status().name())
                .distribution(distributionByStar(result.distribution()))
                .responses(result.responses())
                .abstentions(result.abstentions() == null ? null : Long.valueOf(result.abstentions()))
                .satisfiedPct(result.satisfactionPercent())
                .detractorPct(result.detractorsPercent())
                .insufficientSample(result.status() == KpiStatus.INSUFFICIENT_SAMPLE)
                .availableAfterCourseClose(result.status() == KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE)
                .participation(participationDto)
                .nps(npsDto)
                .targets(targetsDto)
                .freshness(freshness)
                .build();
    }

    private static ParticipationKpiDto toParticipationDto(ParticipationKpi participation) {
        if (participation == null) {
            return null;
        }
        return ParticipationKpiDto.builder()
                .eligible(participation.eligible())
                .submissions(participation.submissions())
                .ratePct(participation.ratePercent())
                .build();
    }

    private static NpsKpiDto toNpsDto(NpsKpi nps) {
        if (nps == null) {
            return null;
        }
        return NpsKpiDto.builder()
                .score(nps.score())
                .promotersPct(nps.promotersPercent())
                .passivesPct(nps.passivesPercent())
                .detractorsPct(nps.detractorsPercent())
                .responses(nps.responses())
                .distribution(nps.distribution() == null ? Map.of() : nps.distribution())
                .build();
    }

    private static CsatTargetsDto toTargetsDto(CsatTargets targets) {
        if (targets == null) {
            return null;
        }
        return CsatTargetsDto.builder()
                .satisfiedPct(targets.satisfiedPercent())
                .detractorPct(targets.detractorPercent())
                .build();
    }

    /**
     * Keys the counts by star, from 1 to 5 in order.
     *
     * @param counts answers from 1 to 5 stars, or empty while hidden
     * @return the answers per star, empty while hidden
     */
    private static Map<Integer, Long> distributionByStar(List<Integer> counts) {
        if (counts == null) {
            return Map.of();
        }
        Map<Integer, Long> distribution = new LinkedHashMap<>();
        for (int index = 0; index < counts.size(); index++) {
            distribution.put(index + 1, counts.get(index).longValue());
        }
        return distribution;
    }
}
