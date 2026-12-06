package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiResult;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatTargets;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.KpiStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mapper turns the calculation result into the DTO of S2-00. The status
 * travels by name and, for the clients of S2-00, also as two flags. A hidden
 * value must be null (never zero): a zero would still tell something.
 */
@Tag("unit")
class CsatKpiMapperTest {

    private static final String COURSE_ID = "C-1";

    private CsatKpiMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new CsatKpiMapper();
    }

    private static CsatKpiResult result(KpiStatus status, int responses, Integer abstentions,
                                        List<Integer> distribution, String satisfaction, String detractors) {
        final BigDecimal satTarget = BigDecimal.valueOf(80);
        final BigDecimal detTarget = BigDecimal.TEN;
        return new CsatKpiResult(status, responses, abstentions, distribution,
                satisfaction == null ? null : new BigDecimal(satisfaction),
                detractors == null ? null : new BigDecimal(detractors),
                satTarget, detTarget, null, null, new CsatTargets(satTarget, detTarget));
    }

    private static DataFreshnessDto freshness() {
        return DataFreshnessDto.builder().stale(false).thresholdMinutes(15).sources(List.of()).build();
    }

    @Test
    @DisplayName("The mapper is a Spring component, injectable like GlobalParameterMapper")
    void annotations_csatKpiMapper_isASpringComponent() {
        // GIVEN: the mapper class
        Class<CsatKpiMapper> type = CsatKpiMapper.class;

        // WHEN
        boolean isComponent = AnnotatedElementUtils.hasAnnotation(type, Component.class);

        // THEN
        assertTrue(isComponent, "The mapper must be a @Component so the service receives it by injection");
    }

    @Test
    @DisplayName("An available result maps every value to the DTO")
    void toDto_availableResult_mapsEveryValue() {
        // GIVEN
        CsatKpiResult available = result(KpiStatus.AVAILABLE, 10, 2, List.of(1, 2, 3, 2, 2), "40.0", "30.0");
        DataFreshnessDto freshness = freshness();

        // WHEN
        CsatKpiDto dto = mapper.toDto(COURSE_ID, available, freshness);

        // THEN
        assertEquals(COURSE_ID, dto.getCourseId());
        assertEquals(10L, dto.getResponses());
        assertEquals(2L, dto.getAbstentions());
        assertEquals(new BigDecimal("40.0"), dto.getSatisfiedPct());
        assertEquals(new BigDecimal("30.0"), dto.getDetractorPct());
        assertFalse(dto.isInsufficientSample());
        assertFalse(dto.isAvailableAfterCourseClose());
        assertSame(freshness, dto.getFreshness());
    }

    @Test
    @DisplayName("The distribution is keyed by star, from 1 to 5, in order")
    void toDto_availableResult_keysTheDistributionByStarInOrder() {
        // GIVEN
        CsatKpiResult available = result(KpiStatus.AVAILABLE, 15, 0, List.of(1, 2, 3, 4, 5), "60.0", "20.0");

        // WHEN
        CsatKpiDto dto = mapper.toDto(COURSE_ID, available, freshness());

        // THEN
        assertEquals(List.of(1, 2, 3, 4, 5), List.copyOf(dto.getDistribution().keySet()));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), List.copyOf(dto.getDistribution().values()));
    }

    @Test
    @DisplayName("An insufficient sample is flagged and hides the values, with abstentions null and not zero")
    void toDto_insufficientSample_flagsItAndHidesEveryValue() {
        // GIVEN
        CsatKpiResult hidden = result(KpiStatus.INSUFFICIENT_SAMPLE, 3, null, List.of(), null, null);

        // WHEN
        CsatKpiDto dto = mapper.toDto(COURSE_ID, hidden, freshness());

        // THEN
        assertTrue(dto.isInsufficientSample());
        assertFalse(dto.isAvailableAfterCourseClose());
        assertEquals(3L, dto.getResponses());
        assertNull(dto.getAbstentions());
        assertTrue(dto.getDistribution().isEmpty());
        assertNull(dto.getSatisfiedPct());
        assertNull(dto.getDetractorPct());
    }

    @Test
    @DisplayName("A survey that has not closed is flagged as available after the close and hides the values")
    void toDto_openSurvey_flagsAvailableAfterCourseClose() {
        // GIVEN
        CsatKpiResult hidden = result(KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE, 20, null, List.of(), null, null);

        // WHEN
        CsatKpiDto dto = mapper.toDto(COURSE_ID, hidden, freshness());

        // THEN
        assertTrue(dto.isAvailableAfterCourseClose());
        assertFalse(dto.isInsufficientSample());
        assertEquals(20L, dto.getResponses());
        assertNull(dto.getAbstentions());
        assertTrue(dto.getDistribution().isEmpty());
    }

    @Test
    @DisplayName("Every calculation status travels in the DTO by name, so a client never infers it from the flags")
    void toDto_everyStatus_travelsByName() {
        // GIVEN: one result per status
        CsatKpiResult available = result(KpiStatus.AVAILABLE, 10, 2, List.of(1, 2, 3, 2, 2), "40.0", "30.0");
        CsatKpiResult insufficient = result(KpiStatus.INSUFFICIENT_SAMPLE, 3, null, List.of(), null, null);
        CsatKpiResult open = result(KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE, 20, null, List.of(), null, null);
        CsatKpiResult noData = result(KpiStatus.NO_DATA, 0, null, List.of(), null, null);

        // WHEN / THEN
        assertEquals("AVAILABLE", mapper.toDto(COURSE_ID, available, freshness()).getStatus());
        assertEquals("INSUFFICIENT_SAMPLE", mapper.toDto(COURSE_ID, insufficient, freshness()).getStatus());
        assertEquals("AVAILABLE_AFTER_COURSE_CLOSE", mapper.toDto(COURSE_ID, open, freshness()).getStatus());
        assertEquals("NO_DATA", mapper.toDto(COURSE_ID, noData, freshness()).getStatus());
    }

    @Test
    @DisplayName("Without data no flag is raised, there are no responses and nothing is shown")
    void toDto_noData_raisesNoFlagAndShowsNothing() {
        // GIVEN
        CsatKpiResult noData = result(KpiStatus.NO_DATA, 0, null, List.of(), null, null);

        // WHEN
        CsatKpiDto dto = mapper.toDto(COURSE_ID, noData, freshness());

        // THEN
        assertFalse(dto.isInsufficientSample());
        assertFalse(dto.isAvailableAfterCourseClose());
        assertEquals(0L, dto.getResponses());
        assertNull(dto.getAbstentions());
        assertTrue(dto.getDistribution().isEmpty());
    }
}
