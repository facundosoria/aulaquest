package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests the validation of client-provided content inputs. */
class ContentInputTest {

    @ParameterizedTest
    @CsvSource({
            "application/msword, apunte.doc, DOC",
            "application/vnd.ms-excel, planilla.xls, XLS",
            "application/vnd.ms-powerpoint, diapositivas.ppt, PPT",
            "application/pdf, guia.pdf, PDF",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document, informe.docx, DOCX",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet, libro.xlsx, XLSX",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation, charla.pptx, PPTX",
            "text/csv, datos.csv, CSV",
            "text/plain, nota.txt, TXT",
            "image/png, captura.png, PNG",
            "image/jpeg, foto.jpg, JPEG",
            "image/webp, imagen.webp, WEBP",
            "text/html, pagina.html, HTML",
            "text/html, pagina.htm, HTML",
            "text/markdown, apunte.md, MARKDOWN",
            "text/markdown, apunte.markdown, MARKDOWN",
            "text/x-markdown, apunte.md, MARKDOWN",
            "text/x-markdown, apunte.markdown, MARKDOWN",
            "application/octet-stream, apunte.md, MARKDOWN",
            "application/octet-stream, apunte.markdown, MARKDOWN",
            "'', apunte.md, MARKDOWN",
            "'   ', apunte.markdown, MARKDOWN"
    })
    void acceptsAllowedFileTypesIncludingLegacyOfficeFormats(String contentType, String fileName, FileKind expectedKind) {
        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto()
                .contentType(contentType)
                .fileName(fileName)
                .size(1024L);

        ContentInput.ValidatedFile validated = ContentInput.validateFile(request);

        assertThat(validated.kind()).isEqualTo(expectedKind);
        assertThat(validated.name()).isEqualTo(fileName);
        assertThat(validated.size()).isEqualTo(1024L);
    }

    @Test
    void acceptsMarkdownWhenContentTypeIsNull() {
        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto()
                .contentType(null)
                .fileName("apunte.md")
                .size(1024L);

        ContentInput.ValidatedFile validated = ContentInput.validateFile(request);

        assertThat(validated.kind()).isEqualTo(FileKind.MARKDOWN);
        assertThat(validated.name()).isEqualTo("apunte.md");
        assertThat(validated.size()).isEqualTo(1024L);
    }

    @ParameterizedTest
    @CsvSource({
            "application/msword, doc.pdf",
            "application/vnd.ms-excel, sheet.xlsx",
            "application/vnd.ms-powerpoint, slides.pptx",
            "text/plain, pagina.html",
            "text/html, notas.txt",
            "text/markdown, doc.pdf",
            "text/x-markdown, doc.pdf",
            "text/markdown, malware.exe",
            "text/x-markdown, malware.exe"
    })
    void rejectsMismatchedExtension(String contentType, String fileName) {
        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto()
                .contentType(contentType)
                .fileName(fileName)
                .size(1024L);

        assertThatThrownBy(() -> ContentInput.validateFile(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("The file extension does not match its type.");
    }

    @Test
    void rejectsUnsupportedContentType() {
        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto()
                .contentType("application/x-executable")
                .fileName("malware.exe")
                .size(1024L);

        assertThatThrownBy(() -> ContentInput.validateFile(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining(
                        "Allowed types: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML, Markdown, PNG, JPEG and WEBP.");
    }

    @Test
    void rejectsOctetStreamWhenExtensionIsNotMarkdown() {
        CreateCourseContentRequestDto exeRequest = new CreateCourseContentRequestDto()
                .contentType("application/octet-stream")
                .fileName("malware.exe")
                .size(1024L);

        assertThatThrownBy(() -> ContentInput.validateFile(exeRequest))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining(
                        "Allowed types: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML, Markdown, PNG, JPEG and WEBP.");

        CreateCourseContentRequestDto pdfRequest = new CreateCourseContentRequestDto()
                .contentType("application/octet-stream")
                .fileName("informe.pdf")
                .size(1024L);

        assertThatThrownBy(() -> ContentInput.validateFile(pdfRequest))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining(
                        "Allowed types: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML, Markdown, PNG, JPEG and WEBP.");
    }

    @Test
    void rejectsInvalidFileSize() {
        CreateCourseContentRequestDto zero = new CreateCourseContentRequestDto()
                .contentType("application/pdf")
                .fileName("a.pdf")
                .size(0L);

        assertThatThrownBy(() -> ContentInput.validateFile(zero))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("The file must be between 1 byte and 20 MB.");

        CreateCourseContentRequestDto tooLarge = new CreateCourseContentRequestDto()
                .contentType("application/pdf")
                .fileName("a.pdf")
                .size(25L * 1024 * 1024);

        assertThatThrownBy(() -> ContentInput.validateFile(tooLarge))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("The file must be between 1 byte and 20 MB.");
    }
}
