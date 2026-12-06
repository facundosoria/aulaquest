package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.InvitationKindDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.InvitationKind;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationPanelService;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Maps the official roster entities into the students listing response.
 */
@Component
@NoArgsConstructor
public class StudentRosterMapper {

    /**
     * Maps a page of roster entries into a page response.
     *
     * @param page paged roster entries
     * @return mapped page response, or an empty page when page is null
     */
    public StudentRosterPageResponseDto mapToPageResponse(Page<StudentRoster> page) {
        if (page == null) {
            return new StudentRosterPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .totalElements(0L)
                    .totalPages(0);
        }
        return new StudentRosterPageResponseDto()
                .content(page.getContent().stream().map(this::mapToDto).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps one roster entry, with the state of its invitation.
     *
     * @param student roster entry
     * @return mapped entry
     */
    public StudentRosterEntryDto mapToDto(StudentRoster student) {
        InvitationStatus status = student.getInvitationStatus();
        InvitationKind kind = student.getInvitationKind();
        return new StudentRosterEntryDto()
                .id(student.getId())
                .studentNumber(student.getStudentNumber())
                .institutionalEmail(student.getInstitutionalEmail())
                .firstName(student.getFirstName())
                .lastName(student.getLastName())
                .invitationStatus(status == null ? null : InvitationStatusDto.fromValue(status.name()))
                .invitationKind(kind == null ? null : InvitationKindDto.fromValue(kind.name()))
                .skipReason(student.getSkipReason())
                .invitedAt(utc(student.getInvitedAt()))
                .lastSentAt(utc(student.getLastSentAt()))
                .linkExpiresAt(utc(student.getLinkExpiresAt()))
                .linkExpired(isLinkExpired(student))
                .registeredAt(utc(student.getRegisteredAt()))
                .bouncedAt(utc(student.getBouncedAt()))
                .bounceReason(student.getBounceReason())
                .sendAttempts(student.getSendAttempts());
    }

    private boolean isLinkExpired(StudentRoster student) {
        return student.getLinkExpiresAt() != null
                && student.getLinkExpiresAt().isBefore(Instant.now())
                && InvitationPanelService.WAITING.contains(student.getInvitationStatus());
    }

    private OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
