package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Helper to build enriched participant DTOs for students and professors.
 */
@Component
public class CohortParticipantDtoBuilder {

    /** Number of groups for which participant exposes single group id. */
    private static final int SINGLE_GROUP = 1;

    /** Profile enricher helper. */
    private final CohortParticipantProfileEnricher profileEnricher;

    /**
     * Constructs the DTO builder with profile enricher.
     * @param enricher profile enricher helper
     */
    public CohortParticipantDtoBuilder(CohortParticipantProfileEnricher enricher) {
        this.profileEnricher = enricher;
    }

    /**
     * Builds student participant DTO from enrollment and group.
     * @param enrollment enrollment entity
     * @param group cohort group
     * @param client profile client
     * @return participant DTO
     */
    public CohortParticipantDto buildStudentDto(Enrollment enrollment,
                                                CohortGroup group,
                                                UsersProfileClient client) {
        return buildStudentDto(enrollment, group != null ? List.of(group) : List.of(), client);
    }

    /**
     * Builds student participant DTO from enrollment and list of groups.
     * @param enrollment enrollment entity
     * @param groups assigned cohort groups
     * @param client profile client
     * @return participant DTO
     */
    public CohortParticipantDto buildStudentDto(Enrollment enrollment,
                                                List<CohortGroup> groups,
                                                UsersProfileClient client) {
        CohortParticipantDto dto = new CohortParticipantDto()
                .id(enrollment.getId())
                .userId(enrollment.getStudentId())
                .role(CohortParticipantRoleDto.STUDENT)
                .status(enrollment.getStatus() != null ? enrollment.getStatus().name() : "VALIDATED")
                .enrolledDatetime(enrollment.getEnrolledDatetime() != null
                        ? enrollment.getEnrolledDatetime().atOffset(ZoneOffset.UTC)
                        : null);
        applyGroups(dto, groups);
        profileEnricher.enrichWithUserProfile(dto, enrollment.getStudentId(), client,
                enrollment.getCourseCohort().getOrganizationId());
        return dto;
    }

    /**
     * Applies groups to student participant DTO.
     * @param participant participant DTO
     * @param groups assigned cohort groups
     */
    public void applyGroups(CohortParticipantDto participant, List<CohortGroup> groups) {
        if (participant == null) {
            return;
        }
        if (groups == null || groups.isEmpty()) {
            participant.setGroups(List.of());
            participant.setGroupId(null);
            participant.setGroupName(null);
            return;
        }
        participant.setGroups(groups.stream()
                .map(group -> new CohortGroupDto()
                        .id(group.getId())
                        .courseCohortId(group.getCourseCohort() != null ? group.getCourseCohort().getId() : null)
                        .name(group.getName()))
                .toList());
        if (groups.size() == SINGLE_GROUP) {
            participant.setGroupId(groups.get(0).getId());
            participant.setGroupName(groups.get(0).getName());
        } else {
            participant.setGroupId(null);
            participant.setGroupName(null);
        }
    }

    /**
     * Enriches student participant DTOs with their assigned active groups.
     * @param participants list of participant DTOs
     * @param memberRepo repository for group memberships
     */
    public void enrichWithGroups(List<CohortParticipantDto> participants,
                                 CohortGroupMemberRepository memberRepo) {
        List<UUID> enrollmentIds = participants.stream()
                .filter(p -> p != null && p.getRole() == CohortParticipantRoleDto.STUDENT)
                .map(CohortParticipantDto::getId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (enrollmentIds.isEmpty()) {
            return;
        }

        Map<UUID, List<CohortGroup>> groupsByEnrollment = memberRepo
                .findActiveByEnrollmentIds(enrollmentIds).stream()
                .collect(Collectors.groupingBy(m -> m.getEnrollment().getId(),
                        Collectors.mapping(CohortGroupMember::getCohortGroup, Collectors.toList())));
        for (CohortParticipantDto participant : participants) {
            if (participant != null && participant.getRole() == CohortParticipantRoleDto.STUDENT) {
                applyGroups(participant, groupsByEnrollment.getOrDefault(participant.getId(), List.of()));
            }
        }
    }

    /**
     * Builds professor participant DTO from assignment and role.
     * @param assignment professor assignment entity
     * @param roleDto participant role enum
     * @param client profile client
     * @return participant DTO
     */
    public CohortParticipantDto buildProfessorDto(CourseCohortProfessor assignment,
                                                   CohortParticipantRoleDto roleDto,
                                                   UsersProfileClient client) {
        String status = assignment.isActive() ? "ACTIVE" : "WITHDRAWN";
        CohortParticipantDto dto = new CohortParticipantDto()
                .id(assignment.getId())
                .userId(assignment.getProfessorId())
                .role(roleDto)
                .status(status)
                .enrolledDatetime(assignment.getCreatedDatetime() != null
                        ? assignment.getCreatedDatetime().atOffset(ZoneOffset.UTC)
                        : null);

        profileEnricher.enrichWithUserProfile(dto, assignment.getProfessorId(), client,
                assignment.getCourseCohort().getOrganizationId());
        return dto;
    }
}
