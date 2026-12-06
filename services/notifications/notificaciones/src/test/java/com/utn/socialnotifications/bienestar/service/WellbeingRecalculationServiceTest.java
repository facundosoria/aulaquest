package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.repository.WellbeingRecalculationRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

class WellbeingRecalculationServiceTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");
    private static final Clock FIXED = Clock.fixed(NOW, ZoneOffset.UTC);

    private WellbeingRecalculationRepository repository;
    private WellbeingRecalculationService service;

    @BeforeEach
    void setUp() {
        repository = mock(WellbeingRecalculationRepository.class);
        WellbeingConfigService configService = mock(WellbeingConfigService.class);
        when(configService.currentParams()).thenReturn(params());
        service = new WellbeingRecalculationService(repository, configService, FIXED);
    }

    @Test
    void enqueueCreatesTheRowWithTheDebounceApplied() {
        when(repository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());

        service.enqueue(STUDENT, COURSE);

        verify(repository).save(any(WellbeingRecalculation.class));
        WellbeingRecalculation saved = savedRow();
        assertEquals(NOW.plusSeconds(5), saved.getDueAt());
    }

    @Test
    void enqueueReschedulesThePendingRowInsteadOfDuplicating() {
        WellbeingRecalculation pending = new WellbeingRecalculation(STUDENT, COURSE,
                NOW.minusSeconds(30), NOW.minusSeconds(60));
        when(repository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(pending));

        service.enqueue(STUDENT, COURSE);

        verify(repository).save(pending);
        assertEquals(NOW.plusSeconds(5), pending.getDueAt());
    }

    @Test
    void claimDueTakesAndDeletesTheRows() {
        WellbeingRecalculation due = new WellbeingRecalculation(STUDENT, COURSE, NOW, NOW.minusSeconds(60));
        when(repository.findByDueAtLessThanEqualOrderByDueAtAsc(NOW, PageRequest.of(0, 10)))
                .thenReturn(List.of(due));

        List<WellbeingRecalculation> claimed = service.claimDue(10);

        assertEquals(1, claimed.size());
        verify(repository).deleteAll(List.of(due));
    }

    @Test
    void retryLaterRequeuesWithADelay() {
        service.retryLater(STUDENT, COURSE);

        WellbeingRecalculation saved = savedRow();
        assertEquals(NOW.plusSeconds(60), saved.getDueAt());
        assertTrue(saved.getCreatedAt().equals(NOW));
    }

    @Test
    void retryLaterWhenAlreadyEnqueuedReschedulesInsteadOfThrowing() {
        final WellbeingRecalculation existing = new WellbeingRecalculation(STUDENT, COURSE,
                NOW.plusSeconds(5), NOW.minusSeconds(10));
        when(repository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(existing));

        service.retryLater(STUDENT, COURSE);

        verify(repository).save(existing);
        assertEquals(NOW.plusSeconds(60), existing.getDueAt());
    }

    private WellbeingRecalculation savedRow() {
        final WellbeingRecalculation[] holder = new WellbeingRecalculation[1];
        verify(repository).save(org.mockito.ArgumentMatchers.argThat(row -> {
            holder[0] = row;
            return true;
        }));
        return holder[0];
    }

    private static WellbeingParams params() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }
}
