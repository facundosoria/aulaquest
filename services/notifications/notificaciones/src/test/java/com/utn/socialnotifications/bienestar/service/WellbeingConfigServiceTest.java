package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingConfig;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.repository.WellbeingConfigRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingConfigServiceTest {

    private WellbeingConfigRepository repository;
    private WellbeingConfigService service;

    @BeforeEach
    void setUp() {
        repository = mock(WellbeingConfigRepository.class);
        service = new WellbeingConfigService(repository);
    }

    @Test
    void throwsWhenTheSeedRowIsMissing() {
        when(repository.findById(WellbeingConfig.SINGLE_ROW_ID)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, service::currentParams);
    }

    @Test
    void mapsTheStoredRowIntoImmutableParams() {
        WellbeingConfig config = new WellbeingConfig(defaultParams(), "admin",
                Instant.parse("2026-10-17T00:00:00Z"));
        when(repository.findById(WellbeingConfig.SINGLE_ROW_ID)).thenReturn(Optional.of(config));

        WellbeingParams params = service.currentParams();

        assertEquals(new BigDecimal("0.300"), params.weights().progress());
        assertEquals(new BigDecimal("0.200"), params.weights().ai());
        assertEquals(39, params.baseThresholds().sadMax());
        assertEquals(70, params.baseThresholds().happyMin());
        assertEquals(42, params.hysteresis().upToNeutral());
        assertEquals(37, params.hysteresis().downToSad());
        assertEquals(72, params.hysteresis().upToHappy());
        assertEquals(65, params.hysteresis().downToNeutral());
        assertEquals(4, params.windows().constancyWeeks());
        assertEquals(5, params.windows().aiRecentScores());
        assertEquals(10, params.messageRules().specificMessageMinGap());
        assertEquals(2, params.messageRules().variantsRemembered());
        assertEquals(1, params.messageRules().maxNotificationsPerWeek());
        assertEquals(5, params.messageRules().recalcDebounceSeconds());
        assertNull(params.messageRules().promotionPercentileMin());
        assertEquals("America/Argentina/Buenos_Aires", params.zoneId());
        assertEquals(0L, params.version());
    }

    private static WellbeingParams defaultParams() {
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
