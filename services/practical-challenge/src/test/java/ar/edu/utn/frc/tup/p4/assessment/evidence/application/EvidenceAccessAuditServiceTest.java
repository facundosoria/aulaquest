package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceAccessAuditRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** TML-023 and US 262: the audit keeps actor and time, copies no content and is switchable. */
class EvidenceAccessAuditServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-05T10:00:00Z");
    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";

    private final EvidenceAccessAuditRepository repository = mock(EvidenceAccessAuditRepository.class);

    @Test
    void writesActorActionOutcomeAndTimeWithoutCopyingContent() {
        EvidenceAccessAuditService service = serviceWithAudit(true);

        service.granted(new EvidenceAccessAuditService.Read(ATTEMPT_ID, "prof-1", "ROLE_PROFESSOR",
                "SUMMARY", null, 4, "10.0.0.1"));

        EvidenceAccessAuditRepository.AuditRecord record = capturedRecord();
        assertThat(record.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(record.actorId()).isEqualTo("prof-1");
        assertThat(record.actorRoles()).isEqualTo("ROLE_PROFESSOR");
        assertThat(record.action()).isEqualTo("SUMMARY");
        assertThat(record.outcome()).isEqualTo("GRANTED");
        assertThat(record.occurredAt()).isEqualTo(NOW);
        assertThat(record.itemCount()).isEqualTo(4);
        assertThat(record.sourceIp()).isEqualTo("10.0.0.1");
    }

    @Test
    void storesTheCursorAsAHashAndNeverRaw() {
        EvidenceAccessAuditService service = serviceWithAudit(true);
        String rawCursor = "hand-crafted-cursor";

        service.granted(new EvidenceAccessAuditService.Read(ATTEMPT_ID, "prof-1", "ROLE_PROFESSOR",
                "TIMELINE", rawCursor, 1, null));

        assertThat(capturedRecord().cursorUsed())
                .isEqualTo(Integer.toHexString(rawCursor.hashCode()))
                .isNotEqualTo(rawCursor);
    }

    @Test
    void recordsARefusedReadToo() {
        EvidenceAccessAuditService service = serviceWithAudit(true);

        service.denied(new EvidenceAccessAuditService.Read(ATTEMPT_ID, "student-1", "ROLE_STUDENT",
                "SUMMARY", null, null, null));

        assertThat(capturedRecord().outcome()).isEqualTo("DENIED");
    }

    @Test
    void writesNothingWhenTheAuditIsDisabled() {
        EvidenceAccessAuditService service = serviceWithAudit(false);

        service.granted(new EvidenceAccessAuditService.Read(ATTEMPT_ID, "prof-1", "ROLE_PROFESSOR",
                "SUMMARY", null, 4, null));
        service.denied(new EvidenceAccessAuditService.Read(ATTEMPT_ID, "student-1", "ROLE_STUDENT",
                "SUMMARY", null, null, null));

        verifyNoInteractions(repository);
    }

    private EvidenceAccessAuditRepository.AuditRecord capturedRecord() {
        ArgumentCaptor<EvidenceAccessAuditRepository.AuditRecord> record =
                ArgumentCaptor.forClass(EvidenceAccessAuditRepository.AuditRecord.class);
        verify(repository).append(record.capture());
        return record.getValue();
    }

    private EvidenceAccessAuditService serviceWithAudit(boolean enabled) {
        return new EvidenceAccessAuditService(repository, Clock.fixed(NOW, ZoneOffset.UTC),
                new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000, 2000, 3,
                        java.time.Duration.ofMinutes(5), java.time.Duration.ofMinutes(5),
                        java.time.Duration.ofMinutes(5), 0.6, 25), 100, 500, enabled));
    }
}
