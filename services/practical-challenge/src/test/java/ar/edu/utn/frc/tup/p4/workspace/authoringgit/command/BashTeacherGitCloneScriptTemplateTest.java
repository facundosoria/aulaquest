package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Security contract of the shipped Bash template: one compact readable line, single-quote safe for
 * the outer {@code bash -c} wrapper, a bootstrap exchange whose response must end in the exact HTTP
 * status, a token stored through Git Credential Manager on standard input and every trace or inherited
 * secret variable kept away from the child processes.
 */
class BashTeacherGitCloneScriptTemplateTest {

    private static String template() {
        return BashTeacherGitCloneCommandRenderer.loadTemplate(
                BashTeacherGitCloneCommandRenderer.TEMPLATE_RESOURCE).strip();
    }

    @Test
    void isOneCompactLineWithoutCommentsOrMarkers() {
        assertThat(template()).startsWith("set +x;")
                .doesNotContain("\n", "\r", "@@", "; #")
                .doesNotStartWith("#")
                .endsWith("builtin unset response token credential payload bearer password");
    }

    @Test
    void isSafeToWrapInTheOuterSingleQuotedBashCommand() {
        assertThat(template()).doesNotContain("'");
    }

    @Test
    void turnsTracingOffBeforeReadingAnyValue() {
        String script = template();

        assertThat(script).contains("set +x; set -o pipefail");
        assertThat(script.indexOf("set +x")).isLessThan(script.indexOf("exchange_url=$1"));
        assertThat(script.indexOf("set +x")).isLessThan(script.indexOf("bootstrap=$5"));
    }

    @Test
    void clearsInheritedSecretNamesBeforeAssigningThem() {
        assertThat(template()).contains(
                "builtin unset response token credential payload bearer password exchange_url clone_url "
                        + "host repo_path bootstrap challenge_id folder username target");
    }

    @Test
    void neutralisesInheritedGitAndGcmTraceSwitches() {
        String script = template();

        assertThat(script).contains(
                "for name in ${!GIT_TRACE@} GIT_CURL_VERBOSE ${!GCM_TRACE@} GCM_DEBUG GIT_CONFIG_COUNT; "
                        + "do builtin unset \"$name\"; done")
                .doesNotContain("GIT_TRACE_CURL_NO_DATA", "GIT_TRACE2_EVENT", "GCM_TRACE_SECRETS")
                .contains("GIT_TERMINAL_PROMPT=0", "GCM_INTERACTIVE=never")
                .contains("GIT_CONFIG_NOSYSTEM=1", "GIT_CONFIG_GLOBAL=/dev/null");
    }

    @Test
    void exchangesTheBootstrapForATokenOnlyWithAnExplicitTextAccept() {
        String script = template();

        assertThat(script).contains("response=$(builtin command curl -q -f -s", "Accept: text/plain",
                "Content-Type: application/json", "--data-raw \"$payload\"",
                "\\\"bootstrap_code\\\":\\\"$bootstrap\\\"", "\\\"challenge_id\\\":\\\"$challenge_id\\\"",
                "--proto \"=https\"", "--proto-redir \"=https\"", "--tlsv1.2",
                "--connect-timeout 10", "--max-time 30", "--globoff")
                .doesNotContain(" -L ", "--location", "follow", "jq", "python", "base64", "eval ");
    }

    @Test
    void requiresTheExactStatusSuffixWithoutReadOrStatusLines() {
        assertThat(template()).contains("--write-out \"%{http_code}\"",
                "[[ ${response: -3} == 200 ]]", "token=${response%???}")
                .doesNotContain("builtin read", "TPI_HTTP", "builtin read -r status");
    }

    @Test
    void rejectsAnEmptyOrNonUrlSafeTokenBeforeStoringIt() {
        assertThat(template()).contains("[[ -n \"$token\" && ${#token} -ge 32 ]]",
                "case $token in", "\"\"|*[!A-Za-z0-9_-]*) fail");
    }

    @Test
    void storesTheTokenThroughTheOfficialGcmStoreOnStandardInput() {
        String script = template();

        assertThat(script).contains(
                "builtin printf \"protocol=https\\nhost=%s\\npath=%s\\nusername=%s\\npassword=%s\\n\\n\"",
                "git \"credential-$1\" $helper_opts store >/dev/null 2>&1")
                .doesNotContain("git credential approve", "credential.password", "store --file");
    }

    @Test
    void derivesTheGcmHostAndPathFromTheArgumentsWithoutRevalidatingFactoryInputs() {
        assertThat(template()).contains("host=$3", "repo_path=$4", "challenge_id=$6", "folder=$7",
                "username=\"teacher-git\"")
                .doesNotContain("case $bootstrap", "case $challenge_id",
                        "[[ \"$clone_url\" ==", "*/challenges/\"$challenge_id\"/git-local/repository.git");
    }

    @Test
    void keepsTheErrorsShortAndActionable() {
        assertThat(template()).contains("Git is required.", "curl is required.",
                "Git Credential Manager is required.", "Exchange failed. Request a new command.",
                "Clone failed.", "The target folder already exists.");
    }

    @Test
    void clonesWithAnIsolatedHelperChainAndPersistsOnlySafeSettings() {
        String script = template();

        assertThat(script).contains("-c credential.helper= -c credential.helper=\"$helper${helper_opts:+ $helper_opts}\"",
                "-c credential.useHttpPath=true", "-c credential.username=\"$username\"",
                "clone \"$clone_url\" \"$target\"",
                "config --local --add credential.helper \"\"",
                "config --local --add credential.helper \"$helper${helper_opts:+ $helper_opts}\"",
                "config --local credential.useHttpPath true",
                "config --local credential.username \"$username\"");
    }

    @Test
    void fallsBackToTheBundledCredentialCacheOnlyOutsideMacOsWhenGcmIsMissing() {
        String script = template();

        assertThat(script).contains(
                "elif [[ $(builtin command uname -s) != Darwin ]] && builtin command git credential-cache exit "
                        + ">/dev/null 2>&1; then helper=cache; helper_opts=\"--timeout=28800\"",
                "git \"credential-$1\" $helper_opts store")
                .doesNotContain("credential-store", "store --file", "extraHeader");
        assertThat(script.indexOf("git credential-manager --version"))
                .isLessThan(script.indexOf("helper=cache"));
        assertThat(script.indexOf("helper=cache")).isLessThan(script.indexOf("payload="));
    }

    @Test
    void neverPrintsTheTokenOrTheBootstrapAndHasNoExpiryDecorativeOutput() {
        String script = template();

        assertThat(script).doesNotContain("say ", "expires_at", "This one-use command expires",
                "> \"$target", "Out-File", "Set-Content", "Add-Content", "tee ", ">>")
                .doesNotMatch("(?m)^\\s*fail.*\\$token")
                .doesNotMatch("(?m)^\\s*fail.*\\$bootstrap");
    }

    @Test
    void checksTheStandardFolderTargetBeforeConsumingTheOneUseBootstrap() {
        String script = template();

        assertThat(script.indexOf("if [[ -e \"$target\" ]]"))
                .isLessThan(script.indexOf("payload="));
        assertThat(script).contains("target=\"$folder\"")
                .doesNotContain("target=\"challenge-$challenge_id\"", "challenge-");
    }
}
