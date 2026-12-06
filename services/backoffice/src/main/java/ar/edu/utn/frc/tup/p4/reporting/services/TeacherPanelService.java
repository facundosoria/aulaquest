package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;

/**
 * Service for generating the teacher panel of a course (HU12).
 * Aggregates student risk evaluations and calculates course-level metrics.
 */
public interface TeacherPanelService {

    /**
     * Retrieves the teacher panel for a given course, including enrolled students,
     * their academic risk level, risk distribution, and course-level approval rate.
     *
     * @param courseId identifier of the course
     * @return teacher panel data for the course
     */
    TeacherPanelResponseDto getTeacherPanel(String courseId);
}
