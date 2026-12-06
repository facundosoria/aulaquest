package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.limits;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelemetryAdmissionTest {
    @Test
    void boundsActorsAndGlobalWorkAndReleasesIdempotently() {
        var admission = new TelemetryAdmission(limits());
        var first = admission.acquire("teacher");
        var second = admission.acquire("teacher");
        assertThatThrownBy(() -> admission.acquire("teacher")).isInstanceOf(TelemetryQueryException.class);
        first.close();
        first.close();
        var permits = new ArrayList<TelemetryAdmission.Permit>();
        for (int index = 0; index < 7; index++) {
            permits.add(admission.acquire("other-" + index));
        }
        assertThatThrownBy(() -> admission.acquire("another")).isInstanceOf(TelemetryQueryException.class);
        permits.forEach(TelemetryAdmission.Permit::close);
        second.close();
        try (var ignored = admission.acquire("teacher")) {
            // New work is admitted after errors/release, without retaining inactive actor entries.
        }
    }
}
