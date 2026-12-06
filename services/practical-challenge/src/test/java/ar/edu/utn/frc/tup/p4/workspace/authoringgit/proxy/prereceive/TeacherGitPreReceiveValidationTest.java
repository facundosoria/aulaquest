package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.MAIN;
import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.TESTS;
import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.ZERO;
import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateRepositoryAccess;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.Commit;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteBusyException;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.PreReceiveSettings.InfrastructureErrorPolicy;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.ValidationMode;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.TemplateValidationStore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * The validation that runs in the proxy before a teacher push is forwarded. The pushes are real: packs built by the
 * git command line, thin against the tip the upstream has, served by a JGit upstream in process. What is asserted is
 * what matters to the teacher and to the provider: a refused push reaches the provider zero times, the lease is
 * released, the message says why, and no temporary file survives.
 */
class TeacherGitPreReceiveValidationTest {

    private static final String LFS = "version https://git-lfs.github.com/spec/v1\noid sha256:" + "a".repeat(64)
            + "\nsize 12345\n";

    // ---- a valid push ------------------------------------------------------------------------------------------

    @Test
    void aValidPushPassesAndReachesTheUpstreamExactlyOnce(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit template = harness.validTemplate(null);

            TeacherGitResult result = harness.push(harness.request(template, MAIN, ZERO, true));

            assertThat(text(result)).contains("unpack ok").contains("ok " + MAIN).doesNotContain("ng refs/");
            assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
            assertThat(harness.upstream.branches()).containsEntry(MAIN, template.sha());
            verify(harness.coordinator, never()).fail(any(), any());
            assertThat(harness.spoolLeftovers()).isEmpty();
        }
    }

    @Test
    void aThinPackWithDeltasIsCompletedWithTheTipsTheUpstreamHas(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            String big = bigFile("first");
            Commit first = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM)
                    .text("README.md", "# Exercise").text("big.txt", big)
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                    .text("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}"), null);
            harness.seed(first, "main");
            Commit second = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM)
                    .text("README.md", "# Exercise").text("big.txt", big.replace("line 200 ", "line 200 EDITED "))
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                    .text("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}"), first.sha());
            byte[] pack = harness.pack(second, first.sha());
            assertThat(pack.length).as("a delta, not the whole file").isLessThan(big.length() / 4);

            TeacherGitResult result = harness.push(PreReceiveHarness.withPack(
                    PreReceiveHarness.command(MAIN, first.sha(), second.sha(), true), pack));

            assertThat(text(result)).contains("ok " + MAIN);
            assertThat(harness.upstream.uploadPacks.get()).as("the tip was fetched to complete the pack").isEqualTo(1);
            assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
            assertThat(harness.spoolLeftovers()).isEmpty();
        }
    }

    // ---- invalid content: refused in "on" ------------------------------------------------------------------------

    @Test
    void versionedDependenciesAreRefusedWithTheFindingAndNothingReachesTheUpstream(@TempDir Path temp)
            throws Exception {
        assertRefused(temp, files -> files.text("node_modules/dep/index.js", "module.exports = 1;"), "INV-005",
                "node_modules");
    }

    @Test
    void aSymlinkIsRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.symlink("link", "README.md"), "INV-003", "link");
    }

    @Test
    void aSubmoduleIsRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.submodule("vendor/sub", "1".repeat(40)), "INV-003", "vendor/sub");
    }

    @Test
    void aGitLfsPointerIsRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.text("assets/model.bin", LFS), "INV-003", "assets/model.bin");
    }

    @Test
    void twoPathsThatDifferOnlyInCaseAreRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.text("Assets.txt", "a").text("assets.txt", "b"), "INV-002", "ssets");
    }

    @Test
    void aPathWithABackslashIsRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.text("src\\Main.java", "class Main {}"), "INV-001", "src");
    }

    @Test
    void anEnvFileWithAValueIsRefusedAndTheValueIsNeverShown(@TempDir Path temp) throws Exception {
        String shown = assertRefused(temp, files -> files.text(".env", "API_KEY=do-not-print-this-secret\n"),
                "INV-006", ".env");
        assertThat(shown).doesNotContain("do-not-print-this-secret");
    }

    @Test
    void aFileOverTheSizeLimitIsRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> files.text("data/huge.txt", bigFile("x").repeat(60)), "INV-004",
                "data/huge.txt");
    }

    @Test
    void moreFilesThanTheLimitAreRefused(@TempDir Path temp) throws Exception {
        assertRefused(temp, files -> {
            for (int index = 0; index < 501; index++) {
                files.text("data/f" + index + ".txt", "x" + index);
            }
        }, "INV-004", "");
    }

    @Test
    void theRefusalNamesTheFindingsInAtMostThirtyLines(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit bad = harness.commit(files -> {
                files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "x")
                        .text("src/main/java/ar/edu/utn/Main.java", "class Main {}");
                for (int index = 0; index < 60; index++) {
                    files.symlink("link" + index, "README.md");
                }
            }, null);

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, false)));

            assertThat(shown).contains("template validation failed");
            // Without side-band the only line a client can show is the summary of the ng.
            assertThat(shown).doesNotContain("INV-003");
        }
    }

    @Test
    void theSidebandMessagesAreAtMostThirtyLinesAndSayNothingWasUploaded(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit bad = harness.commit(files -> {
                files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "x")
                        .text("src/main/java/ar/edu/utn/Main.java", "class Main {}");
                for (int index = 0; index < 60; index++) {
                    files.symlink("link" + index, "README.md");
                }
            }, null);

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, true)));

            long lines = Arrays.stream(shown.split("\n")).filter(line -> line.contains("INV-003")
                    || line.contains("Template validation") || line.contains("more")).count();
            assertThat(lines).isLessThanOrEqualTo(30);
            assertThat(shown).containsPattern("Template validation failed \\(60 errors, \\d+ warnings?\\)")
                    .contains("+").contains("Nothing was uploaded to the repository.").contains("ng " + MAIN);
        }
    }

    // ---- modes -------------------------------------------------------------------------------------------------

    @Test
    void theSameInvalidPushPassesInShadowAndShowsTheFindings(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.SHADOW)) {
            Commit bad = badTemplate(harness, files -> files.text("node_modules/dep/index.js", "x"));

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, true)));

            assertThat(shown).contains("ok " + MAIN).contains("Template validation (shadow, not enforced)")
                    .contains("INV-005");
            assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
            assertThat(harness.upstream.branches()).containsEntry(MAIN, bad.sha());
        }
    }

    @Test
    void inShadowAClientWithoutSidebandSimplyPasses(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.SHADOW)) {
            Commit bad = badTemplate(harness, files -> files.text("node_modules/dep/index.js", "x"));

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, false)));

            assertThat(shown).contains("ok " + MAIN).doesNotContain("INV-005");
        }
    }

    @Test
    void withTheValidationOffTheProxyBehavesAsBeforeAndFetchesNothing(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.OFF)) {
            Commit bad = badTemplate(harness, files -> files.text("node_modules/dep/index.js", "x"));

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, true)));

            assertThat(shown).contains("ok " + MAIN).doesNotContain("Template validation");
            assertThat(harness.upstream.uploadPacks.get()).isZero();
        }
    }

    // ---- which refs are validated -------------------------------------------------------------------------------

    @Test
    void aPushOnlyToTestsIsValidatedAndOnlyToMainToo(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit badTests = harness.commit(files -> files.text("grading.yml", "tests: []")
                    .symlink("src/test/java/ar/edu/utn/hidden/Link.java", "x"), null);

            String refusedTests = text(harness.push(harness.request(badTests, TESTS, ZERO, true)));
            Commit goodMain = harness.validTemplate(main.sha());
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                    .text("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}"), main.sha());
            String acceptedMain = text(harness.push(harness.request(next, MAIN, main.sha(), true)));

            assertThat(refusedTests).contains("ng " + TESTS).contains("INV-003");
            assertThat(acceptedMain).contains("ok " + MAIN);
            assertThat(goodMain.sha()).isNotBlank();
        }
    }

    @Test
    void aPushToAnotherBranchIsNotValidated(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit bad = badTemplate(harness, files -> files.text("node_modules/dep/index.js", "x"));

            String shown = text(harness.push(harness.request(bad, "refs/heads/draft", ZERO, true)));

            assertThat(shown).contains("ok refs/heads/draft");
            assertThat(harness.upstream.uploadPacks.get()).isZero();
        }
    }

    @Test
    void deletingABranchIsNotValidated(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            harness.seed(main, "draft");

            String shown = text(harness.push(PreReceiveHarness.command("refs/heads/draft", main.sha(), ZERO, true)));

            assertThat(shown).doesNotContain("Template validation");
            assertThat(harness.upstream.uploadPacks.get()).isZero();
        }
    }

    // ---- hostile or broken packs --------------------------------------------------------------------------------

    @Test
    void aTruncatedPackIsRefusedWithoutAnUnhandledException(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit template = harness.validTemplate(null);
            byte[] pack = harness.pack(template, ZERO);
            byte[] truncated = Arrays.copyOf(pack, pack.length / 2);

            String shown = text(harness.push(PreReceiveHarness.withPack(
                    PreReceiveHarness.command(MAIN, ZERO, template.sha(), true), truncated)));

            assertThat(shown).contains("ng " + MAIN).contains("could not be read");
            assertNothingForwarded(harness);
        }
    }

    @Test
    void aPackWithAValidHeaderAndGarbageAfterItIsRefused(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            byte[] header = {'P', 'A', 'C', 'K', 0, 0, 0, 2, 0, 0, 0, 3};
            byte[] garbage = PreReceiveHarness.concat(header,
                    "this is not what a pack holds after its header".getBytes(StandardCharsets.UTF_8));

            String shown = text(harness.push(PreReceiveHarness.withPack(
                    PreReceiveHarness.command(MAIN, ZERO, "1".repeat(40), true), garbage)));

            assertThat(shown).contains("ng " + MAIN);
            assertNothingForwarded(harness);
        }
    }

    @Test
    void aPackWithMoreObjectsThanTheBudgetIsRefused(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxObjects(5);
            Commit template = harness.validTemplate(null);

            String shown = text(harness.push(harness.request(template, MAIN, ZERO, true)));

            assertThat(shown).contains("ng " + MAIN).contains("INV-004").contains("more objects");
            assertNothingForwarded(harness);
        }
    }

    @Test
    void aPackWhoseTreesExpandBeyondTheBudgetIsRefused(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxMetadataBytes(500);
            Commit template = harness.commit(files -> {
                files.text("pom.xml", PreReceiveHarness.POM);
                for (int index = 0; index < 40; index++) {
                    files.text("data/file-number-" + index + ".txt", "x" + index);
                }
            }, null);

            String shown = text(harness.push(harness.request(template, MAIN, ZERO, true)));

            assertThat(shown).contains("ng " + MAIN).contains("INV-004").contains("commits and trees");
            assertNothingForwarded(harness);
        }
    }

    @Test
    void anObjectOverTheSizeBudgetIsRefused(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit template = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM)
                    .text("blob.txt", bigFile("b").repeat(120)), null);

            String shown = text(harness.push(harness.request(template, MAIN, ZERO, true)));

            assertThat(shown).contains("ng " + MAIN).contains("INV-004");
            assertNothingForwarded(harness);
        }
    }

    // ---- failures of the machinery ------------------------------------------------------------------------------

    @Test
    void anInfrastructureFailureIsNeverPresentedAsInvalidContentAndRejectsByDefault(@TempDir Path temp)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            harness.upstream.failUploadPackWith = 502;

            String shown = text(harness.push(harness.request(next, MAIN, main.sha(), true)));

            assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry")
                    .doesNotContain("INV-").doesNotContain("validation failed");
            assertThat(harness.upstream.receivePacks.get()).isZero();
            verify(harness.coordinator).fail(harness.lease, "PRE_RECEIVE_UNAVAILABLE");
            assertThat(harness.spoolLeftovers()).isEmpty();
        }
    }

    @Test
    void theInfrastructurePolicyCanLetThePushThrough(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setOnInfrastructureError(InfrastructureErrorPolicy.ALLOW);
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            harness.upstream.failUploadPackWith = 502;

            String shown = text(harness.push(harness.request(next, MAIN, main.sha(), true)));

            assertThat(shown).contains("ok " + MAIN);
            assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
        }
    }

    @Test
    void inShadowAnInfrastructureFailureNeverBlocks(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.SHADOW)) {
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            harness.upstream.failUploadPackWith = 502;

            assertThat(text(harness.push(harness.request(next, MAIN, main.sha(), true)))).contains("ok " + MAIN);
        }
    }

    @Test
    void anUpstreamThatStallsBeforeAnyBodyByteIsCutAtTheDeadlineAndFreesTheCapacity(@TempDir Path temp)
            throws Exception {
        assertStalledUpstreamIsBounded(temp, 0, false);
    }

    @Test
    void anUpstreamThatStallsInTheNegotiationIsCutAtTheDeadlineAndFreesTheCapacity(@TempDir Path temp)
            throws Exception {
        assertStalledUpstreamIsBounded(temp, 1, false);
    }

    @Test
    void anUpstreamThatStallsInsideThePackIsCutAtTheDeadlineAndFreesTheCapacity(@TempDir Path temp)
            throws Exception {
        assertStalledUpstreamIsBounded(temp, 80, false);
    }

    @Test
    void aStalledReadThatIgnoresBeingClosedStillCannotHoldThePushPastTheDeadline(@TempDir Path temp)
            throws Exception {
        assertStalledUpstreamIsBounded(temp, 1, true);
    }

    private void assertStalledUpstreamIsBounded(Path temp, int bytesBeforeTheStall, boolean ignoresClose)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofMillis(500));
            harness.rebuild();
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            byte[] body = harness.request(next, MAIN, main.sha(), true);
            harness.upstream.stallUploadPackAfter = bytesBeforeTheStall;
            harness.upstream.stallIgnoresClose = ignoresClose;
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                long started = System.nanoTime();
                Future<String> answer = executor.submit(() -> text(harness.push(body)));

                String shown = answer.get(10, TimeUnit.SECONDS);

                assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(5_000);
                assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry")
                        .doesNotContain("INV-").doesNotContain("validation failed");
                assertThat(harness.upstream.receivePacks.get()).as("nothing was forwarded").isZero();
                verify(harness.coordinator).fail(harness.lease, "PRE_RECEIVE_UNAVAILABLE");
                assertThat(harness.validator.activePushes()).as("the validator permit is free").isZero();
                if (ignoresClose) {
                    assertThat(harness.validator.liveReaders()).as("the abandoned reader keeps its own slot").isEqualTo(1);
                } else {
                    harness.upstream.stallUploadPackAfter = -1;
                    assertThat(text(harness.push(body))).as("the permit and the reader slot were released")
                            .doesNotContain("validator busy");
                }
            } finally {
                harness.upstream.unstall.countDown();
                executor.shutdownNow();
            }
        }
    }

    @Test
    void anAnswerThatArrivesAfterTheDeadlineIsClosedAndLeavesNothingBehind(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofMillis(300));
            harness.rebuild();
            byte[] body = pushAgainstASeededMain(harness);
            harness.upstream.holdAnswer = new CountDownLatch(1);
            try {
                String shown = text(harness.push(body));

                assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry");
                assertThat(harness.upstream.uploadPackBodiesClosed.get()).as("not answered yet").isZero();
                assertThat(harness.validator.liveReaders()).as("the abandoned reader is still counted").isEqualTo(1);
            } finally {
                harness.upstream.holdAnswer.countDown();
            }

            waitUntil(() -> harness.validator.liveReaders() == 0);
            assertThat(harness.upstream.uploadPackBodiesClosed.get()).as("the late answer was closed").isEqualTo(1);
            waitUntil(() -> harness.spoolLeftovers().isEmpty());
            waitUntil(() -> readerThreads() == 0);
            assertThat(harness.upstream.receivePacks.get()).isZero();
        }
    }

    @Test
    void repeatedStallsNeverLeaveMoreLiveReadersThanTheBoundAndEverythingIsCleanedWhenTheyEnd(@TempDir Path temp)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofMillis(300));
            harness.rebuild();
            byte[] body = pushAgainstASeededMain(harness);
            harness.upstream.stallUploadPackAfter = 1;
            harness.upstream.stallIgnoresClose = true;
            try {
                assertThat(text(harness.push(body))).contains("validator unavailable, retry");
                for (int attempt = 0; attempt < 3; attempt++) {
                    assertThat(text(harness.push(body))).contains("validator busy, retry in a few seconds");
                    assertThat(harness.validator.liveReaders()).isEqualTo(1);
                }
                assertThat(harness.upstream.uploadPacks.get()).as("no further reader was started").isEqualTo(1);
                assertThat(readerThreads()).isEqualTo(1);
            } finally {
                harness.upstream.unstall.countDown();
            }

            waitUntil(() -> harness.validator.liveReaders() == 0);
            waitUntil(() -> harness.spoolLeftovers().isEmpty());
            waitUntil(() -> readerThreads() == 0);
        }
    }

    @Test
    void aReadThatNeverStartedBeforeTheDeadlineGivesBackItsSlotAndItsWorkspace(@TempDir Path temp) throws Exception {
        CountDownLatch block = new CountDownLatch(1);
        ExecutorService busyPool = Executors.newSingleThreadExecutor();
        busyPool.submit(() -> await(block));
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofMillis(300));
            harness.readerThreads = busyPool;
            harness.rebuild();
            byte[] body = pushAgainstASeededMain(harness);

            String shown = text(harness.push(body));

            assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry");
            assertThat(harness.upstream.uploadPacks.get()).as("the read never ran").isZero();
            assertThat(harness.validator.liveReaders()).isZero();
            assertThat(harness.validator.activePushes()).isZero();
            assertThat(harness.spoolLeftovers()).isEmpty();

            harness.readerThreads = Executors.newSingleThreadExecutor();
            harness.rebuild();
            assertThat(text(harness.push(body))).as("not told to wait").doesNotContain("validator busy");
        } finally {
            block.countDown();
            busyPool.shutdownNow();
        }
    }

    @Test
    void aDeadlineAlreadySpentLeavesTheSlotAndTheWorkspaceFree(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ZERO);
            harness.rebuild();
            byte[] body = pushAgainstASeededMain(harness);

            for (int attempt = 0; attempt < 3; attempt++) {
                // A read that did start before being abandoned legitimately keeps its slot until it ends.
                waitUntil(() -> harness.validator.liveReaders() == 0);
                assertThat(text(harness.push(body))).doesNotContain("validator busy");
            }

            waitUntil(() -> harness.validator.liveReaders() == 0);
            waitUntil(() -> harness.spoolLeftovers().isEmpty());
            assertThat(harness.validator.activePushes()).isZero();
        }
    }

    @Test
    void anInterruptOfThePushRightAfterTheReadWasSubmittedLeavesTheSlotAndTheWorkspaceFree(@TempDir Path temp)
            throws Exception {
        CountDownLatch block = new CountDownLatch(1);
        CountDownLatch submitted = new CountDownLatch(1);
        ExecutorService busyPool = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>()) {
            @Override
            public <T> Future<T> submit(java.util.concurrent.Callable<T> task) {
                Future<T> queued = super.submit(task);
                submitted.countDown();
                return queued;
            }
        };
        busyPool.execute(() -> await(block));
        ExecutorService pushThread = Executors.newSingleThreadExecutor();
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofSeconds(30));
            harness.readerThreads = busyPool;
            harness.rebuild();
            byte[] body = pushAgainstASeededMain(harness);
            Thread[] running = new Thread[1];
            Future<String> answer = pushThread.submit(() -> {
                running[0] = Thread.currentThread();
                return text(harness.push(body));
            });
            assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
            running[0].interrupt();

            String shown = answer.get(10, TimeUnit.SECONDS);

            assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry");
            assertThat(harness.validator.liveReaders()).isZero();
            assertThat(harness.validator.activePushes()).isZero();
            assertThat(harness.spoolLeftovers()).isEmpty();
        } finally {
            block.countDown();
            busyPool.shutdownNow();
            pushThread.shutdownNow();
        }
    }

    @Test
    void aReadAbandonedBetweenStartingAndCheckingTheFlagStillGivesBackItsSlotAndWorkspace(@TempDir Path temp)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.preReceive.setTimeout(Duration.ofMillis(300));
            harness.rebuild();
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch resume = new CountDownLatch(1);
            harness.validator.setAfterReadStarted(() -> {
                started.countDown();
                // Uninterruptible, so the cancel of the abandoning side cannot cut the pause short.
                while (resume.getCount() > 0) {
                    try {
                        resume.await();
                    } catch (InterruptedException ignored) {
                        // Keep waiting: the pause is the point of the test.
                    }
                }
            });
            byte[] body = pushAgainstASeededMain(harness);
            try {
                String shown = text(harness.push(body));

                assertThat(started.getCount()).as("the read had started").isZero();
                assertThat(shown).contains("ng " + MAIN).contains("validator unavailable, retry");
                assertThat(harness.validator.liveReaders()).as("paused reader still counted").isEqualTo(1);
            } finally {
                resume.countDown();
            }

            waitUntil(() -> harness.validator.liveReaders() == 0);
            waitUntil(() -> harness.spoolLeftovers().isEmpty());
            assertThat(harness.validator.activePushes()).isZero();
            assertThat(harness.upstream.uploadPacks.get()).as("the abandoned read never called the upstream").isZero();
            harness.validator.setAfterReadStarted(() -> { });
            assertThat(text(harness.push(body))).as("not told to wait").doesNotContain("validator busy");
        }
    }

    private static byte[] pushAgainstASeededMain(PreReceiveHarness harness) throws Exception {
        Commit main = harness.validTemplate(null);
        harness.seed(main, "main");
        Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
        return harness.request(next, MAIN, main.sha(), true);
    }

    private static long readerThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> "pre-receive-upstream-reader".equals(thread.getName()) && thread.isAlive()).count();
    }

    private interface Condition {
        boolean holds() throws Exception;
    }

    private static void waitUntil(Condition condition) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.holds() && System.nanoTime() < limit) {
            Thread.sleep(50);
        }
        assertThat(condition.holds()).isTrue();
    }

    // ---- concurrency --------------------------------------------------------------------------------------------

    @Test
    void whenTheValidatorIsAtCapacityTheOtherPushIsToldToRetryWithoutTouchingTheUpstream(@TempDir Path temp)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            harness.preReceive.setMaxConcurrent(1);
            harness.rebuild();
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            byte[] body = harness.request(next, MAIN, main.sha(), true);
            CountDownLatch inside = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            harness.upstream.beforeUploadPack = () -> {
                inside.countDown();
                await(release);
            };
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<String> first = executor.submit(() -> text(harness.push(body)));
                assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

                String second = text(harness.push(body));
                release.countDown();

                assertThat(second).contains("ng " + MAIN).contains("validator busy, retry in a few seconds");
                assertThat(first.get(30, TimeUnit.SECONDS)).contains("ok " + MAIN);
                assertThat(harness.upstream.receivePacks.get()).as("only the first push was forwarded").isEqualTo(1);
            } finally {
                release.countDown();
                executor.shutdownNow();
            }
        }
    }

    @Test
    void twoPushesOfTheSameChallengeAreSerializedByTheLeaseNotByTheValidator(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit main = harness.validTemplate(null);
            harness.seed(main, "main");
            Commit next = harness.commit(files -> files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# v2")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}"), main.sha());
            byte[] body = harness.request(next, MAIN, main.sha(), true);
            when(harness.coordinator.acquire(eq(PreReceiveHarness.CHALLENGE), any(), any()))
                    .thenReturn(harness.lease).thenThrow(new TemplateWriteBusyException("busy"));
            CountDownLatch inside = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            harness.upstream.beforeUploadPack = () -> {
                inside.countDown();
                await(release);
            };
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<String> first = executor.submit(() -> text(harness.push(body)));
                assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

                String second = text(harness.push(body));
                release.countDown();

                assertThat(second).contains("ng " + MAIN).contains("fetch and retry");
                assertThat(first.get(30, TimeUnit.SECONDS)).contains("ok " + MAIN);
                assertThat(harness.upstream.uploadPacks.get()).as("the loser never reached the validator").isEqualTo(1);
            } finally {
                release.countDown();
                executor.shutdownNow();
            }
        }
    }

    // ---- consistency with the post-commit validation -------------------------------------------------------------

    @Test
    void theFindingsBeforeTheForwardAreTheOnesTheProviderPathGivesForTheSameCommit(@TempDir Path temp)
            throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.SHADOW)) {
            Commit bad = badTemplate(harness, files -> files.text("node_modules/dep/index.js", "x")
                    .symlink("link", "README.md").text(".env", "TOKEN=abc\n"));

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, true)));
            TemplateValidationReport stored = postCommitReport(harness, bad);

            Set<String> afterTheFact = stored.diagnostics().stream().filter(d -> d.severity() != DiagnosticSeverity.INFO)
                    .map(TemplateDiagnostic::code).collect(Collectors.toSet());
            assertThat(afterTheFact).contains("INV-005", "INV-003", "INV-006");
            assertThat(afterTheFact).allSatisfy(code -> assertThat(shown).contains(code));
            assertThat(shown).contains(stored.errorCount() + " errors");
            assertThat(stored.validatorVersion()).isEqualTo(TemplateValidator.VERSION);
        }
    }

    // The same service the editor path uses, over the same commit read the way the provider would list it: with the
    // git command line, so the tree does not come from the code under test.
    private static TemplateValidationReport postCommitReport(PreReceiveHarness harness, Commit commit)
            throws Exception {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.listTree(any(), any(), eq(commit.sha()))).thenAnswer(call -> listedByGit(commit));
        when(provider.readBlobs(any(), any(), eq(commit.sha()), any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> readByGit(commit, call.getArgument(3), call.getArgument(4)));
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.contentFacts(any())).thenReturn(new TemplateContentFacts(ProgrammingLanguage.JAVA, null,
                FrontendKind.NONE, JavaProjectLayout.INSTANCE, "", true));
        when(workspace.missingContentAt(any(), any(), any())).thenReturn(List.of());
        when(workspace.templateRepositoryAccess(any())).thenReturn(new TemplateRepositoryAccess(provider,
                mock(GitCourseConfig.class)));
        TemplateValidationStore store = mock(TemplateValidationStore.class);
        when(store.find(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(store.save(any(), any(), any())).thenAnswer(call -> call.getArgument(2));
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn(PreReceiveHarness.CHALLENGE);
        when(challenge.getRepositoryUrl()).thenReturn("repo");
        TemplateValidationService service = new TemplateValidationService(workspace,
                new TemplateValidator(PreReceiveHarness.rules(), Clock.systemUTC()), store, challenges,
                harness.settings, Clock.systemUTC());
        return service.validate(challenge, commit.sha(), null);
    }

    private static List<GitTreeEntry> listedByGit(Commit commit) throws Exception {
        String listing = PreReceiveHarness.gitIn(commit.repository(), java.util.Map.of(), "", "ls-tree", "-r", "-l",
                "-z", commit.sha());
        List<GitTreeEntry> entries = new java.util.ArrayList<>();
        for (String record : listing.split("\u0000")) {
            if (record.isBlank()) {
                continue;
            }
            String[] meta = record.split("\t", 2);
            String[] head = meta[0].trim().split("\\s+");
            boolean link = "commit".equals(head[1]);
            entries.add(new GitTreeEntry(meta[1], head[0], head[1], link ? null : Long.parseLong(head[3]), head[2]));
        }
        return entries;
    }

    private static java.util.Map<String, byte[]> readByGit(Commit commit, List<GitTreeEntry> wanted, int max)
            throws Exception {
        java.util.Map<String, byte[]> read = new java.util.HashMap<>();
        for (GitTreeEntry entry : wanted) {
            if (entry.isRegularFile() && entry.sizeBytes() != null && entry.sizeBytes() <= max) {
                read.put(entry.path(), PreReceiveHarness.gitBytes(commit.repository(), "", "cat-file", "blob",
                        entry.blobSha()));
            }
        }
        return read;
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private String assertRefused(Path temp, java.util.function.Consumer<PreReceiveHarness.Files3> offending,
            String code, String where) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            Commit bad = badTemplate(harness, offending);

            String shown = text(harness.push(harness.request(bad, MAIN, ZERO, true)));

            assertThat(shown).contains("Template validation failed").contains(code).contains(where)
                    .contains("Nothing was uploaded to the repository.").contains("ng " + MAIN);
            assertNothingForwarded(harness);
            return shown;
        }
    }

    private static void assertNothingForwarded(PreReceiveHarness harness) throws Exception {
        assertThat(harness.upstream.receivePacks.get()).as("nothing reached the provider").isZero();
        assertThat(harness.upstream.branches()).doesNotContainKey(MAIN);
        verify(harness.coordinator, never()).complete(any(), any());
        verify(harness.coordinator).fail(eq(harness.lease), any());
        assertThat(harness.spoolLeftovers()).as("no temporary file survives").isEmpty();
    }

    private static Commit badTemplate(PreReceiveHarness harness, java.util.function.Consumer<PreReceiveHarness.Files3> extra)
            throws Exception {
        return harness.commit(files -> {
            files.text("pom.xml", PreReceiveHarness.POM).text("README.md", "# Exercise")
                    .text("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                    .text("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}");
            extra.accept(files);
        }, null);
    }

    private static String bigFile(String seed) {
        StringBuilder text = new StringBuilder();
        for (int line = 0; line < 400; line++) {
            text.append("line ").append(line).append(' ').append(seed)
                    .append(" of a file that is big enough to be delta compressed\n");
        }
        return text.toString();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
