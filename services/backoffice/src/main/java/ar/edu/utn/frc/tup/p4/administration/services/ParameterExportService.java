package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;

/**
 * Files of the parameters registry, built on demand from the same catalog the
 * screen lists, so the caller's organization decides the values.
 */
public interface ParameterExportService {

    /**
     * The parameters of one tab of the catalog as a file.
     *
     * @param type tab to export: system or course parameters
     * @param format file format, with a registered writer
     * @return the file name, its Content-Type and its bytes
     */
    ExportDownloadDto export(ParameterExportType type, ExportFormat format);
}
