package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Security contract of the shipped PowerShell template: where it is loaded from, which markers it
 * has, and that the rendered script only uses the official Git Credential Manager stdin store, an
 * isolated helper chain for the clone, no persistent environment variable, no file write and no HTTP
 * error body. The real Windows/GCM run is not exercised here: this Linux host has neither.
 */
class TeacherGitCloneScriptTemplateTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-21T12:00:00Z"), ZoneOffset.UTC);
    private static final Pattern MARKER = Pattern.compile("@@[A-Z0-9_]+@@");

    private static Set<String> markersOf(String text) {
        Set<String> markers = new TreeSet<>();
        Matcher matcher = MARKER.matcher(text);
        while (matcher.find()) {
            markers.add(matcher.group());
        }
        return markers;
    }

    private static String renderedScript() {
        return new TemplateTeacherGitCloneCommandFactory(CLOCK).render(new TeacherGitCloneCommandInput(
                BOOTSTRAP, EXCHANGE, CLONE, REPOSITORY_SLUG, EXPIRES));
    }

    @Test
    void theShippedTemplateLoadsFromTheClasspath() {
        String template = TemplateTeacherGitCloneCommandFactory.loadTemplate(
                TemplateTeacherGitCloneCommandFactory.TEMPLATE_RESOURCE);

        assertThat(template).startsWith("# TPI Practical Challenge - clone a challenge template")
                .endsWith("}\n");
    }

    @Test
    void aMissingTemplateFailsFastNamingTheResource() {
        assertThatThrownBy(() -> TemplateTeacherGitCloneCommandFactory.loadTemplate(
                "launch/does-not-exist.tpl"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Teacher Git clone script template not found on the classpath: "
                        + "launch/does-not-exist.tpl");
    }

    @Test
    void theTemplateFileIsCommittedWithLfOnly() throws Exception {
        try (InputStream in = TeacherGitCloneScriptTemplateTest.class.getClassLoader()
                .getResourceAsStream(TemplateTeacherGitCloneCommandFactory.TEMPLATE_RESOURCE)) {
            assertThat(in).isNotNull();
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).doesNotContain("\r");
        }
    }

    @Test
    void theTemplateUsesExactlyTheMarkersTheFactoryReplaces() {
        String template = TemplateTeacherGitCloneCommandFactory.loadTemplate(
                TemplateTeacherGitCloneCommandFactory.TEMPLATE_RESOURCE);

        assertThat(markersOf(template)).containsExactly(
                "@@BOOTSTRAP@@", "@@CLONED@@", "@@CLONE_FAILED@@", "@@CLONE_URL@@", "@@CONFIG_FAILED@@",
                "@@EXCHANGE_FAILED@@", "@@EXCHANGE_URL@@", "@@FOLDER@@", "@@NO_GCM@@", "@@NO_GIT@@",
                "@@STORE_FAILED@@", "@@TARGET_EXISTS@@");
        assertThat(markersOf(renderedScript())).isEmpty();
    }

    @Test
    void theCredentialIsStoredThroughTheOfficialGcmStoreOnStandardInput() {
        String script = renderedScript();

        assertThat(script).contains("& $git.Source credential-manager --version *> $null")
                .contains("$credential|& $git.Source credential-manager store *> $null")
                .contains("protocol=https")
                .contains("host=$hostName")
                .contains("path=$repoPath")
                .contains("username=teacher-git")
                .contains("password=$bearer");
        assertThat(script).doesNotContain("git credential approve", "Get-Command git-credential-manager");
        assertThat(script.indexOf("credential-manager --version"))
                .isLessThan(script.indexOf("$payload="));
    }

    @Test
    void theCloneRunsWithAnIsolatedHelperChainAndPathScopedCredentials() {
        assertThat(renderedScript())
                .contains("-c credential.helper= -c credential.helper=manager -c credential.useHttpPath=true clone")
                .contains("clone $cloneUrl $target");
    }

    @Test
    void afterTheCloneOnlySafeRepositoryConfigurationIsPersisted() {
        String script = renderedScript();

        assertThat(script).contains("[System.IO.File]::AppendAllText($configPath,$section")
                .contains("[credential]")
                .contains("helper =")
                .contains("helper = manager")
                .contains("useHttpPath = true")
                .contains("username = teacher-git")
                .doesNotContain("credential.password")
                .doesNotContain("& $gitCommand.Source -C $target config");
    }

    @Test
    void theRepositoryConfigurationIsAppendedWithoutEmptyNativeArguments() {
        String script = renderedScript();

        assertThat(script).contains("$configPath=Join-Path (Join-Path $target '.git') 'config'")
                .contains("(Resolve-Path -LiteralPath $configPath).Path")
                .contains("$configOk=$false")
                .contains("$configOk=$true")
                .contains("if ($configOk)");
        assertThat(script).doesNotContain("& $gitCommand.Source -C $target config");
    }

    @Test
    void theTemplateDeclaresItsSupportedPowerShellHosts() {
        assertThat(TemplateTeacherGitCloneCommandFactory.loadTemplate(
                TemplateTeacherGitCloneCommandFactory.TEMPLATE_RESOURCE))
                .contains("Supported: Windows PowerShell 5.1 and PowerShell 7");
    }

    @Test
    void theScriptWritesNoFileAndNoPersistentEnvironmentVariable() {
        String script = renderedScript();

        assertThat(script).doesNotContain("Out-File", "Set-Content", "Add-Content", "Export-Clixml",
                "Tee-Object", "Start-Transcript");
        assertThat(script).doesNotMatch("(?m)^\\s*\\$env:\\w+\\s*=");
    }

    @Test
    void anHttpFailureNeverEmitsTheResponseOrErrorBody() {
        String script = renderedScript();

        assertThat(script).doesNotContain("$_.Exception", "ErrorDetails", "Exception.Response",
                "Write-Error", "ConvertTo-Json $answer");
        assertThat(script).contains("Exchange failed.");
    }

    @Test
    void theBearerIsNeverWrittenToTheOutput() {
        assertThat(renderedScript())
                .doesNotMatch("(?i)(Write-Host|Write-Output|Say|Out-File|Set-Content|Add-Content)"
                        + "[^;}]*\\$bearer");
    }

    @Test
    void inheritedScriptTracingIsDisabledBeforeTheBearerIsHandled() {
        String script = renderedScript();

        assertThat(script).contains("Set-PSDebug -Off", "Set-StrictMode -Off");
        assertThat(script.indexOf("Set-PSDebug -Off")).isLessThan(script.indexOf("$bootstrap="));
    }

    @Test
    void gitTraceVariablesAreDiscoveredUnsetAndRestoredAfterwards() {
        String script = renderedScript();

        assertThat(script).contains("'^(GIT_TRACE|GIT_CURL_VERBOSE|GCM_TRACE|GCM_DEBUG|GIT_CONFIG_(COUNT|KEY_|VALUE_))'")
                .contains("Get-ChildItem Env:", "Where-Object", "ForEach-Object")
                .contains("$saved[$_.Name]=$_.Value")
                .contains("foreach ($k in @($saved.Keys)) { Remove-Item -LiteralPath "
                        + "('Env:'+$k) -ErrorAction SilentlyContinue }")
                .contains("SetEnvironmentVariable('GIT_TERMINAL_PROMPT','0','Process')")
                .contains("SetEnvironmentVariable('GCM_INTERACTIVE','never','Process')")
                .contains("if ($null -eq $saved[$k]) { Remove-Item -LiteralPath ('Env:'+$k) -ErrorAction SilentlyContinue } else { [Environment]::SetEnvironmentVariable($k,$saved[$k],'Process') }");
        Pattern traceNames = Pattern.compile("^(GIT_TRACE|GIT_CURL_VERBOSE|GCM_TRACE|GCM_DEBUG)");
        for (String name : new String[] {
            "GIT_TRACE", "GIT_TRACE_CURL", "GIT_TRACE_CURL_NO_DATA", "GIT_TRACE_PACKET",
            "GIT_TRACE_PERFORMANCE", "GIT_TRACE_SETUP", "GIT_TRACE2", "GIT_TRACE2_EVENT",
            "GIT_TRACE2_PERF", "GIT_TRACE2_BRIEF", "GIT_CURL_VERBOSE", "GCM_TRACE",
            "GCM_TRACE_SECRETS", "GCM_DEBUG"}) {
            assertThat(traceNames.matcher(name).find()).as(name).isTrue();
        }
    }

    @Test
    void theCredentialPathIsSentWithoutALeadingSlashAndWithTheAuthority() {
        String script = renderedScript();

        assertThat(script).contains("([Uri]$cloneUrl).Authority")
                .contains("([Uri]$cloneUrl).AbsolutePath.TrimStart(");
    }

    @Test
    void theExchangeAnswerIsValidatedBeforeItReachesTheCredentialOrTheFilesystem() {
        String script = renderedScript();

        assertThat(script).contains("$bearer -notmatch '^[A-Za-z0-9_-]{32,}$'")
                .contains("'/challenges/'+$answer.challenge_id+'/'")
                .contains("$clonePath.ToLowerInvariant().Contains($challengeSegment.ToLowerInvariant())");
    }

    @Test
    void theTargetIsTheStandardRepositoryFolderAndIsCheckedBeforeTheExchange() {
        String script = renderedScript();

        assertThat(script).contains("$target='" + REPOSITORY_SLUG + "'")
                .contains("if (Test-Path -LiteralPath $target)")
                .doesNotContain("$target='challenge-'", "challenge-" + CHALLENGE_ID);
        assertThat(script.indexOf("Test-Path -LiteralPath $target"))
                .isLessThan(script.indexOf("$payload="));
    }

    @Test
    void theExchangeUsesTheNativeIrmAliasWithFullParameterNames() {
        String script = renderedScript();

        assertThat(script).contains("irm -Method Post -Uri $exchangeUrl -ContentType 'application/json'")
                .doesNotContain("Invoke-RestMethod");
    }

    @Test
    void theCredentialIsClearedFromMemoryInTheFinallyBlockWithoutForcingACollection() {
        String script = renderedScript();

        assertThat(script).contains("$bearer=$null")
                .doesNotContain("[System.GC]::Collect()");
    }
}
