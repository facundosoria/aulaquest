package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the rules of the system settings SYS-01..07 (HU19 CA2).
 */
@Tag("unit")
@DisplayName("SystemSettingRules")
class SystemSettingRulesTest {

    /** First bytes of every PNG file. */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    @Test
    @DisplayName("SYS-01..09 are known and any other key is not")
    void isKnown_systemAndOtherKeys_onlyAcceptsSys01To08() {
        // WHEN / THEN
        assertTrue(SystemSettingRules.isKnown("SYS-01"));
        assertTrue(SystemSettingRules.isKnown("SYS-05"));
        assertTrue(SystemSettingRules.isKnown("SYS-06"));
        assertTrue(SystemSettingRules.isKnown("SYS-07"));
        assertTrue(SystemSettingRules.isKnown("SYS-08"));
        assertTrue(SystemSettingRules.isKnown("SYS-09"));
        assertFalse(SystemSettingRules.isKnown("SYS-10"));
        assertFalse(SystemSettingRules.isKnown("PAR-01"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SYS-01", "SYS-02", "SYS-03", "SYS-04", "SYS-05", "SYS-06", "SYS-09"})
    @DisplayName("a null value is mandatory for every key but SYS-07 and SYS-08")
    void toStoredValue_nullForNonNullableKey_throwsValueIsMandatory(String key) {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue(key, null));

        // THEN
        assertEquals("Value is mandatory", exception.getMessage());
    }

    @Test
    @DisplayName("a null logo removes it and is stored as JSON null")
    void toStoredValue_nullLogo_returnsJsonNull() {
        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-07", null);

        // THEN
        assertEquals("null", stored);
    }

    @Test
    @DisplayName("a null favicon removes it and is stored as JSON null")
    void toStoredValue_nullFavicon_returnsJsonNull() {
        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-08", null);

        // THEN
        assertEquals("null", stored);
    }

    static Stream<Arguments> validFavicons() {
        return Stream.of(
                Arguments.of("x-icon", dataUrl("image/x-icon", ico(16))),
                Arguments.of("vnd.microsoft.icon", dataUrl("image/vnd.microsoft.icon", ico(16))),
                Arguments.of("png", dataUrl("image/png", png(16))),
                Arguments.of("webp", dataUrl("image/webp", webp(16))),
                Arguments.of("svg", dataUrl("image/svg+xml", svg("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>"))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validFavicons")
    @DisplayName("a valid favicon is stored as a JSON string of its data URL")
    void toStoredValue_validFavicon_returnsJsonString(String scenario, String favicon) {
        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-08", favicon);

        // THEN
        assertEquals("\"" + favicon + "\"", stored);
    }

    static Stream<Arguments> validLogos() {
        return Stream.of(
                Arguments.of("png", dataUrl("image/png", png(16))),
                Arguments.of("webp", dataUrl("image/webp", webp(16))),
                Arguments.of("svg", dataUrl("image/svg+xml", svg("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>"))),
                Arguments.of("self-closing svg", dataUrl("image/svg+xml", svg("<SVG/>"))),
                Arguments.of("png of exactly 512 KiB", dataUrl("image/png", png(SystemSettingRules.MAX_LOGO_BYTES))),
                Arguments.of("png of 1 byte over the signature", dataUrl("image/png", png(PNG_SIGNATURE.length + 1))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validLogos")
    @DisplayName("a valid logo is stored as a JSON string of its data URL")
    void toStoredValue_validLogo_returnsJsonString(String scenario, String logo) {
        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-07", logo);

        // THEN
        assertEquals("\"" + logo + "\"", stored);
    }

    static Stream<Arguments> invalidLogos() {
        String shape = "Value for SYS-07 must be a base64 data URL of an SVG, PNG or WebP image, "
                + "e.g. data:image/png;base64,...";
        String content = "Value for SYS-07 must hold a safe image of the type its data URL declares";
        String size = "Value for SYS-07 must be an image of 1 to 524288 bytes";
        String type = "Value for SYS-07 must be null or a base64 data URL of an SVG, PNG or WebP image up to 512 KB";
        return Stream.of(
                Arguments.of("a number", 5, type),
                Arguments.of("a list", List.of("data:image/png;base64,AA=="), type),
                Arguments.of("a blank text", "  ", shape),
                Arguments.of("an http URL", "https://cdn.example.com/logo.png", shape),
                Arguments.of("a javascript URL", "javascript:alert(1)", shape),
                Arguments.of("a gif", dataUrl("image/gif", png(16)), shape),
                Arguments.of("an uppercase type", "data:IMAGE/PNG;base64," + base64(png(16)), shape),
                Arguments.of("no base64 marker", "data:image/png," + base64(png(16)), shape),
                Arguments.of("an empty payload", "data:image/png;base64,", shape),
                Arguments.of("surrounding blanks", " " + dataUrl("image/png", png(16)) + " ", shape),
                Arguments.of("broken padding", "data:image/png;base64,AAA==", "Value for SYS-07 must be valid base64"),
                Arguments.of("png of 512 KiB + 1 byte",
                        dataUrl("image/png", png(SystemSettingRules.MAX_LOGO_BYTES + 1)), size),
                Arguments.of("a text that is longer than any logo",
                        "data:image/png;base64," + "A".repeat(SystemSettingRules.MAX_LOGO_BYTES * 2), type),
                Arguments.of("a png that is not a png", dataUrl("image/png", "not a png".getBytes(StandardCharsets.UTF_8)),
                        content),
                Arguments.of("a png declared as webp", dataUrl("image/webp", png(16)), content),
                Arguments.of("a truncated webp", dataUrl("image/webp", "RIFF".getBytes(StandardCharsets.US_ASCII)),
                        content),
                Arguments.of("an svg without svg root", dataUrl("image/svg+xml", svg("<html></html>")), content),
                Arguments.of("an svg with a script",
                        dataUrl("image/svg+xml", svg("<svg><script>alert(1)</script></svg>")), content),
                Arguments.of("an svg with an event handler",
                        dataUrl("image/svg+xml", svg("<svg onload=\"alert(1)\"></svg>")), content),
                Arguments.of("an svg with a javascript link",
                        dataUrl("image/svg+xml", svg("<svg><a href=\"JavaScript:alert(1)\"/></svg>")), content),
                Arguments.of("an svg with embedded html",
                        dataUrl("image/svg+xml", svg("<svg><foreignObject><p/></foreignObject></svg>")), content));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidLogos")
    @DisplayName("a logo that breaks the rule is rejected with the reason")
    void toStoredValue_invalidLogo_throwsWithMessage(String scenario, Object logo, String message) {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue("SYS-07", logo));

        // THEN
        assertEquals(message, exception.getMessage());
    }

    static Stream<Arguments> invalidFavicons() {
        String shape = "Value for SYS-08 must be a base64 data URL of an SVG, PNG, ICO or WebP image, "
                + "e.g. data:image/png;base64,...";
        String content = "Value for SYS-08 must hold a safe image of the type its data URL declares";
        String type = "Value for SYS-08 must be null or a base64 data URL of an SVG, PNG, ICO or WebP image up to 512 KB";
        return Stream.of(
                Arguments.of("a number", 123, type),
                Arguments.of("an http URL", "https://cdn.example.com/favicon.ico", shape),
                Arguments.of("broken base64", "data:image/x-icon;base64,AAA==", "Value for SYS-08 must be valid base64"),
                Arguments.of("an ico that is not an ico", dataUrl("image/x-icon", "not an ico".getBytes(StandardCharsets.UTF_8)), content));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidFavicons")
    @DisplayName("a favicon that breaks the rule is rejected with the reason")
    void toStoredValue_invalidFavicon_throwsWithMessage(String scenario, Object favicon, String message) {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue("SYS-08", favicon));

        // THEN
        assertEquals(message, exception.getMessage());
    }

    private static byte[] ico(int size) {
        byte[] image = new byte[size];
        image[2] = 0x01;
        return image;
    }

    private static byte[] png(int size) {
        byte[] image = new byte[size];
        System.arraycopy(PNG_SIGNATURE, 0, image, 0, Math.min(size, PNG_SIGNATURE.length));
        return image;
    }

    private static byte[] webp(int size) {
        return Arrays.copyOf("RIFF\0\0\0\0WEBP".getBytes(StandardCharsets.US_ASCII), size);
    }

    private static byte[] svg(String markup) {
        return markup.getBytes(StandardCharsets.UTF_8);
    }

    private static String base64(byte[] image) {
        return Base64.getEncoder().encodeToString(image);
    }

    private static String dataUrl(String type, byte[] image) {
        return "data:" + type + ";base64," + base64(image);
    }

    @Test
    @DisplayName("an unknown key is rejected")
    void toStoredValue_unknownKey_throws() {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue("SYS-99", "es"));

        // THEN
        assertEquals("Unknown system setting SYS-99", exception.getMessage());
    }

    static Stream<Arguments> validTextValues() {
        return Stream.of(
                Arguments.of("SYS-01", "es"),
                Arguments.of("SYS-01", "en"),
                Arguments.of("SYS-02", "America/Argentina/Cordoba"),
                Arguments.of("SYS-02", "UTC"),
                Arguments.of("SYS-03", "dd/MM/yyyy HH:mm"),
                Arguments.of("SYS-03", "yyyy-MM-dd"),
                Arguments.of("SYS-03", "d.M.yy h:mm a"),
                Arguments.of("SYS-04", "es-AR"),
                Arguments.of("SYS-04", "en-US"),
                Arguments.of("SYS-09", "donut"),
                Arguments.of("SYS-09", "bar"),
                Arguments.of("SYS-09", "bar-horizontal"),
                Arguments.of("SYS-09", "table"));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("validTextValues")
    @DisplayName("a valid text value is stored as it came")
    void toStoredValue_validText_returnsSameText(String key, String value) {
        // WHEN
        String stored = SystemSettingRules.toStoredValue(key, value);

        // THEN
        assertEquals(value, stored);
    }

    static Stream<Arguments> invalidTextValues() {
        return Stream.of(
                Arguments.of("SYS-01", "fr"),
                Arguments.of("SYS-01", "ES"),
                Arguments.of("SYS-02", "Cordoba"),
                Arguments.of("SYS-02", "+03:00"),
                Arguments.of("SYS-03", "HH:mm"),
                Arguments.of("SYS-03", "dd/MM/yyyy 'at' HH:mm"),
                Arguments.of("SYS-03", "ddd/MM/yyyy"),
                Arguments.of("SYS-03", "dd/MM/yyyy HH:mm:ss - dd/MM/yyyy HH:mm:ss"),
                Arguments.of("SYS-04", "es"),
                Arguments.of("SYS-04", "es_AR"),
                Arguments.of("SYS-04", "xx-XX"),
                Arguments.of("SYS-09", "line"),
                Arguments.of("SYS-09", "pie"),
                Arguments.of("SYS-09", "DONUT"));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("invalidTextValues")
    @DisplayName("a text value that breaks its rule is rejected")
    void toStoredValue_invalidText_throws(String key, String value) {
        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class, () -> SystemSettingRules.toStoredValue(key, value));
    }

    @Test
    @DisplayName("an invalid default chart type for SYS-09 is rejected with the allowed options")
    void toStoredValue_invalidDefaultChartType_throwsWithMessage() {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue("SYS-09", "pie"));

        // THEN
        assertEquals("Value for SYS-09 must be donut, bar, bar-horizontal or table", exception.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SYS-01", "SYS-02", "SYS-03", "SYS-04", "SYS-09"})
    @DisplayName("a blank or non-text value is rejected for the text settings")
    void toStoredValue_blankOrNonText_throws(String key) {
        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class, () -> SystemSettingRules.toStoredValue(key, "  "));
        assertThrows(InvalidParameterValueException.class, () -> SystemSettingRules.toStoredValue(key, null));
        assertThrows(InvalidParameterValueException.class, () -> SystemSettingRules.toStoredValue(key, 5));
    }

    static Stream<Arguments> validInstitutionalDomains() {
        return Stream.of(
                Arguments.of("institucion.edu", "[\"institucion.edu\"]"),
                Arguments.of("frc.utn.edu.ar", "[\"frc.utn.edu.ar\"]"),
                Arguments.of("institucion.edu, frc.utn.edu.ar, gmail.com",
                        "[\"institucion.edu\", \"frc.utn.edu.ar\", \"gmail.com\"]"),
                Arguments.of("  UTN.EDU.AR , frc.utn.edu.ar, utn.edu.ar ",
                        "[\"utn.edu.ar\", \"frc.utn.edu.ar\"]"),
                Arguments.of(List.of("institucion.edu", "outlook.com"),
                        "[\"institucion.edu\", \"outlook.com\"]"),
                Arguments.of(List.of("FRC.UTN.EDU.AR", "frc.utn.edu.ar", "GMAIL.COM"),
                        "[\"frc.utn.edu.ar\", \"gmail.com\"]"),
                Arguments.of(List.of(), "[]"));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("validInstitutionalDomains")
    @DisplayName("valid institutional domains (string or list) are normalized and stored as JSON array")
    void toStoredValue_validInstitutionalDomains_returnsJsonArray(Object input, String expected) {
        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-06", input);

        // THEN
        assertEquals(expected, stored);
    }

    static Stream<Arguments> invalidInstitutionalDomains() {
        return Stream.of(
                Arguments.of("notadomain"),
                Arguments.of("user@institucion.edu"),
                Arguments.of("http://institucion.edu"),
                Arguments.of("@gmail"),
                Arguments.of("institucion.edu, notadomain"),
                Arguments.of("institucion.edu, user@institucion.edu"),
                Arguments.of("   "),
                Arguments.of(List.of("institucion.edu", "notadomain")),
                Arguments.of(List.of("institucion.edu", "   ")),
                Arguments.of(List.of("   ")),
                Arguments.of(5));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidInstitutionalDomains")
    @DisplayName("invalid institutional domains are rejected with InvalidParameterValueException")
    void toStoredValue_invalidInstitutionalDomains_throws(Object input) {
        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class, () -> SystemSettingRules.toStoredValue("SYS-06", input));
    }

    @Test
    @DisplayName("valid report limits are stored as snake_case JSON")
    void toStoredValue_validReportLimits_returnsJson() {
        // GIVEN
        Map<String, Object> limits = Map.of("min_days", 7, "default_days", 30, "max_days", 180);

        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-05", limits);

        // THEN
        assertEquals("{\"min_days\": 7, \"default_days\": 30, \"max_days\": 180}", stored);
    }

    @Test
    @DisplayName("report limits accept the bounds and whole decimals")
    void toStoredValue_boundaryReportLimits_isAccepted() {
        // GIVEN
        Map<String, Object> limits = Map.of(
                "min_days", 1L, "default_days", new BigDecimal("1.0"), "max_days", 366.0);

        // WHEN
        String stored = SystemSettingRules.toStoredValue("SYS-05", limits);

        // THEN
        assertEquals("{\"min_days\": 1, \"default_days\": 1, \"max_days\": 366}", stored);
    }

    static Stream<Arguments> invalidReportLimits() {
        return Stream.of(
                Arguments.of("min above max", Map.of("min_days", 200, "default_days", 30, "max_days", 180),
                        "Value for SYS-05 must keep min_days <= default_days <= max_days"),
                Arguments.of("default above max", Map.of("min_days", 7, "default_days", 181, "max_days", 180),
                        "Value for SYS-05 must keep min_days <= default_days <= max_days"),
                Arguments.of("zero days", Map.of("min_days", 0, "default_days", 30, "max_days", 180),
                        "Value for SYS-05: min_days must be between 1 and 366"),
                Arguments.of("more than a year", Map.of("min_days", 7, "default_days", 30, "max_days", 367),
                        "Value for SYS-05: max_days must be between 1 and 366"),
                Arguments.of("a fraction", Map.of("min_days", 7.5, "default_days", 30, "max_days", 180),
                        "Value for SYS-05 needs min_days as a whole number of days"),
                Arguments.of("a missing field", Map.of("min_days", 7, "max_days", 180),
                        "Value for SYS-05 needs default_days as a whole number of days"),
                Arguments.of("text days", Map.of("min_days", "7", "default_days", 30, "max_days", 180),
                        "Value for SYS-05 needs min_days as a whole number of days"),
                Arguments.of("camelCase keys", Map.of("minDays", 7, "defaultDays", 30, "maxDays", 180),
                        "Value for SYS-05 needs min_days as a whole number of days"),
                Arguments.of("a list", List.of(7, 30, 180),
                        "Value for SYS-05 must be an object with min_days, default_days and max_days"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidReportLimits")
    @DisplayName("report limits that break the rule are rejected with the field as it travels")
    void toStoredValue_invalidReportLimits_throwsWithMessage(String scenario, Object value, String message) {
        // WHEN
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> SystemSettingRules.toStoredValue("SYS-05", value));

        // THEN
        assertEquals(message, exception.getMessage());
    }
}
