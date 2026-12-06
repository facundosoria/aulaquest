package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests of the redrawing of the organization logo as PNG. */
@Tag("unit")
@DisplayName("ReportLogoPng")
class ReportLogoPngTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    private static final int VP8L_SIZE_OFFSET = 21;

    private static final int VP8L_WIDTH_MASK = 0x3FFF;

    private static final String PNG_PREFIX = "data:image/png;base64,";

    private static final String SVG = "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='20'>"
            + "<rect width='40' height='20' fill='#c00'/></svg>";

    // A lossless WebP of 8x4 red pixels, 36 bytes.
    private static final String WEBP_8X4 = "UklGRhwAAABXRUJQVlA4TA8AAAAvB8AAAAcQRY7+ByKi/wEA";

    private static String dataUrl(final String type, final byte[] bytes) {
        return "data:image/" + type + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    private static String svgUrl(final String svg) {
        return dataUrl("svg+xml", svg.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] png(final int width, final int height) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "png", out);
        return out.toByteArray();
    }

    // The WebP above with its width changed in the header (VP8L: 14 bits, minus one).
    private static byte[] webpDeclaringWidth(final int width) {
        final byte[] bytes = Base64.getDecoder().decode(WEBP_8X4);
        final ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        final int size = header.getInt(VP8L_SIZE_OFFSET);
        header.putInt(VP8L_SIZE_OFFSET, (size & ~VP8L_WIDTH_MASK) | (width - 1));
        return bytes;
    }

    private static String svgWithImage(final String href) {
        return "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' "
                + "width='20' height='20'><image xlink:href='" + href + "' width='20' height='20'/></svg>";
    }

    private static BufferedImage decode(final String pngDataUrl) throws IOException {
        assertNotNull(pngDataUrl);
        assertTrue(pngDataUrl.startsWith(PNG_PREFIX));
        return ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode(pngDataUrl.substring(PNG_PREFIX.length()))));
    }

    @Test
    @DisplayName("A PNG stays as it is")
    void toPngDataUrl_png_returnsSameValue() throws IOException {
        // GIVEN
        final String png = dataUrl("png", png(4, 4));
        // WHEN / THEN
        assertEquals(png, ReportLogoPng.toPngDataUrl(png, ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An SVG is redrawn as PNG keeping its proportion")
    void toPngDataUrl_svg_returnsPngWithSameRatio() throws IOException {
        // GIVEN / WHEN
        final BufferedImage image = decode(ReportLogoPng.toPngDataUrl(svgUrl(SVG), ORGANIZATION_ID));
        // THEN
        assertEquals(640, image.getWidth());
        assertEquals(2.0, (double) image.getWidth() / image.getHeight(), 0.01);
    }

    @Test
    @DisplayName("A very tall SVG stays inside the box, not 640 pixels wide by thousands high")
    void toPngDataUrl_tallSvg_staysInsideTheBox() throws IOException {
        // GIVEN
        final String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='1' height='1000'>"
                + "<rect width='1' height='1000'/></svg>";
        // WHEN
        final BufferedImage image = decode(ReportLogoPng.toPngDataUrl(svgUrl(svg), ORGANIZATION_ID));
        // THEN
        assertEquals(640, image.getHeight());
        assertTrue(image.getWidth() < 640);
    }

    @Test
    @DisplayName("An SVG with an image embedded in it keeps the logo")
    void toPngDataUrl_svgWithEmbeddedImage_returnsPng() throws IOException {
        // GIVEN
        final String svg = "<svg xmlns='http://www.w3.org/2000/svg' "
                + "xmlns:xlink='http://www.w3.org/1999/xlink' width='20' height='20'>"
                + "<image xlink:href='" + dataUrl("png", png(8, 8)) + "' width='20' height='20'/></svg>";
        // WHEN / THEN
        assertNotNull(decode(ReportLogoPng.toPngDataUrl(svgUrl(svg), ORGANIZATION_ID)));
    }

    @Test
    @DisplayName("An SVG that points to a server does not reach it")
    void toPngDataUrl_svgWithRemoteImage_doesNotConnect() throws IOException {
        // GIVEN
        try (ServerSocket server = new ServerSocket(0)) {
            server.setSoTimeout(1500);
            final String svg = "<svg xmlns='http://www.w3.org/2000/svg' "
                    + "xmlns:xlink='http://www.w3.org/1999/xlink' width='10' height='10'>"
                    + "<image xlink:href='http://127.0.0.1:" + server.getLocalPort() + "/logo.png' "
                    + "width='10' height='10'/></svg>";
            // WHEN
            final String result = ReportLogoPng.toPngDataUrl(svgUrl(svg), ORGANIZATION_ID);
            // THEN
            assertNull(result);
            assertThrows(SocketTimeoutException.class, server::accept);
        }
    }

    @Test
    @DisplayName("An SVG that embeds a PNG over the size limit is refused, not decoded")
    void toPngDataUrl_svgWithOversizedEmbeddedPng_returnsNull() throws IOException {
        // GIVEN: a 3000 x 3000 PNG (9 megapixels, a few KB) inside a 20 x 20 SVG
        final String svg = svgWithImage(dataUrl("png", png(3000, 3000)));
        // WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(svgUrl(svg), ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An SVG that embeds a PNG over the pixel budget with sides in range is refused")
    void toPngDataUrl_svgWithEmbeddedPngOverPixelBudget_returnsNull() throws IOException {
        // GIVEN: 2048 x 2048 is 4.19 megapixels
        final String svg = svgWithImage(dataUrl("png", png(2048, 2048)));
        // WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(svgUrl(svg), ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An SVG that embeds an image that cannot be checked, or another SVG, is refused")
    void toPngDataUrl_svgWithUncheckableEmbeddedImage_returnsNull() {
        // GIVEN / WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(
                svgUrl(svgWithImage(dataUrl("png", new byte[] {1, 2, 3, 4}))), ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl(
                svgUrl(svgWithImage(svgUrl(SVG))), ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A PNG over the size limit is not passed to the report")
    void toPngDataUrl_oversizedPng_returnsNull() throws IOException {
        // GIVEN / WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(dataUrl("png", png(3000, 3000)), ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl(dataUrl("png", new byte[] {1, 2, 3}), ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A WebP over 2048 pixels is refused before it is decoded")
    void toPngDataUrl_oversizedWebp_returnsNull() {
        // GIVEN: the same 8 x 4 file, saying it is 4096 wide
        final String webp = dataUrl("webp", webpDeclaringWidth(4096));
        // WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(webp, ORGANIZATION_ID));
        assertNotNull(ReportLogoPng.toPngDataUrl("data:image/webp;base64," + WEBP_8X4, ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A WebP is redrawn as PNG")
    void toPngDataUrl_webp_returnsPng() throws IOException {
        // GIVEN / WHEN
        final BufferedImage image = decode(ReportLogoPng.toPngDataUrl(
                "data:image/webp;base64," + WEBP_8X4, ORGANIZATION_ID));
        // THEN
        assertEquals(8, image.getWidth());
        assertEquals(4, image.getHeight());
    }

    @Test
    @DisplayName("A broken SVG, a broken WebP and anything else give null")
    void toPngDataUrl_unreadableOrUnknown_returnsNull() throws IOException {
        // GIVEN / WHEN / THEN
        assertNull(ReportLogoPng.toPngDataUrl(svgUrl("no xml"), ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl(dataUrl("webp", new byte[] {1, 2, 3}), ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl(dataUrl("jpeg", png(2, 2)), ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl("not a data url", ORGANIZATION_ID));
        assertNull(ReportLogoPng.toPngDataUrl(null, ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Raw PNG, JPEG, WebP and SVG bytes are converted to a PNG data URL")
    void bytesToPngDataUrl_supportedFormats_returnPngDataUrl() throws IOException {
        // GIVEN
        final byte[] rawPng = png(12, 6);
        final byte[] rawJpeg = jpeg(16, 8);
        final byte[] rawWebp = Base64.getDecoder().decode(WEBP_8X4);
        final byte[] rawSvg = SVG.getBytes(StandardCharsets.UTF_8);

        // WHEN / THEN
        final BufferedImage pngImg = decode(ReportLogoPng.bytesToPngDataUrl(rawPng, "image/png", ORGANIZATION_ID));
        assertEquals(12, pngImg.getWidth());
        assertEquals(6, pngImg.getHeight());

        final BufferedImage jpegImg = decode(ReportLogoPng.bytesToPngDataUrl(rawJpeg, "image/jpeg", ORGANIZATION_ID));
        assertEquals(16, jpegImg.getWidth());
        assertEquals(8, jpegImg.getHeight());

        final BufferedImage webpImg = decode(ReportLogoPng.bytesToPngDataUrl(rawWebp, "image/webp", ORGANIZATION_ID));
        assertEquals(8, webpImg.getWidth());
        assertEquals(4, webpImg.getHeight());

        final BufferedImage svgImg = decode(
                ReportLogoPng.bytesToPngDataUrl(rawSvg, "image/svg+xml; charset=utf-8", ORGANIZATION_ID));
        assertEquals(640, svgImg.getWidth());
    }

    @Test
    @DisplayName("Raw bytes that are oversized, unsafe SVG, unknown MIME or corrupt return null")
    void bytesToPngDataUrl_invalidOrOversized_returnsNull() throws IOException {
        // GIVEN
        final byte[] overSize = new byte[512 * 1024 + 1];
        final byte[] unsafeSvg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
        final byte[] eventHandlerSvg = "<svg onload='alert(1)' xmlns='http://www.w3.org/2000/svg'/>"
                .getBytes(StandardCharsets.UTF_8);
        final byte[] nonSvgXml = "<html><body>not svg</body></html>".getBytes(StandardCharsets.UTF_8);

        // WHEN / THEN
        assertNull(ReportLogoPng.bytesToPngDataUrl(null, "image/png", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(new byte[0], "image/png", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(overSize, "image/png", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(png(3000, 3000), "image/png", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(jpeg(3000, 3000), "image/jpeg", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(unsafeSvg, "image/svg+xml", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(eventHandlerSvg, "image/svg+xml", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(nonSvgXml, "image/svg+xml", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(png(4, 4), "text/html", ORGANIZATION_ID));
        assertNull(ReportLogoPng.bytesToPngDataUrl(new byte[] {1, 2, 3, 4}, "image/jpeg", ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Allows benign 'Online =' text nodes while rejecting UTF-16BOM scripts and data-URL event handlers")
    void svgSanitizer_benignTextAndUtf16AndDataUrlEvents_enforcedCleanly() throws IOException {
        // GIVEN
        String benignSvg = "<svg xmlns='http://www.w3.org/2000/svg' width='64' height='32'>"
                + "<text x='4' y='18'>Online = 10</text></svg>";
        String utf16Body = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>";
        byte[] bodyBytes = utf16Body.getBytes(StandardCharsets.UTF_16BE);
        byte[] withBom = new byte[2 + bodyBytes.length];
        withBom[0] = (byte) 0xFE;
        withBom[1] = (byte) 0xFF;
        System.arraycopy(bodyBytes, 0, withBom, 2, bodyBytes.length);
        String unsafeDataUrl = svgUrl("<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'/>");

        // WHEN
        String benignPng = ReportLogoPng.bytesToPngDataUrl(
                benignSvg.getBytes(StandardCharsets.UTF_8), "image/svg+xml", ORGANIZATION_ID);
        String utf16Rejected = ReportLogoPng.bytesToPngDataUrl(withBom, "image/svg+xml", ORGANIZATION_ID);
        String dataUrlRejected = ReportLogoPng.toPngDataUrl(unsafeDataUrl, ORGANIZATION_ID);

        // THEN
        assertNotNull(decode(benignPng));
        assertNull(utf16Rejected);
        assertNull(dataUrlRejected);
    }

    private static byte[] jpeg(final int width, final int height) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpeg", out);
        return out.toByteArray();
    }
}
