package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;

import java.util.UUID;

/**
 * Service orchestrating report export requests, execution,
 * outbox notifications and secure downloads.
 */
public interface ReportExportService {

    /**
     * Initiates an export job for a report.
     *
     * @param request export configuration and scope parameters
     * @return created export job metadata
     */
    ExportJobResponseDto requestExport(ExportRequestDto request);

    /**
     * Retrieves the current status and metadata of an export job.
     *
     * @param jobId unique job identifier
     * @return export job metadata
     */
    ExportJobResponseDto getExportJob(UUID jobId);

    /**
     * Downloads the generated export file.
     *
     * @param jobId unique job identifier
     * @return download DTO with binary content and headers
     */
    ExportDownloadDto downloadExport(UUID jobId);

    /**
     * Status of an organization summary the caller requested from the platform.
     * Any other job of the organization is not found.
     *
     * @param organizationId organization of the route
     * @param jobId unique job identifier
     * @return export job metadata
     */
    ExportJobResponseDto getPlatformSummaryJob(UUID organizationId, UUID jobId);

    /**
     * File of an organization summary the caller requested from the platform.
     * Any other job of the organization is not found.
     *
     * @param organizationId organization of the route
     * @param jobId unique job identifier
     * @return download DTO with binary content and headers
     */
    ExportDownloadDto downloadPlatformSummary(UUID organizationId, UUID jobId);
}
