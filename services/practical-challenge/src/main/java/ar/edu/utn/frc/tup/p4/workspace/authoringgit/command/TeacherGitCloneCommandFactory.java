package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

/**
 * Builds the single PowerShell command a teacher pastes on their own PC to clone the template of
 * one of their challenges.
 *
 * <p>The command embeds the full script as a readable single line: no encoding, no
 * {@code Invoke-Expression} and no downloaded code. The script exchanges the one-use bootstrap over
 * TLS, receives the reusable device credential only in the exchange response, stores it through the
 * official Git Credential Manager {@code store} command on standard input and clones the clean URL.
 * The reusable credential is never a part of the command, the URL, the repository configuration,
 * the output, the logs or the environment.
 *
 * <p>Implementations validate every input before rendering and fail closed: a malformed or
 * mismatched URL, an unusable bootstrap or an expired window never produces a command.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TeacherGitCloneCommandFactory {

    /**
     * Builds the readable one-line PowerShell command for the teacher.
     *
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return a single-line, unencoded PowerShell command that never carries the reusable credential
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    String build(TeacherGitCloneCommandInput input);

    /**
     * Builds the equivalent one-line Bash command for a teacher on Linux or macOS.
     *
     * <p>The PowerShell and Bash renderers share the same validated input and the same secret
     * invariants: the one-use bootstrap is the only secret in the command and the reusable
     * credential is only obtained at run time.
     *
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return a single-line Bash command that never carries the reusable credential
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    String buildBash(TeacherGitCloneCommandInput input);

    /**
     * Builds the short PowerShell command that downloads the canonical public script and runs it.
     *
     * <p>The script URL is the configured public route without a query; this factory appends the
     * same one-use bootstrap the full command embeds, so both forms share one bootstrap and expiry.
     * The reusable credential does not exist yet and never appears in the short command.
     *
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @param scriptUrl the exact public clone script URL, without a query
     * @return {@code irm 'SCRIPT_URL?bootstrap_code=BOOTSTRAP_CODE' | iex}
     * @throws IllegalArgumentException when an input or the script URL cannot be used safely
     */
    String buildShort(TeacherGitCloneCommandInput input, String scriptUrl);

    /**
     * Builds the short Bash command that downloads the canonical public script and runs it.
     *
     * <p>The script URL is the configured public route without a query; this factory appends the
     * same one-use bootstrap the full command embeds, so both forms share one bootstrap and expiry.
     *
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @param scriptUrl the exact public clone script URL, without a query
     * @return {@code curl -fsS 'SCRIPT_URL?bootstrap_code=BOOTSTRAP_CODE' | bash}
     * @throws IllegalArgumentException when an input or the script URL cannot be used safely
     */
    String buildShortBash(TeacherGitCloneCommandInput input, String scriptUrl);

    /**
     * Builds the self-contained Bash script served by the public download route.
     *
     * <p>It is the same shipped Bash template as {@link #buildBash(TeacherGitCloneCommandInput)},
     * with its six positional arguments set by the script itself, so piping it to {@code bash}
     * behaves exactly like the full command and caller arguments cannot replace them.
     *
     * @param input the bootstrap, the exchange endpoint, the clean clone URL and its expiry
     * @return the downloadable Bash script
     * @throws IllegalArgumentException when an input cannot be used safely
     */
    String buildBashScript(TeacherGitCloneCommandInput input);
}
