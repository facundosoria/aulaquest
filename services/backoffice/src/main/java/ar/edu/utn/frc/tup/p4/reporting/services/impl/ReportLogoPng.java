package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.batik.bridge.ExternalResourceSecurity;
import org.apache.batik.bridge.NoLoadScriptSecurity;
import org.apache.batik.bridge.ScriptSecurity;
import org.apache.batik.bridge.UserAgent;
import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.apache.batik.util.ParsedURL;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the organization logo into a PNG data URL, the only format the PDF
 * and the Excel draw. SYS-07 also allows SVG and WebP, which are redrawn here.
 * A logo that cannot be redrawn gives null, never a failure of the report.
 */
@Slf4j
final class ReportLogoPng {

    /** Side of the box an SVG is redrawn in, in pixels; the ratio is kept. */
    private static final float RASTER_BOX = 640f;

    /** Longest side of any raster that is decoded, in pixels. */
    private static final int MAX_SIDE = 2048;

    /** Most pixels of any raster that is decoded: 4 megapixels, 16 MB as ARGB. */
    private static final long MAX_PIXELS = 4_000_000L;

    /** Kind of image that needs no redrawing. */
    private static final String PNG_KIND = "png";

    /** Kind of image that is redrawn by Batik. */
    private static final String SVG_KIND = "svg+xml";

    /** Prefix of the PNG data URL. */
    private static final String PNG_PREFIX = "data:image/png;base64,";

    /** Logo formats, the same SYS-07 accepts (SystemSettingRules). */
    private static final Pattern LOGO_DATA_URL = Pattern.compile(
            "^data:image/(svg\\+xml|png|webp);base64,([A-Za-z0-9+/=]+)$");

    /** An image a SVG carries inside: its type and its base64 bytes. */
    private static final Pattern EMBEDDED_IMAGE = Pattern.compile(
            "^data:image/(png|jpeg|gif|webp);base64,(.*)$", Pattern.DOTALL);

    /** Group of the pattern that holds the image kind. */
    private static final int KIND_GROUP = 1;

    /** Group of the pattern that holds the base64 bytes. */
    private static final int BYTES_GROUP = 2;

    /** Maximum raw byte length accepted for downloaded logos (512 KB). */
    private static final int MAX_RAW_BYTES = 512 * 1024;

    /** MIME type for PNG images. */
    private static final String MIME_PNG = "image/png";

    /** MIME type for SVG vector images. */
    private static final String MIME_SVG = "image/svg+xml";

    /** Raster MIME types decoded with ImageIO and re-encoded as PNG. */
    private static final Set<String> RASTER_MIMES = Set.of(
            "image/jpeg", "image/jpg", "image/webp");

    private ReportLogoPng() {
        // Static pieces only: nothing to build.
    }

