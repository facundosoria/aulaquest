package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;

/**
 * Files of the CSAT KPIs (HU22), built on demand from the same KPIs the
 * screen shows, with the same visibility and scope rules.
 */
public interface CsatKpiExportService {

    /**
     * The KPIs of one course as a file.
     *
     * @param courseId course identifier, not blank
     * @param format file format, with a registered writer
     * @return the file name, its Content-Type and its bytes
     */
    ExportDownloadDto exportCourse(String courseId, ExportFormat format);

    /**
     * The consolidated KPIs and one row per course as a file (ADMIN only).
     *
     * @param format file format, with a registered writer
     * @return the file name, its Content-Type and its bytes
     */
    ExportDownloadDto exportPlatform(ExportFormat format);
}
