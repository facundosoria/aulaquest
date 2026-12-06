package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * The toolchain stack delivered to the desktop app (CON-400) while the real source of the
 * stack (T02) does not exist yet: one toolchain per selected language, taken from
 * configuration. The values are read as they are written and checked when the stack is
 * requested, not at startup, so a missing or invalid value makes the exchange answer 503
 * instead of stopping the whole service.
 *
 * <p>There is deliberately no default for {@code alias} and {@code image}: the image must
 * be pinned by a real digest, and a made-up one would be delivered to students as if it
 * were an announced image.
 *
 * @param toolchainAlias alias of the toolchain, for example {@code maven}
 * @param image image reference pinned by digest, a name followed by sha256 and 64 hex digits
 * @param workdir working directory inside the toolchain container
 * @param kinds kinds of run the toolchain serves; any of {@code BUILD}, {@code RUN}, {@code TEST}
 * @param limits resource limits of the toolchain
 * @param network network egress policy
 * @param services challenge services delivered alongside the toolchain
 */
@ConfigurationProperties(prefix = "app.assessment.stack")
@SuppressWarnings("PMD.CommentSize")
public record StackProperties(String toolchainAlias, String image,
        @DefaultValue("/workspace") String workdir,
        @DefaultValue({"BUILD", "RUN", "TEST"}) List<String> kinds,
        @DefaultValue Limits limits, @DefaultValue Network network,
        @DefaultValue List<java.util.Map<String, Object>> services) {

    /**
     * Resource limits of the toolchain.
     *
     * @param cpus CPUs
     * @param memoryMb memory, in MB; null when it is not configured, and then the adapter applies the default of
     *        the toolchain alias
     * @param timeoutSec time limit of one run, in seconds
     * @param pids most processes
     */
    public record Limits(@DefaultValue("2") int cpus, Integer memoryMb,
            @DefaultValue("600") int timeoutSec, @DefaultValue("512") int pids) {
    }

    /**
     * Network egress policy.
     *
     * @param egress {@code ALLOWLIST} or {@code NONE}
     * @param hosts hosts the challenge adds to the platform baseline allowlist
     */
    public record Network(@DefaultValue("ALLOWLIST") String egress, @DefaultValue List<String> hosts) {
    }
}
