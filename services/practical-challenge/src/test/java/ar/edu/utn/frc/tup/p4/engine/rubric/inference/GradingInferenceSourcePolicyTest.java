package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingInferenceSourcePolicyTest {

    private final GradingInputProperties shipped = ShippedGradingInput.properties();
    private final GradingInferenceSourcePolicy policy = new GradingInferenceSourcePolicy(shipped);

    @Test
    void theShippedConfigurationDeclaresItsBudgetsAndOneSectionPerStack() {
        assertThat(shipped.maxFileChars()).isEqualTo(24_000);
        assertThat(shipped.maxPromptChars()).isEqualTo(64_000);
        assertThat(shipped.stacks()).containsKeys("common", "maven", "gradle", "node", "dotnet", "python");
        assertThat(shipped.stacks().get("dotnet").excludedFiles()).contains("packages.lock.json");
    }

    @Test
    void dropsLockfilesGeneratedOutputAndBinaries() {
        var files = List.of(file("package-lock.json", "{}"), file("frontend/package-lock.json", "{}"),
                file("npm-shrinkwrap.json", "{}"), file("yarn.lock", "x"), file("node_modules/lib/index.js", "x"),
                file("target/classes/Main.class", "x"), file("build/reports/index.html", "x"),
                file("src/main/java/ar/edu/utn/Main.java", "class Main {}"), file("pom.xml", "<project/>"),
                file("README.md", "# Challenge"), file("frontend/package.json", "{}"),
                file("assets/logo.png", "binary"));

        var selected = policy.select(files, "Implement addition");

        assertThat(selected).extracting(SourceFile::getPath).containsExactly(
                "README.md", "frontend/package.json", "pom.xml", "src/main/java/ar/edu/utn/Main.java");
    }

    @Test
    void aSourcePackageNamedLikeBuildOutputIsStillGraded() {
        var files = List.of(file("pom.xml", "<project/>"),
                file("src/main/java/ar/edu/utn/build/Builder.java", "class Builder {}"),
                file("src/main/java/ar/edu/utn/vendor/Vendor.java", "class Vendor {}"),
                file("backend/pom.xml", "<project/>"),
                file("backend/target/generated-sources/Generated.java", "class Generated {}"),
                file("app/package.json", "{}"),
                file("app/dist/bundle.js", "x"));

        var selected = policy.select(files, null);

        assertThat(selected).extracting(SourceFile::getPath).containsExactly(
                "app/package.json", "backend/pom.xml", "pom.xml",
                "src/main/java/ar/edu/utn/build/Builder.java", "src/main/java/ar/edu/utn/vendor/Vendor.java");
    }

    @Test
    void theCSharpTemplateOfTheOversizedPromptIsSentWithoutLockfilesOrTheDuplicatedStatement() {
        // Paths of the C# API + JS frontend template whose prompt reached 8188 tokens (attempt b9e4a0d0, bomba).
        String statement = "# Student roster\n\nImplement the roster.\n";
        var files = List.of(file("components/api/Exercise.slnx", "<Solution/>"),
                file("components/api/NuGet.Config", "<configuration/>"),
                file("components/api/README.md", statement + "\n"),
                file("components/api/examples/EXAMPLES.md", "# Examples"),
                file("components/api/global.json", "{}"),
                file("components/api/src/Exercise/Exercise.csproj", "<Project/>"),
                file("components/api/src/Exercise/Program.cs", "var app = WebApplication.Create();"),
                file("components/api/src/Exercise/Students/StudentRoster.cs", "public sealed class StudentRoster {}"),
                file("components/api/src/Exercise/packages.lock.json", "{\"version\": 1}".repeat(60)),
                file("components/api/src/Exercise/bin/Debug/net10.0/Exercise.dll", "MZ"),
                file("components/api/src/Exercise/obj/project.assets.json", "{}"),
                file("components/api/visible/StudentServiceTests.cs", "public class StudentServiceTests {}"),
                file("components/api/visible/VisibleTests.csproj", "<Project/>"),
                file("components/api/visible/packages.lock.json", "{\"version\": 1}".repeat(400)),
                file("frontend/README.md", "# Frontend"),
                file("frontend/package.json", "{}"),
                file("frontend/src/index.js", "export {};"),
                file("frontend/vite.config.js", "export default {};"));

        var selected = policy.select(files, statement);

        assertThat(selected).extracting(SourceFile::getPath)
                .doesNotContain("components/api/README.md", "components/api/src/Exercise/packages.lock.json",
                        "components/api/visible/packages.lock.json",
                        "components/api/src/Exercise/bin/Debug/net10.0/Exercise.dll",
                        "components/api/src/Exercise/obj/project.assets.json")
                .contains("components/api/src/Exercise/Students/StudentRoster.cs",
                        "components/api/visible/StudentServiceTests.cs", "components/api/src/Exercise/Exercise.csproj",
                        "frontend/README.md", "frontend/src/index.js")
                .hasSize(13);
    }

    @Test
    void aDirectoryNamedLikeBuildOutputOfAnUndetectedStackIsKept() {
        var files = List.of(file("package.json", "{}"), file("bin/cli.js", "#!/usr/bin/env node"),
                file("obj/model.js", "export {};"));

        var selected = policy.select(files, null);

        assertThat(selected).extracting(SourceFile::getPath).containsExactly("bin/cli.js", "obj/model.js",
                "package.json");
    }

    @Test
    void aNewStackOnlyNeedsItsOwnSection() {
        var properties = new GradingInputProperties(1_000, 5_000, Map.of("elixir",
                new GradingInputProperties.StackRules(List.of("mix.exs"), List.of("mix.lock"), null, List.of("deps"),
                        List.of("_build"))));
        var custom = new GradingInferenceSourcePolicy(properties);

        var selected = custom.select(List.of(file("mix.exs", "defmodule"), file("mix.lock", "%{}"),
                file("deps/lib/a.ex", "x"), file("_build/dev/a.beam", "x"), file("lib/app.ex", "defmodule App")),
                null);

        assertThat(selected).extracting(SourceFile::getPath).containsExactly("lib/app.ex", "mix.exs");
    }

    @Test
    void shortensOneHugeFileWithAnExplicitMarker() {
        String huge = "a".repeat(shipped.maxFileChars() + 5_000);

        var selected = policy.select(List.of(file("src/main/java/Huge.java", huge)), null);

        assertThat(selected).hasSize(1);
        assertThat(selected.getFirst().getContent())
                .endsWith(GradingInferenceSourcePolicy.TRUNCATED_MARKER)
                .hasSize(shipped.maxFileChars());
    }

    @Test
    void neverDropsAFileForLackOfRoom() {
        var files = IntStream.range(0, 8)
                .mapToObj(index -> file("src/main/java/File" + index + ".java", "b".repeat(shipped.maxFileChars())))
                .toList();

        var selected = policy.select(files, null);

        assertThat(selected).hasSize(8);
        assertThat(selected).extracting(SourceFile::getPath).isSorted();
    }

    @Test
    void aPromptAboveTheMaximumIsRefusedWithItsSizesAndOneAtTheMaximumPasses() {
        var properties = new GradingInputProperties(100, 200, shipped.stacks());
        var bounded = new GradingInferenceSourcePolicy(properties);
        var atLimit = new GradingPromptRenderer.RenderedPrompt(UUID.randomUUID(), "hash", "v", "s".repeat(100),
                "i".repeat(60), "o".repeat(40));
        var above = new GradingPromptRenderer.RenderedPrompt(UUID.randomUUID(), "hash", "v", "s".repeat(100),
                "i".repeat(61), "o".repeat(40));

        bounded.requireWithinBudget(atLimit);
        assertThatThrownBy(() -> bounded.requireWithinBudget(above))
                .isInstanceOf(GradingInputTooLargeException.class)
                .hasMessageNotContaining("iii")
                .satisfies(failure -> {
                    var tooLarge = (GradingInputTooLargeException) failure;
                    assertThat(tooLarge.getPromptChars()).isEqualTo(201);
                    assertThat(tooLarge.getMaxPromptChars()).isEqualTo(200);
                });
    }

    @Test
    void aMissingOrIncoherentBudgetFailsTheStart() {
        var stacks = shipped.stacks();
        assertThatThrownBy(() -> new GradingInputProperties(null, 64_000, stacks))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-file-chars");
        assertThatThrownBy(() -> new GradingInputProperties(24_000, null, stacks))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-prompt-chars");
        assertThatThrownBy(() -> new GradingInputProperties(24_000, 24_000, stacks))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-prompt-chars");
        assertThatThrownBy(() -> new GradingInputProperties(10, 64_000, stacks))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-file-chars");
        assertThatThrownBy(() -> new GradingInputProperties(24_000, 64_000, Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("stacks");
    }

    @Test
    void keepsTheSelectionDeterministicWhateverTheReaderOrderIs() {
        var files = List.of(file("src/main/java/Zeta.java", "z"), file("src/main/java/Alfa.java", "a"),
                file("src/main/java/Beta.java", "b"));

        var selected = policy.select(files, null);

        assertThat(selected).extracting(SourceFile::getPath)
                .containsExactly("src/main/java/Alfa.java", "src/main/java/Beta.java", "src/main/java/Zeta.java");
    }

    @Test
    void failsClosedWhenTheDeliveryHasNothingGradable() {
        assertThatThrownBy(() -> policy.select(List.of(file("package-lock.json", "{}")), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no gradable source files");
        assertThatThrownBy(() -> policy.select(List.of(file("README.md", "Same"), file("yarn.lock", "x")), "Same"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> policy.select(List.of(), null))
                .isInstanceOf(IllegalStateException.class);
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
