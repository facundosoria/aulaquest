package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;

/**
 * Prints the users and access history the administrator is looking at as a
 * PDF, with the cover and the table of the other Backoffice reports.
 */
public interface UsersAuditPdfService {

    /**
     * The history as a PDF file.
     *
     * @param request rows, period and filters as the screen shows them
     * @return the file name, its Content-Type and its bytes
     */
    ExportDownloadDto export(UsersAuditPdfRequestDto request);
}
