package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * DTO holding downloaded file content and metadata.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExportDownloadDto {

    /** File name including extension. */
    private String fileName;

    /** Content type (e.g. text/csv). */
    private String contentType;

    /** Raw byte content of the file. */
    private byte[] content;
}
