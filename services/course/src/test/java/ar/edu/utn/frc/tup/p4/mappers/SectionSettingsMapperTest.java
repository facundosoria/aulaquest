package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.SectionContentSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionPresentationSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SectionSettingsMapperTest {

    @Test
    void nullLegacyDocumentGetsIndependentDefaultsWithoutMutation() {
        CourseSection section = new CourseSection();
        section.setSettings(null);
        var first = SectionSettingsMapper.toResponse(section);
        first.getPresentation().setIcon("star");
        var second = SectionSettingsMapper.toResponse(section);
        assertEquals("book", second.getPresentation().getIcon());
        assertEquals(0, second.getRevision());
        assertEquals(1, second.getSchemaVersion());
    }

    @Test
    void mergesNullAndMissingFieldsWithoutChangingOriginalMaps() {
        Map<String, Object> previous = Map.of("visible", false,
                "content", Map.of("format", "PLAIN_TEXT", "html", "Keep"),
                "presentation", Map.of("accentColor", "#abcdef", "icon", "star"));
        var patch = new SectionSettingsRequestDto().presentation(
                new SectionPresentationSettingsDto().showDescription(false).icon(null));
        Map<String, Object> result = SectionSettingsMapper.toStorage(previous, patch, true);
        assertEquals(false, result.get("visible"));
        assertEquals(Map.of("format", "PLAIN_TEXT", "html", "Keep"), result.get("content"));
        Map<?, ?> presentation = (Map<?, ?>) result.get("presentation");
        assertEquals("star", presentation.get("icon"));
        assertEquals(false, presentation.get("showDescription"));
        assertEquals(Map.of("accentColor", "#abcdef", "icon", "star"), previous.get("presentation"));
    }

    @Test
    void storedCamelCaseDocumentsTravelAsSnakeCaseWithoutAMigration() {
        CourseSection section = new CourseSection();
        section.setSettings(Map.of("schemaVersion", 1,
                "presentation", Map.of("accentColor", "#abcdef", "collapsedByDefault", true),
                "navigation", Map.of("displayInCourseIndex", false)));
        var response = SectionSettingsMapper.toResponse(section);
        assertEquals("#abcdef", response.getPresentation().getAccentColor());
        assertEquals(true, response.getPresentation().getCollapsedByDefault());
        assertEquals(false, response.getNavigation().getDisplayInCourseIndex());

        String wire = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(response);
        assertTrue(wire.contains("\"accent_color\":\"#abcdef\""));
        assertTrue(wire.contains("\"display_in_course_index\":false"));
        assertFalse(wire.contains("accentColor"));

        Map<String, Object> stored = SectionSettingsMapper.toStorage(section.getSettings(),
                new SectionSettingsRequestDto(), true);
        assertEquals(1, stored.get("schemaVersion"));
        assertFalse(stored.containsKey("schema_version"));
        assertEquals("#abcdef", ((Map<?, ?>) stored.get("presentation")).get("accentColor"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<p onclick='evil()'>Hello<script>alert(1)</script></p>",
            "<p>Hello<iframe src='https://evil.test'></iframe></p>",
            "<svg onload='evil()'></svg><p>Hello</p>",
            "<p style='background:url(javascript:evil())'>Hello</p>",
            "<p>Hello<img src='https://evil.test/x' onerror='evil()'></p>"
    })
    void stripsExecutableMarkupAndEmbeddedResources(String html) {
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(html));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        assertEquals("<p>Hello</p>", ((Map<?, ?>) result.get("content")).get("html"));
    }

    @Test
    void removesEncodedJavascriptLinksAndKeepsRichText() {
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(
                "<h2>Heading</h2><ul><li><strong>Bold</strong></li></ul>"
                        + "<a href='java&#x73;cript:alert(1)'>bad</a>"
                        + "<a href='https://example.org'>safe</a>"));
        Map<?, ?> content = (Map<?, ?>) SectionSettingsMapper.toStorage(Map.of(), request, false).get("content");
        String html = content.get("html").toString();
        assertFalse(html.contains("javascript"));
        assertTrue(html.contains("<h2>Heading</h2>"));
        assertTrue(html.contains("<strong>Bold</strong>"));
        assertTrue(html.contains("href=\"https://example.org\""));
    }

    @Test
    void plainTextRemainsLiteralAndEmptyContentCanClearExistingText() {
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto()
                .format(SectionContentSettingsDto.FormatEnum.PLAIN_TEXT).html("<script>literal</script>"));
        Map<String, Object> stored = SectionSettingsMapper.toStorage(Map.of(), request, false);
        assertEquals("<script>literal</script>", ((Map<?, ?>) stored.get("content")).get("html"));
        var clear = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(""));
        Map<String, Object> cleared = SectionSettingsMapper.toStorage(stored, clear, true);
        assertEquals(Map.of("format", "PLAIN_TEXT", "html", ""), cleared.get("content"));
    }

    @Test
    void markdownRemainsLiteralWithoutJsoupSanitizationAndMapsToResponse() {
        String markdown = "# Title\n\n* item 1\n* item 2\n\n<script>alert('md')</script>\n[link](https://example.com)";
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto()
                .format(SectionContentSettingsDto.FormatEnum.MARKDOWN).html(markdown));
        Map<String, Object> stored = SectionSettingsMapper.toStorage(Map.of(), request, false);
        assertEquals("MARKDOWN", ((Map<?, ?>) stored.get("content")).get("format"));
        assertEquals(markdown, ((Map<?, ?>) stored.get("content")).get("html"));

        CourseSection section = new CourseSection();
        section.setSettings(stored);
        var response = SectionSettingsMapper.toResponse(section);
        assertEquals(SectionContentSettingsDto.FormatEnum.MARKDOWN, response.getContent().getFormat());
        assertEquals(markdown, response.getContent().getHtml());
    }

    @Test
    void markdownRespectsContentLengthLimit() {
        String maxLengthMarkdown = "m".repeat(100000);
        var validRequest = new SectionSettingsRequestDto().content(new SectionContentSettingsDto()
                .format(SectionContentSettingsDto.FormatEnum.MARKDOWN).html(maxLengthMarkdown));
        Map<String, Object> stored = SectionSettingsMapper.toStorage(Map.of(), validRequest, false);
        assertEquals(maxLengthMarkdown, ((Map<?, ?>) stored.get("content")).get("html"));

        String oversizedMarkdown = "m".repeat(100001);
        var oversizedRequest = new SectionSettingsRequestDto().content(new SectionContentSettingsDto()
                .format(SectionContentSettingsDto.FormatEnum.MARKDOWN).html(oversizedMarkdown));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> SectionSettingsMapper.toStorage(Map.of(), oversizedRequest, false));
        assertTrue(ex.getMessage().contains("content.html must be at most 100000 characters"));
    }

    @Test
    void rejectsUnsupportedSchemaInsteadOfDowngradingIt() {
        assertThrows(ResponseStatusException.class, () -> SectionSettingsMapper.toStorage(
                Map.of("schemaVersion", 2), new SectionSettingsRequestDto(), false));
        assertThrows(ResponseStatusException.class, () -> SectionSettingsMapper.toStorage(
                Map.of(), new SectionSettingsRequestDto().schemaVersion(2), true));
    }

    @Test
    void rejectsHtmlWhoseSafeLinkAttributesWouldExceedTheStoredLimit() {
        String html = "<a href='https://example.org'>link</a>".repeat(2000);
        assertTrue(html.length() < 100000);
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(html));
        assertThrows(ResponseStatusException.class, () -> SectionSettingsMapper.toStorage(Map.of(), request, false));
    }

    @Test
    void rejectsOversizeContentAndInvalidCrossFieldPatch() {
        var oversized = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().html("a".repeat(100001)));
        assertThrows(ResponseStatusException.class, () -> SectionSettingsMapper.toStorage(Map.of(), oversized, false));
        var disable = new SectionSettingsRequestDto()
                .presentation(new SectionPresentationSettingsDto().collapsible(false));
        assertThrows(ResponseStatusException.class, () -> SectionSettingsMapper.toStorage(
                Map.of("presentation", Map.of("collapsedByDefault", true)), disable, true));
    }

    @Test
    void newSectionStartsCollapsed() {
        Map<String, Object> result = SectionSettingsMapper.toStorage(
                Map.of("visible", true), new SectionSettingsRequestDto(), false);
        Map<?, ?> presentation = (Map<?, ?>) result.get("presentation");
        assertEquals(true, presentation.get("collapsedByDefault"));
        assertEquals(true, presentation.get("collapsible"));
    }

    @Test
    void newSectionThatCannotCollapseStartsOpen() {
        var request = new SectionSettingsRequestDto()
                .presentation(new SectionPresentationSettingsDto().collapsible(false));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        Map<?, ?> presentation = (Map<?, ?>) result.get("presentation");
        assertEquals(false, presentation.get("collapsedByDefault"));
        assertEquals(false, presentation.get("collapsible"));
    }

    @Test
    void newSectionKeepsAnOpenStartChosenByTheProfessor() {
        var request = new SectionSettingsRequestDto()
                .presentation(new SectionPresentationSettingsDto().collapsedByDefault(false));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        assertEquals(false, ((Map<?, ?>) result.get("presentation")).get("collapsedByDefault"));
    }

    @Test
    void stillRejectsACollapsedStartAskedForASectionThatCannotCollapse() {
        var request = new SectionSettingsRequestDto().presentation(
                new SectionPresentationSettingsDto().collapsible(false).collapsedByDefault(true));
        assertThrows(ResponseStatusException.class,
                () -> SectionSettingsMapper.toStorage(Map.of(), request, false));
    }

    @Test
    void patchThatStopsCollapsingALegacySectionWithoutAStoredStartOpensIt() {
        var patch = new SectionSettingsRequestDto()
                .presentation(new SectionPresentationSettingsDto().collapsible(false));
        Map<String, Object> result = SectionSettingsMapper.toStorage(
                Map.of("presentation", Map.of("icon", "star")), patch, true);
        Map<?, ?> presentation = (Map<?, ?>) result.get("presentation");
        assertEquals(false, presentation.get("collapsedByDefault"));
        assertEquals("star", presentation.get("icon"));
    }

    @Test
    void patchKeepsTheStoredOpenStartOfAnExistingSection() {
        var patch = new SectionSettingsRequestDto()
                .presentation(new SectionPresentationSettingsDto().icon("star"));
        Map<String, Object> result = SectionSettingsMapper.toStorage(
                Map.of("presentation", Map.of("collapsedByDefault", false)), patch, true);
        assertEquals(false, ((Map<?, ?>) result.get("presentation")).get("collapsedByDefault"));
    }

    @Test
    void readOfASectionWithoutSettingsStartsCollapsed() {
        CourseSection section = new CourseSection();
        section.setSettings(null);
        assertEquals(true, SectionSettingsMapper.toResponse(section).getPresentation().getCollapsedByDefault());
    }

    @Test
    void readOfALegacyNonCollapsibleSectionWithoutAStoredStartIsOpen() {
        CourseSection section = new CourseSection();
        section.setSettings(Map.of("schemaVersion", 1, "presentation", Map.of("collapsible", false)));
        var presentation = SectionSettingsMapper.toResponse(section).getPresentation();
        assertEquals(false, presentation.getCollapsedByDefault());
        assertEquals(false, presentation.getCollapsible());
    }

    @Test
    void preservesWhitelistedInlineStylesOnHtmlElements() {
        String html = "<p style=\"color:#fff;background-color:#123456\">Styled text</p>"
                + "<div style=\"font-size:14px;font-weight:bold;font-style:italic;font-family:sans-serif;"
                + "text-align:center;text-decoration:underline;line-height:1.5;letter-spacing:1px;"
                + "margin:10px;margin-top:5px;padding:8px;padding-left:4px;"
                + "border:1px solid #333;border-radius:4px;width:100px;max-width:200px\">Box</div>";
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(html));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        String storedHtml = ((Map<?, ?>) result.get("content")).get("html").toString();
        assertTrue(storedHtml.contains("style=\"color:#fff;background-color:#123456\""));
        assertTrue(storedHtml.contains("border-radius:4px"));
        assertTrue(storedHtml.contains("max-width:200px"));
    }

    @Test
    void discardsDisallowedPropertiesAndDangerousStyleValues() {
        String html = "<p style=\"color:#fff;background:url(http://x);position:absolute;"
                + "font-weight:expression(alert(1));display:none;z-index:99;"
                + "text-decoration:@import;behavior:url(x);-moz-binding:url(y);"
                + "border:1px\\solid red;float:left;background-color:#123456\">Mixed</p>"
                + "<span style=\"position:fixed;top:0;left:0\">Only Disallowed</span>";
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(html));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        String storedHtml = ((Map<?, ?>) result.get("content")).get("html").toString();

        assertEquals("<p style=\"color:#fff;background-color:#123456\">Mixed</p><span>Only Disallowed</span>",
                storedHtml);
        assertFalse(storedHtml.contains("url("));
        assertFalse(storedHtml.contains("expression"));
        assertFalse(storedHtml.contains("@import"));
        assertFalse(storedHtml.contains("behavior"));
        assertFalse(storedHtml.contains("-moz-binding"));
        assertFalse(storedHtml.contains("\\"));
        assertFalse(storedHtml.contains("position"));
        assertFalse(storedHtml.contains("display"));
        assertFalse(storedHtml.contains("float"));
        assertFalse(storedHtml.contains("z-index"));
    }

    @Test
    void styleElementsAndImgTagsRemainRemoved() {
        String html = "<style>body { background: red; }</style><p>Hello<img src=\"https://example.org/pic.png\"></p>";
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(html));
        Map<String, Object> result = SectionSettingsMapper.toStorage(Map.of(), request, false);
        String storedHtml = ((Map<?, ?>) result.get("content")).get("html").toString();
        assertEquals("<p>Hello</p>", storedHtml);
    }

    @Test
    void rejectsSanitizedHtmlExceedingMaxLengthDueToStyleExpansion() {
        String paragraph = "<p style=\"color:#fff;background-color:#123456\">Text</p>";
        String largeHtml = paragraph.repeat(2000);
        assertTrue(largeHtml.length() > 100000);
        var request = new SectionSettingsRequestDto().content(new SectionContentSettingsDto().html(largeHtml));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> SectionSettingsMapper.toStorage(Map.of(), request, false));
        assertTrue(ex.getMessage().contains("content.html must be at most 100000 characters"));
    }
}
