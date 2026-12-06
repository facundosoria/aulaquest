package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.regex.Pattern;

/**
 * Hardware and software the public install script checks before downloading the IDE image, on Windows
 * and Linux. Below a minimum the script stops with an {@code APP-Exx} code; below a recommended value
 * it only warns. The public environment answer carries the same values, so the web shows exactly what
 * the script enforces.
 *
 * <p>Every value is validated at startup: the script builds its checks from these numbers, so a value
 * that cannot be printed as a plain integer never reaches a student's shell.
 *
 * @param minRamGb minimum RAM in GB
 * @param minDiskGb minimum free disk space in GB
 * @param minCpuCores minimum logical processor cores
 * @param recommendedRamGb recommended RAM in GB
 * @param recommendedDiskGb recommended free disk space in GB
 * @param recommendedCpuCores recommended logical processor cores
 * @param minDockerVersion minimum Docker server version, written as major dot minor
 * @param minWindowsBuild minimum Windows 10 build
 */
@ConfigurationProperties(prefix = "app.assessment.desktop.requirements")
@SuppressWarnings("PMD.CommentSize")
public record DesktopRequirementsProperties(
        @DefaultValue("8") int minRamGb,
        @DefaultValue("4") int minDiskGb,
        @DefaultValue("2") int minCpuCores,
        @DefaultValue("16") int recommendedRamGb,
        @DefaultValue("15") int recommendedDiskGb,
        @DefaultValue("4") int recommendedCpuCores,
        @DefaultValue("24.0") String minDockerVersion,
        @DefaultValue("19044") int minWindowsBuild) {

    /** A Docker version as {@code <major>.<minor>}, at most three digits each. */
    private static final Pattern DOCKER_VERSION = Pattern.compile("^\\d{1,3}\\.\\d{1,3}$");

    /** Smallest accepted Windows build. */
    private static final int MIN_WINDOWS_BUILD = 10000;

    /** Largest accepted Windows build. */
    private static final int MAX_WINDOWS_BUILD = 99999;

    /** Separator between the major and the minor Docker version. */
    private static final String VERSION_SEPARATOR = ".";

    /** Validates the settings at startup. */
    @ConstructorBinding
    @SuppressWarnings("PMD.UnusedAssignment")
    public DesktopRequirementsProperties {
        if (minRamGb < 1 || minDiskGb < 1 || minCpuCores < 1) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.requirements minimums must be at least 1");
        }
        if (recommendedRamGb < minRamGb || recommendedDiskGb < minDiskGb
                || recommendedCpuCores < minCpuCores) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.requirements recommended values must be at least the minimums");
        }
        minDockerVersion = minDockerVersion == null ? "" : minDockerVersion.trim();
        if (!DOCKER_VERSION.matcher(minDockerVersion).matches()) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.requirements.min-docker-version must be <major>.<minor>");
        }
        if (minWindowsBuild < MIN_WINDOWS_BUILD || minWindowsBuild > MAX_WINDOWS_BUILD) {
            throw new IllegalArgumentException(
                    "app.assessment.desktop.requirements.min-windows-build must be a five-digit build");
        }
    }

    /**
     * Gives the major part of the minimum Docker version.
     * @return the major version as an integer
     */
    public int dockerMajor() {
        return Integer.parseInt(minDockerVersion.substring(0, minDockerVersion.indexOf(VERSION_SEPARATOR)));
    }

    /**
     * Gives the minor part of the minimum Docker version.
     * @return the minor version as an integer
     */
    public int dockerMinor() {
        return Integer.parseInt(minDockerVersion.substring(minDockerVersion.indexOf(VERSION_SEPARATOR) + 1));
    }
}
