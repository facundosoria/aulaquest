package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * One-use bootstrap and the command the professor runs on their PC. The
 * response is never cached: it carries the one-use proof.
 *
 * @param bootstrapCode clear one-use bootstrap
 * @param cloneUrl canonical teacher Git clone URL of the challenge
 * @param exchangeUrl absolute URL of the bootstrap exchange
 * @param expiresAt instant the bootstrap stops being valid
 * @param command the single PowerShell command to run
 * @param bashCommand the single POSIX shell command to run
 * @param shortCommand the PowerShell command that downloads and runs the script
 * @param shortBashCommand the POSIX shell command that downloads and runs the script
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitBootstrapResponse(
        @JsonProperty("bootstrap_code") String bootstrapCode,
        @JsonProperty("clone_url") String cloneUrl,
        @JsonProperty("exchange_url") String exchangeUrl,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("command") String command,
        @JsonProperty("bash_command") String bashCommand,
        @JsonProperty("short_command") String shortCommand,
        @JsonProperty("short_bash_command") String shortBashCommand) {

    /**
     * Redacts the show-once bootstrap and the command that embeds it so an
     * accidental log never leaks either.
     * @return the safe textual form
     */
    @Override
    public String toString() {
        return "TeacherGitBootstrapResponse[bootstrapCode=REDACTED, cloneUrl=" + cloneUrl + ", exchangeUrl="
                + exchangeUrl + ", expiresAt=" + expiresAt + ", command=REDACTED, bashCommand=REDACTED, "
                + "shortCommand=REDACTED, shortBashCommand=REDACTED]";
    }
}
