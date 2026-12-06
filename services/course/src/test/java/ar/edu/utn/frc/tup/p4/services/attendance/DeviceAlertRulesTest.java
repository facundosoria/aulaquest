package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertType;
import ar.edu.utn.frc.tup.p4.services.attendance.DeviceAlertRules.Finding;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** One test per device row of the alert table of the attendance spec. */
class DeviceAlertRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-15T15:00:00Z");

    private final DeviceAlertRules rules = new DeviceAlertRules(5);

    private final UUID other = UUID.randomUUID();

    /** A session that began long ago, so the incognito rule stays out of the way. */
    private static final Instant OLD_SESSION = NOW.minus(Duration.ofHours(3));

    private DeviceSignalsResponseDto signals(int known, boolean knownForStudent, List<UUID> usedByOthers,
                                             List<UUID> sharedInClass, Instant sessionStart) {
        return new DeviceSignalsResponseDto(known, knownForStudent, usedByOthers, sharedInClass, !usedByOthers.isEmpty(),
                sessionStart);
    }

    @Test
    void shared_device_is_high_and_names_the_other_student() {
        List<Finding> found = rules.evaluate(signals(1, false, List.of(other), List.of(other), OLD_SESSION),
                true, true, NOW);

        assertThat(found).extracting(Finding::type).contains(AttendanceAlertType.SHARED_DEVICE);
        Finding shared = found.stream().filter(f -> f.type() == AttendanceAlertType.SHARED_DEVICE).findFirst()
                .orElseThrow();
        assertThat(shared.level()).isEqualTo(AttendanceAlertLevel.HIGH);
        assertThat(shared.relatedStudentId()).isEqualTo(other);
    }

    @Test
    void a_device_shared_with_two_students_of_the_class_raises_one_alert_for_each() {
        UUID third = UUID.randomUUID();

        List<Finding> found = rules.evaluate(
                signals(1, true, List.of(other, third), List.of(other, third), OLD_SESSION), true, true, NOW);

        assertThat(found).filteredOn(f -> f.type() == AttendanceAlertType.SHARED_DEVICE)
                .extracting(Finding::relatedStudentId).containsExactlyInAnyOrder(other, third);
    }

    @Test
    void other_student_device_is_high_when_a_cohort_student_used_it_and_this_one_never_did() {
        List<Finding> found = rules.evaluate(signals(1, false, List.of(other), List.of(), OLD_SESSION),
                true, true, NOW);

        assertThat(found).extracting(Finding::type, Finding::level)
                .contains(org.assertj.core.groups.Tuple.tuple(AttendanceAlertType.OTHER_STUDENT_DEVICE,
                        AttendanceAlertLevel.HIGH));
    }

    @Test
    void other_student_device_is_not_raised_when_this_student_already_used_the_device() {
        List<Finding> found = rules.evaluate(signals(1, true, List.of(other), List.of(), OLD_SESSION),
                true, true, NOW);

        assertThat(found).isEmpty();
    }

    @Test
    void other_student_device_ignores_users_who_are_not_students_of_the_cohort() {
        List<Finding> found = rules.evaluate(signals(1, true, List.of(other), List.of(), OLD_SESSION),
                true, false, NOW);

        assertThat(found).extracting(Finding::type).doesNotContain(AttendanceAlertType.OTHER_STUDENT_DEVICE);
    }

    @Test
    void a_shared_device_is_not_also_reported_as_the_device_of_another_student() {
        List<Finding> found = rules.evaluate(signals(1, false, List.of(other), List.of(other), OLD_SESSION),
                true, true, NOW);

        assertThat(found).extracting(Finding::type).doesNotContain(AttendanceAlertType.OTHER_STUDENT_DEVICE);
    }

    @Test
    void possible_incognito_is_medium_when_nothing_was_known_and_the_session_is_recent() {
        List<Finding> found = rules.evaluate(signals(0, false, List.of(), List.of(), NOW.minusSeconds(120)),
                true, false, NOW);

        assertThat(found).extracting(Finding::type, Finding::level)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(AttendanceAlertType.POSSIBLE_INCOGNITO,
                        AttendanceAlertLevel.MEDIUM));
    }

    @Test
    void possible_incognito_needs_a_session_younger_than_the_limit() {
        assertThat(rules.evaluate(signals(0, false, List.of(), List.of(), NOW.minus(Duration.ofMinutes(5))),
                true, false, NOW)).isEmpty();
        assertThat(rules.evaluate(signals(0, false, List.of(), List.of(), NOW.minus(Duration.ofMinutes(6))),
                true, false, NOW)).isEmpty();
        assertThat(rules.evaluate(signals(0, false, List.of(), List.of(), null),
                true, false, NOW)).isEmpty();
    }

    @Test
    void possible_incognito_can_be_turned_off_with_a_zero_limit() {
        DeviceAlertRules off = new DeviceAlertRules(0);

        assertThat(off.evaluate(signals(0, false, List.of(), List.of(), NOW.minusSeconds(1)),
                true, false, NOW)).isEmpty();
    }

    @Test
    void possible_incognito_is_not_raised_when_the_student_has_known_devices() {
        List<Finding> found = rules.evaluate(signals(2, false, List.of(), List.of(), NOW.minusSeconds(60)),
                true, false, NOW);

        assertThat(found).extracting(Finding::type).containsExactly(AttendanceAlertType.NEW_DEVICE);
    }

    @Test
    void new_device_is_medium_when_the_student_had_devices_and_this_is_not_one_of_them() {
        List<Finding> found = rules.evaluate(signals(2, false, List.of(), List.of(), OLD_SESSION),
                true, false, NOW);

        assertThat(found).extracting(Finding::type, Finding::level)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(AttendanceAlertType.NEW_DEVICE,
                        AttendanceAlertLevel.MEDIUM));
    }

    @Test
    void the_very_first_device_of_a_student_raises_no_new_device_alert() {
        List<Finding> found = rules.evaluate(signals(0, false, List.of(), List.of(), OLD_SESSION),
                true, false, NOW);

        assertThat(found).isEmpty();
    }

    @Test
    void a_known_device_raises_nothing() {
        List<Finding> found = rules.evaluate(signals(3, true, List.of(), List.of(), NOW.minusSeconds(30)),
                true, false, NOW);

        assertThat(found).isEmpty();
    }

    @Test
    void a_browser_that_sent_no_device_id_cannot_raise_device_comparisons() {
        List<Finding> found = rules.evaluate(signals(2, false, List.of(), List.of(), OLD_SESSION),
                false, false, NOW);

        assertThat(found).isEmpty();
    }
}
