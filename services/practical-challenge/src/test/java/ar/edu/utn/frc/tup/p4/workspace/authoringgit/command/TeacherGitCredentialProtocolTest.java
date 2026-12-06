package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the exact credential protocol syntax the script must produce, using the real Git client and
 * a disposable recording helper. The helper is a shell script in a temporary directory: it records
 * the request and answers with a probe value, so no real credential or Windows/GCM install is used.
 *
 * <p>Git sends {@code path} without its leading slash and {@code host} as the authority
 * ({@code host[:port]}), which is why the script derives them with {@code Authority} and
 * {@code AbsolutePath.TrimStart('/')}.
 */
class TeacherGitCredentialProtocolTest {

    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String BASE = "https://gateway.example.edu:8443/api/practical-challenge";
    private static final String EXCHANGE = BASE + "/git-local/bootstrap/exchange";
    private static final String CLONE = BASE + "/challenges/" + CHALLENGE_ID
            + "/git-local/repository.git";
    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-21T12:00:00Z"), ZoneOffset.UTC);
    private static final String USERNAME = "teacher-git";

    @Test
    void gitAsksForThePathWithoutALeadingSlashAndWithTheAuthority(@TempDir Path dir) throws Exception {
        Path git = findGit();
        Assumptions.assumeTrue(git != null, "git is not available");
        Path record = dir.resolve("request.txt");
        Path helper = dir.resolve("record-helper.sh");
        Files.writeString(helper, "#!/bin/sh\ncat > \"$RECORD_FILE\"\necho username=probe\necho password=probe\n",
                StandardCharsets.UTF_8);
        assertThat(helper.toFile().setExecutable(true)).isTrue();
        Path home = Files.createDirectories(dir.resolve("home"));
        Path config = Files.createDirectories(dir.resolve("config"));
        Path out = dir.resolve("out.txt");
        Path err = dir.resolve("err.txt");

        ProcessBuilder builder = new ProcessBuilder(List.of(
                git.toString(),
                "-c", "credential.helper=",
                "-c", "credential.helper=!" + helper,
                "-c", "credential.useHttpPath=true",
                "credential", "fill"));
        builder.directory(dir.toFile());
        Map<String, String> environment = builder.environment();
        environment.put("HOME", home.toString());
        environment.put("XDG_CONFIG_HOME", config.toString());
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("RECORD_FILE", record.toString());
        environment.put("GIT_TERMINAL_PROMPT", "0");
        environment.remove("GIT_DIR");
        environment.remove("GIT_WORK_TREE");
        environment.remove("GIT_COMMON_DIR");
        builder.redirectOutput(out.toFile()).redirectError(err.toFile());

        Process process = builder.start();
        try (var stdin = process.getOutputStream()) {
            stdin.write(("url=" + CLONE + "\nusername=" + USERNAME + "\n\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("git credential fill finished").isTrue();
        assertThat(process.exitValue()).as(Files.readString(err, StandardCharsets.UTF_8)).isZero();

        String request = Files.readString(record, StandardCharsets.UTF_8);
        assertThat(request).contains("protocol=https")
                .contains("host=gateway.example.edu:8443")
                .contains("path=api/practical-challenge/challenges/" + CHALLENGE_ID
                        + "/git-local/repository.git")
                .contains("username=" + USERNAME);
        assertThat(request).doesNotContain("path=/api/");
    }

    @Test
    void theRepositoryConfigSectionTheScriptAppendsIsValidGitConfig(@TempDir Path dir) throws Exception {
        Path git = findGit();
        Assumptions.assumeTrue(git != null, "git is not available");
        String script = new TemplateTeacherGitCloneCommandFactory(CLOCK).render(
                new TeacherGitCloneCommandInput(BOOTSTRAP, EXCHANGE, CLONE, REPOSITORY_SLUG, EXPIRES));
        int start = script.indexOf("$section=\"") + "$section=\"".length();
        int end = script.indexOf('"', start);
        assertThat(start).isGreaterThan("$section=\"".length() - 1);
        assertThat(end).isGreaterThan(start);
        String literal = script.substring(start, end);
        String section = literal.replace("`n", "\n").replace("`t", "\t");

        Path repo = Files.createDirectories(dir.resolve("repo"));
        assertThat(runGit(git, repo, "init", "-q").exit()).isZero();
        Files.writeString(repo.resolve(".git").resolve("config"), section, StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);

        GitResult helpers = runGit(git, repo, "config", "--get-all", "credential.helper");
        assertThat(helpers.exit()).isZero();
        assertThat(helpers.output().lines().toList()).containsExactly("", "manager");
        assertThat(runGit(git, repo, "config", "--get", "credential.useHttpPath").output().trim())
                .isEqualTo("true");
        assertThat(runGit(git, repo, "config", "--get", "credential.username").output().trim())
                .isEqualTo(USERNAME);
    }

    private record GitResult(int exit, String output) {
    }

    private static GitResult runGit(Path git, Path repo, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(git.toString());
        command.add("-C");
        command.add(repo.toString());
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return new GitResult(process.exitValue(), output);
    }

    private static Path findGit() {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String directory : path.split(java.io.File.pathSeparator)) {
            try {
                Path candidate = Path.of(directory.replace("\"", ""), "git");
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            } catch (RuntimeException invalidPath) {
                // A malformed PATH entry is ignored.
            }
        }
        return null;
    }
}
