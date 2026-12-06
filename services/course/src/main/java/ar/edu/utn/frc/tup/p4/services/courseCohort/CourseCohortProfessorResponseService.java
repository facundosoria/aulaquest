package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.InviteProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.TeachingMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.mappers.CourseCohortProfessorMapper;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Builds the responses of the teaching assignment endpoints so the controller
 * never handles entities. Each call keeps the transaction of
 * {@link CourseCohortProfessorService}.
 */
@Service
public class CourseCohortProfessorResponseService {

    /** Teaching assignments. */
    private final CourseCohortProfessorService professorService;

    /** Maps teaching assignments into their responses. */
    private final CourseCohortProfessorMapper professorMapper;

    /**
     * @param service teaching assignments
     * @param mapper teaching assignment mapper
     */
    public CourseCohortProfessorResponseService(CourseCohortProfessorService service,
                                                CourseCohortProfessorMapper mapper) {
        this.professorService = service;
        this.professorMapper = mapper;
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param userId teacher to check
     * @return the teaching membership of that user
     */
    public TeachingMembershipResponseDto teachingMembership(UUID courseCohortId, UUID userId) {
        return professorMapper.toTeachingMembershipDto(professorService.getTeachingMembership(courseCohortId, userId));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param request teacher to invite and role
     * @return the new assignment
     */
    public CourseCohortProfessorResponseDto invite(UUID courseCohortId, InviteProfessorRequestDto request) {
        return professorMapper.mapToDto(professorService.invite(courseCohortId, request));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param pageable requested page and sort
     * @return the page of assigned teachers
     */
    public CourseCohortProfessorPageResponseDto assignedProfessors(UUID courseCohortId, Pageable pageable) {
        return professorMapper.mapToPageResponse(professorService.getAssignedProfessors(courseCohortId, pageable));
    }
}
