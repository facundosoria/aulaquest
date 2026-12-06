package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link CohortSummaryQuery} port for cohort read models.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CohortSummaryQueryImpl implements CohortSummaryQuery {

    /** Why a call without course is refused. */
    private static final String COURSE_REQUIRED = "Course ID must not be null or blank";

    /** Repository for accessing cohort roster records. */
    private final CohortRosterRepository cohortRosterRepository;

    /** Repository for accessing student activity summaries. */
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;

    /** ModelMapper bean for entity to DTO transformations. */
    private final ModelMapper modelMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<StudentActivitySummaryDto> getCohortSummary(String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException(COURSE_REQUIRED);
        }
        return studentActivitySummaryRepository.findByCourseId(courseId.trim()).stream()
                .map(entity -> modelMapper.map(entity, StudentActivitySummaryDto.class))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean hasCohortSummary(String courseId, boolean onlyAtRisk) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException(COURSE_REQUIRED);
        }
        return onlyAtRisk
                ? studentActivitySummaryRepository.existsByCourseIdAndRiskLevelIn(courseId.trim(),
                        List.of(RiskLevel.RED, RiskLevel.YELLOW))
                : studentActivitySummaryRepository.existsByCourseId(courseId.trim());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<StudentActivitySummaryDto> getPlatformSummary(UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID must not be null");
        }
        return studentActivitySummaryRepository
                .findByOrganizationIdOrderByCourseIdAscStudentIdAsc(organizationId).stream()
                .map(entity -> modelMapper.map(entity, StudentActivitySummaryDto.class))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<StudentActivitySummaryDto> getStudentSummary(String courseId, String studentId) {
        if (courseId == null || courseId.isBlank() || studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("Course ID and Student ID must not be null or blank");
        }
        return studentActivitySummaryRepository.findByCourseIdAndStudentId(courseId.trim(), studentId.trim())
                .map(entity -> modelMapper.map(entity, StudentActivitySummaryDto.class));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<StudentActivitySummaryDto> getCohortSummaryByRiskLevel(String courseId, RiskLevel riskLevel) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException(COURSE_REQUIRED);
        }
        if (riskLevel == null) {
            throw new IllegalArgumentException("Risk level must not be null");
        }
        return studentActivitySummaryRepository.findByCourseIdAndRiskLevel(courseId.trim(), riskLevel).stream()
                .map(entity -> modelMapper.map(entity, StudentActivitySummaryDto.class))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CohortRosterDto> getCohortRoster(String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException(COURSE_REQUIRED);
        }
        return cohortRosterRepository.findByCourseId(courseId.trim()).stream()
                .map(entity -> modelMapper.map(entity, CohortRosterDto.class))
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isStudentEnrolled(String courseId, String studentId) {
        if (courseId == null || courseId.isBlank() || studentId == null || studentId.isBlank()) {
            return false;
        }
        return cohortRosterRepository.existsByCourseIdAndStudentId(courseId.trim(), studentId.trim());
    }
}
