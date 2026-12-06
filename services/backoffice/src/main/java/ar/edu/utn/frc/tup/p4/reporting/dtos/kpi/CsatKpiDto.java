package ar.edu.utn.frc.tup.p4.reporting.dtos.kpi;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.Map;

/**
 * CSAT, NPS and participation KPIs of a course or platform (HU13, contract §7.3).
 * Built from aggregated survey counts only: it never carries who answered or when.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CsatKpiDto {

    /** Course the KPIs belong to. */
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Why the values are shown or hidden: AVAILABLE, INSUFFICIENT_SAMPLE,
     * AVAILABLE_AFTER_COURSE_CLOSE or NO_DATA. It adds NO_DATA, which the two
     * flags below cannot tell apart from a shown sample.
     */
    private String status;

    /** Answers per star, from 1 to 5. */
    @Builder.Default
    private Map<Integer, Long> distribution = Map.of();

    /** Answers received, not counting abstentions. */
    private long responses;

    /** Abstentions (RF-ENC-10); null while hidden, never zero. */
    private Long abstentions;

    /** Share of 4-5 star answers, or null when it is not shown. */
    @JsonProperty("satisfied_pct")
    private BigDecimal satisfiedPct;

    /** Share of 1-2 star answers, or null when it is not shown. */
    @JsonProperty("detractor_pct")
    private BigDecimal detractorPct;

    /** True when answers are below the PAR-18 threshold. */
    @JsonProperty("insufficient_sample")
    private boolean insufficientSample;

    /** True when scores are only visible once the survey closes. */
    @JsonProperty("available_after_course_close")
    private boolean availableAfterCourseClose;

    /** Participation metrics, or null if hidden/not present. */
    private ParticipationKpiDto participation;

    /** Net Promoter Score metrics, or null if hidden/not present. */
    private NpsKpiDto nps;

    /** Reference targets for the KPIs. */
    private CsatTargetsDto targets;

    /** Freshness of the data behind this report (HU10), computed at read time. */
    private DataFreshnessDto freshness;
}