    /**
     * Converts raw downloaded image bytes into a normalized PNG data URL.
     *
     * @param bytes          raw image bytes from Tema 01, or null
     * @param contentType    HTTP Content-Type header value
     * @param organizationId organization id, for structured warnings
     * @return PNG data URL, or null when missing or unreadable
     */
    static String bytesToPngDataUrl(final byte[] bytes, final String contentType, final UUID organizationId) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_RAW_BYTES) {
            return null;
        }
        final String mime = normalizeMimeType(contentType);
        if (mime == null) {
            return null;
        }
        try {
            if (MIME_PNG.equals(mime)) {
                requireWithinBudget(bytes);
                return PNG_PREFIX + Base64.getEncoder().encodeToString(bytes);
            }
            if (MIME_SVG.equals(mime)) {
                if (!SvgLogoSanitizer.isSafeSvg(bytes)) {
                    log.warn("Rejected unsafe SVG logo bytes for organization {}", organizationId);
                    return null;
                }
                return PNG_PREFIX + Base64.getEncoder().encodeToString(fromSvg(bytes));
            }
            if (RASTER_MIMES.contains(mime)) {
                return PNG_PREFIX + Base64.getEncoder().encodeToString(fromRaster(bytes));
            }
            log.warn("Unsupported logo MIME type {} for organization {}", mime, organizationId);
            return null;
        } catch (IOException | TranscoderException | RuntimeException unreadable) {
            log.warn("The {} logo of organization {} could not be drawn as PNG: "
                    + "left out of the report ({})", mime, organizationId, unreadable.getMessage());
            return null;
        }
    }

    /**
     * The logo as a PNG.
     *
     * @param dataUrl logo as a base64 data URL, or null
     * @param organizationId organization the logo belongs to, for the log
     * @return a PNG data URL, or null when there is no logo or it is unreadable
     */
    static String toPngDataUrl(final String dataUrl, final UUID organizationId) {
        if (dataUrl == null) {
            return null;
        }
        final Matcher matcher = LOGO_DATA_URL.matcher(dataUrl);
        if (!matcher.matches()) {
            log.warn("The logo of organization {} is not an SVG, PNG or WebP data URL: "
                    + "left out of the report", organizationId);
            return null;
        }
        final String kind = matcher.group(KIND_GROUP);
        try {
            final byte[] bytes = Base64.getDecoder().decode(matcher.group(BYTES_GROUP));
            if (PNG_KIND.equals(kind)) {
                requireWithinBudget(bytes);
                return dataUrl;
            }
            if (SVG_KIND.equals(kind) && !SvgLogoSanitizer.isSafeSvg(bytes)) {
                log.warn("Rejected unsafe SVG logo data URL for organization {}", organizationId);
                return null;
            }
            final byte[] png = SVG_KIND.equals(kind) ? fromSvg(bytes) : fromRaster(bytes);
            return PNG_PREFIX + Base64.getEncoder().encodeToString(png);
        } catch (IOException | TranscoderException | RuntimeException unreadable) {
            log.warn("The {} logo of organization {} could not be drawn as PNG: "
                    + "left out of the report ({})", kind, organizationId, unreadable.getMessage());
            return null;
        }
    }

    private static String normalizeMimeType(final String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        final int semicolon = contentType.indexOf(';');
        final String rawMime = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        final String trimmed = rawMime.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }

    // A raster is decoded only after its header says it fits: a small, well
    // compressed file can declare an image too big to hold in memory. An image
    // whose header cannot be read is refused too.
    private static void requireWithinBudget(final byte[] bytes) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("No reader for the image");
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                final long width = reader.getWidth(0);
                final long height = reader.getHeight(0);
                if (width > MAX_SIDE || height > MAX_SIDE || width * height > MAX_PIXELS) {
                    throw new IOException("Image of " + width + " x " + height
                            + " pixels is over the limit");
                }
            } finally {
                reader.dispose();
            }
        }
    }

    // A raster (WebP or JPEG), read by ImageIO (WebP via TwelveMonkeys).
    private static byte[] fromRaster(final byte[] bytes) throws IOException {
        requireWithinBudget(bytes);
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null) {
            throw new IOException("No reader for the image");
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, PNG_KIND, out);
        return out.toByteArray();
    }

    // An SVG, redrawn 640 wide and at most 640 high, keeping its ratio.
    // It reads no files or URLs and runs no scripts; an image it carries
    // inside is decoded only when its size was checked first.
    private static byte[] fromSvg(final byte[] bytes) throws TranscoderException {
        final PNGTranscoder transcoder = new SandboxedPngTranscoder();
        transcoder.addTranscodingHint(PNGTranscoder.KEY_WIDTH, RASTER_BOX);
        transcoder.addTranscodingHint(PNGTranscoder.KEY_MAX_HEIGHT, RASTER_BOX);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        transcoder.transcode(new TranscoderInput(new ByteArrayInputStream(bytes)),
                new TranscoderOutput(out));
        return out.toByteArray();
    }

    /**
     * Lets Batik load an image the SVG carries inside only if it is a raster
     * (PNG, JPEG, GIF or WebP) in base64 whose size fits the budget. Anything
     * else, or anything that cannot be checked, is refused before Batik
     * decodes a single pixel of it.
     */
    private static final class EmbeddedImageSecurity implements ExternalResourceSecurity {

        /** The resource the SVG asks for. */
        private final ParsedURL requested;

        EmbeddedImageSecurity(final ParsedURL resource) {
            this.requested = resource;
        }

        @Override
        public void checkLoadExternalResource() {
            final Matcher matcher = EMBEDDED_IMAGE.matcher(String.valueOf(requested));
            if (!matcher.matches()) {
                throw new SecurityException("Only embedded PNG, JPEG, GIF or WebP images are allowed");
            }
            try {
                requireWithinBudget(Base64.getMimeDecoder().decode(matcher.group(BYTES_GROUP)));
            } catch (IOException | RuntimeException unverified) {
                throw new SecurityException("The embedded image is too large or cannot be checked",
                        unverified);
            }
        }
    }

    /**
     * Batik transcoder that only takes what the SVG carries inside, checked:
     * no files, no network and no scripts.
     */
    private static final class SandboxedPngTranscoder extends PNGTranscoder {

        @Override
        protected UserAgent createUserAgent() {
            return new SVGAbstractTranscoderUserAgent() {
                @Override
                public ExternalResourceSecurity getExternalResourceSecurity(
                        final ParsedURL resource, final ParsedURL document) {
                    return new EmbeddedImageSecurity(resource);
                }

                @Override
                public ScriptSecurity getScriptSecurity(final String type,
                        final ParsedURL script, final ParsedURL document) {
                    return new NoLoadScriptSecurity(type);
                }
            };
        }
    }
}
