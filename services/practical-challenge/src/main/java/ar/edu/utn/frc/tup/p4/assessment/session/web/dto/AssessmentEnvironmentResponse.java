package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Practical environment of the platform: the desktop app (the IDE) a student runs in Docker.
 *
 * <p>There is ONE image for every practical challenge, whatever its type or language: it is the
 * global {@code app.assessment.desktop.image-ref}, the same value the pairing-codes answer carries
 * as {@code desktop_image_ref}. The web reads it before any attempt exists, so a course can offer
 * the {@code docker pull} from its header.
 *
 * @param imageRef pinned image of the desktop app (repository at digest, or a bare
 *        {@code sha256:} local image id in demos); {@code null} while the team has not published
 *        it, which the web reads as "not available yet"
 * @param requirements hardware and software the install script checks, always present
 * @param installCommands one-line installers in the requested language; {@code null} while no public
 *        base URL is configured or while the image is a local id
 * @param openCommands one-line commands that start the app without a pairing code, under the same
 *        conditions as {@code installCommands}; {@code null} when they are not offered
 * @param toolchains readiness of the three toolchains the platform runs, always present
 */
@Schema(description = "Practical environment shared by every practical challenge")
@SuppressWarnings("PMD.CommentSize")
public record AssessmentEnvironmentResponse(
        @JsonProperty("image_ref")
        @Schema(example = "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5")
        String imageRef,
        @JsonProperty("requirements")
        Requirements requirements,
        @JsonProperty("install_commands")
        InstallCommands installCommands,
        @JsonProperty("open_commands")
        OpenCommands openCommands,
        @JsonProperty("toolchains")
        Toolchains toolchains) {

    /**
     * Hardware and software the install script checks before downloading the image.
     *
     * @param minimum values below which the script stops with an {@code APP-Exx} code
     * @param recommended values below which the script only warns
     * @param dockerVersion minimum Docker server version
     * @param windowsBuild minimum Windows 10 build
     */
    public record Requirements(
            @JsonProperty("minimum") Machine minimum,
            @JsonProperty("recommended") Machine recommended,
            @JsonProperty("docker_version") String dockerVersion,
            @JsonProperty("windows_build") int windowsBuild) {
    }

    /**
     * One row of the minimum or recommended requirements.
     *
     * @param ramGb RAM in GB
     * @param diskGb free disk space in GB
     * @param cpuCores logical processor cores
     */
    public record Machine(
            @JsonProperty("ram_gb") int ramGb,
            @JsonProperty("disk_gb") int diskGb,
            @JsonProperty("cpu_cores") int cpuCores) {
    }

    /**
     * One-line commands that install the IDE image, in the requested language.
     *
     * @param windows PowerShell one-liner for Windows
     * @param linux shell one-liner for Linux
     */
    public record InstallCommands(
            @JsonProperty("windows") String windows,
            @JsonProperty("linux") String linux) {
    }

    /**
     * One-line commands that start the app without a pairing code, for a student who already has the image.
     *
     * @param windows PowerShell one-liner for Windows
     * @param linux shell one-liner for Linux
     */
    public record OpenCommands(
            @JsonProperty("windows") String windows,
            @JsonProperty("linux") String linux) {
    }

    /**
     * Readiness of the toolchains the platform runs in its containers: Java, Node (JavaScript) and C#.
     *
     * @param java the Java toolchain
     * @param node the Node (JavaScript) toolchain
     * @param csharp the C# toolchain
     */
    public record Toolchains(
            @JsonProperty("java") Toolchain java,
            @JsonProperty("node") Toolchain node,
            @JsonProperty("csharp") Toolchain csharp) {
    }

    /**
     * One toolchain: either ready, with the pinned image it runs, or not configured, naming the setting
     * that is missing or unusable. The value of an unusable setting is never reported.
     *
     * @param status {@code ready} or {@code not-configured}
     * @param imageRef the pinned image; present only when ready
     * @param missingProperty the setting to fix; present only when not configured
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Toolchain(
            @JsonProperty("status") String status,
            @JsonProperty("image_ref") String imageRef,
            @JsonProperty("missing_property") String missingProperty) {

        /** Status of a toolchain with a usable pinned image. */
        public static final String READY = "ready";

        /** Status of a toolchain whose image setting is absent or unusable. */
        public static final String NOT_CONFIGURED = "not-configured";

        /**
         * A toolchain that can run.
         * @param imageRef the pinned image
         * @return the ready toolchain
         */
        public static Toolchain ready(String imageRef) {
            return new Toolchain(READY, imageRef, null);
        }

        /**
         * A toolchain that cannot run until the setting is fixed.
         * @param missingProperty the setting that is absent or unusable
         * @return the not-configured toolchain
         */
        public static Toolchain notConfigured(String missingProperty) {
            return new Toolchain(NOT_CONFIGURED, null, missingProperty);
        }
    }
}
