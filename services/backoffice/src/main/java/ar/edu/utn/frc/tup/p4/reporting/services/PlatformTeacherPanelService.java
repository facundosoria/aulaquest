package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;

/**
 * Teacher panel of the whole platform (HU12): every course of the
 * organization together, for the administrator.
 */
public interface PlatformTeacherPanelService {

    /**
     * Panel of every course of the organization: one row per enrollment,
     * with its course. No course nor lives configuration: those are per cohort.
     *
     * @return teacher panel of the platform
     */
    TeacherPanelResponseDto getPlatformPanel();
}
