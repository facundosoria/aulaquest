package ar.edu.utn.frc.tup.p4.services.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Covers the accepted file types, their extensions and the size limit. */
class FileKindTest {

    @ParameterizedTest
    @CsvSource({
            "application/pdf, PDF",
            "APPLICATION/PDF, PDF",
            "' text/csv ', CSV",
            "image/jpeg, JPEG",
            "image/webp, WEBP",
            "application/msword, DOC",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document, DOCX",
            "application/vnd.ms-excel, XLS",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet, XLSX",
            "application/vnd.ms-powerpoint, PPT",
            "text/html, HTML",
            "' TEXT/HTML ', HTML",
            "text/markdown, MARKDOWN",
            "' TEXT/MARKDOWN ', MARKDOWN",
            "text/x-markdown, MARKDOWN",
            "' TEXT/X-MARKDOWN ', MARKDOWN",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation, PPTX"})
    void findsTheKindByItsMimeType(String declared, FileKind expected) {
        assertThat(FileKind.forContentType(declared)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({"application/x-msdownload", "image/svg+xml", "video/mp4", "''"})
    void rejectsAnUnknownMimeType(String declared) {
        assertThat(FileKind.forContentType(declared)).isEmpty();
    }

    @Test
    void rejectsAMissingMimeType() {
        assertThat(FileKind.forContentType(null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "PDF, informe.pdf, true",
            "PDF, INFORME.PDF, true",
            "PDF, mi.tp.final.pdf, true",
            "PDF, informe.exe, false",
            "PDF, informe.pdf.exe, false",
            "PDF, informe, false",
            "PDF, informe., false",
            "PDF, .pdf, true",
            "JPEG, foto.jpg, true",
            "JPEG, foto.jpeg, true",
            "JPEG, foto.png, false",
            "DOCX, tp.doc, false",
            "DOC, tp.doc, true",
            "DOC, tp.docx, false",
            "XLS, libro.xls, true",
            "XLS, libro.xlsx, false",
            "PPT, charla.ppt, true",
            "PPT, charla.pptx, false",
            "HTML, pagina.html, true",
            "HTML, PAGINA.HTM, true",
            "HTML, pagina.html.exe, false",
            "HTML, pagina.txt, false",
            "MARKDOWN, notas.md, true",
            "MARKDOWN, NOTAS.MARKDOWN, true",
            "MARKDOWN, notas.markdown, true",
            "MARKDOWN, notas.md.exe, false",
            "MARKDOWN, notas.txt, false",
            "MARKDOWN, notas.exe, false",
            "MARKDOWN, .md, true",
            "MARKDOWN, .markdown, true"})
    void acceptsOnlyTheExtensionsOfTheKind(FileKind kind, String fileName, boolean accepted) {
        assertThat(kind.acceptsFileName(fileName)).isEqualTo(accepted);
    }

    @Test
    void theStoredExtensionIsTheFirstOneOfTheKind() {
        assertThat(FileKind.JPEG.extension()).isEqualTo("jpg");
        assertThat(FileKind.PDF.extension()).isEqualTo("pdf");
        assertThat(FileKind.MARKDOWN.extension()).isEqualTo("md");
        assertThat(FileKind.MARKDOWN.contentType()).isEqualTo("text/markdown");
    }

    @Test
    void anHtmlPageIsStoredAsHtmlAndIsTheOnlyKindNeverShownInline() {
        assertThat(FileKind.HTML.extension()).isEqualTo("html");
        assertThat(FileKind.HTML.inlineAllowed()).isFalse();
        assertThat(java.util.Arrays.stream(FileKind.values()).filter(kind -> kind != FileKind.HTML))
                .allMatch(FileKind::inlineAllowed);
    }

    @Test
    void decidesInlineByTheStoredTypeAndKeepsTheRequestForAnUnknownOne() {
        assertThat(FileKind.inlineAllowed("text/html")).isFalse();
        assertThat(FileKind.inlineAllowed(" Text/HTML ")).isFalse();
        assertThat(FileKind.inlineAllowed("text/markdown")).isTrue();
        assertThat(FileKind.inlineAllowed("text/x-markdown")).isTrue();
        assertThat(FileKind.inlineAllowed("application/pdf")).isTrue();
        assertThat(FileKind.inlineAllowed("image/png")).isTrue();
        assertThat(FileKind.inlineAllowed("application/x-unknown")).isTrue();
        assertThat(FileKind.inlineAllowed(null)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "text/markdown, guia.md, MARKDOWN",
            "text/markdown, GUIA.MARKDOWN, MARKDOWN",
            "text/x-markdown, guia.md, MARKDOWN",
            "text/x-markdown, GUIA.MARKDOWN, MARKDOWN",
            "application/octet-stream, guia.md, MARKDOWN",
            "application/octet-stream, guia.markdown, MARKDOWN",
            "' APPLICATION/OCTET-STREAM ', guia.md, MARKDOWN",
            "'', guia.md, MARKDOWN",
            "'   ', guia.markdown, MARKDOWN",
            "text/html, pagina.html, HTML",
            "text/html, PAGINA.HTM, HTML",
            "application/pdf, documento.pdf, PDF"
    })
    void resolvesKindByMimeAndFileName(String declared, String fileName, FileKind expected) {
        assertThat(FileKind.resolve(declared, fileName)).contains(expected);
    }

    @Test
    void resolvesMarkdownWhenMimeIsMissingAndExtensionIsMarkdown() {
        assertThat(FileKind.resolve(null, "guia.md")).contains(FileKind.MARKDOWN);
        assertThat(FileKind.resolve(null, "guia.markdown")).contains(FileKind.MARKDOWN);
    }

    @ParameterizedTest
    @CsvSource({
            "application/octet-stream, documento.pdf",
            "application/octet-stream, malware.exe",
            "application/octet-stream, guia.md.exe",
            "application/octet-stream, ''",
            "'', documento.pdf",
            "'', malware.exe",
            "application/x-unknown, guia.md",
            "application/x-executable, malware.exe"
    })
    void rejectsUnsupportedMimeAndFileNameCombinations(String declared, String fileName) {
        assertThat(FileKind.resolve(declared, fileName)).isEmpty();
    }

    @Test
    void theLimitIsTwentyMegabytes() {
        assertThat(FileKind.MAX_BYTES).isEqualTo(20L * 1024 * 1024);
    }
}
