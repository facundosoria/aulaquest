package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.InvitationReportDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationReportRowDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.RejectedInvitationDto;
import ar.edu.utn.frc.tup.p4.dtos.ResendInvitationsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationSummaryResult;
import ar.edu.utn.frc.tup.p4.services.invitation.ResendResult;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps the results of the invitations panel into its response DTOs.
 */
@Component
@NoArgsConstructor
public class InvitationMapper {

    /**
     * Maps the counters of the panel.
     * @param summary counters of a cohort
     * @return the summary response
     */
    public InvitationSummaryDto mapToSummary(InvitationSummaryResult summary) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        summary.counts().forEach((status, count) -> counts.put(status.name(), Math.toIntExact(count)));
        return new InvitationSummaryDto()
                .total(Math.toIntExact(summary.total()))
                .counts(counts)
                .expiredCount(Math.toIntExact(summary.expiredCount()))
                .registrationAlertDays(summary.registrationAlertDays())
                .unfinishedAfterAlertDays(Math.toIntExact(summary.unfinishedAfterAlertDays()));
    }

    /**
     * Maps the entries of the report.
     * @param rows entries whose invitation did not arrive
     * @return the report response
     */
    public InvitationReportDto mapToReport(List<StudentRoster> rows) {
        return new InvitationReportDto()
                .total(rows.size())
                .content(rows.stream().map(this::mapToReportRow).toList());
    }

    /**
     * Maps the result of inviting entries again.
     * @param result entries invited again and rejected
     * @return the resend response
     */
    public ResendInvitationsResponseDto mapToResend(ResendResult result) {
        return new ResendInvitationsResponseDto()
                .resent(result.resent())
                .rejected(result.rejected().stream().map(rejected -> new RejectedInvitationDto()
                        .rosterEntryId(rejected.rosterEntryId())
                        .invitationStatus(toDto(rejected.status()))
                        .reason(rejected.reason())).toList());
    }

    private InvitationReportRowDto mapToReportRow(StudentRoster row) {
        return new InvitationReportRowDto()
                .rosterEntryId(row.getId())
                .institutionalEmail(row.getInstitutionalEmail())
                .invitationStatus(toDto(row.getInvitationStatus()))
                .reason(row.getBounceReason())
                .failedAt(row.getBouncedAt() == null ? null : row.getBouncedAt().atOffset(ZoneOffset.UTC))
                .sendAttempts(row.getSendAttempts());
    }

    private InvitationStatusDto toDto(InvitationStatus status) {
        return status == null ? null : InvitationStatusDto.fromValue(status.name());
    }
}
