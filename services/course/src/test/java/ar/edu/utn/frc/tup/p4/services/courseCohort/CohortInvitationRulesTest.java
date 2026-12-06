package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Covers the invitation settings of a cohort: reading with defaults and validating on save. */
class CohortInvitationRulesTest {

    @Test
    void usesTheDefaultsWhenTheCohortHasNoSettings() {
        CohortInvitationRules rules = CohortInvitationRules.from(null);

        assertEquals(72, rules.linkTtlHours());
        assertEquals(7, rules.registrationAlertDays());
        assertEquals(Duration.ofHours(72), rules.linkTtl());
        assertEquals(Duration.ofDays(7), rules.registrationAlertDelay());
    }

    @Test
    void usesTheDefaultsWhenTheKeysAreMissing() {
        CohortInvitationRules rules = CohortInvitationRules.from(new HashMap<>());

        assertEquals(72, rules.linkTtlHours());
        assertEquals(7, rules.registrationAlertDays());
    }

    @Test
    void readsTheConfiguredValues() {
        Map<String, Object> settings = Map.of(
                CohortInvitationRules.LINK_TTL_HOURS_KEY, 24,
                CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 3);

        CohortInvitationRules rules = CohortInvitationRules.from(settings);

        assertEquals(24, rules.linkTtlHours());
        assertEquals(3, rules.registrationAlertDays());
    }

    @Test
    void fallsBackToTheDefaultWhenAStoredValueIsOutOfRangeOrNotANumber() {
        Map<String, Object> settings = Map.of(
                CohortInvitationRules.LINK_TTL_HOURS_KEY, 721,
                CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, "siete");

        CohortInvitationRules rules = CohortInvitationRules.from(settings);

        assertEquals(72, rules.linkTtlHours());
        assertEquals(7, rules.registrationAlertDays());
    }

    @Test
    void acceptsTheLimitsOfTheTtlRange() {
        assertEquals(1, CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY, 1));
        assertEquals(720, CohortSettingsValidator.normalize(CohortInvitationRules.LINK_TTL_HOURS_KEY, 720));
    }

    @Test
    void rejectsATtlOutsideOneAndSevenHundredTwentyHours() {
        assertBadRequest(CohortInvitationRules.LINK_TTL_HOURS_KEY, 0);
        assertBadRequest(CohortInvitationRules.LINK_TTL_HOURS_KEY, 721);
        assertBadRequest(CohortInvitationRules.LINK_TTL_HOURS_KEY, "72");
    }

    @Test
    void acceptsAndRejectsTheAlertDaysAtTheirLimits() {
        assertEquals(1, CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 1));
        assertEquals(60, CohortSettingsValidator.normalize(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 60));
        assertBadRequest(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 0);
        assertBadRequest(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 61);
        assertBadRequest(CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY, 2.5);
    }

    private void assertBadRequest(String key, Object value) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> CohortSettingsValidator.normalize(key, value));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }
}
