package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeJson;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeXml;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * SUP-005: build configuration of the public branch that the managed executor does not run. The student builds this
 * code in the platform's Desktop image and the Sandbox grades it with a fixed, managed toolchain, so a descriptor
 * that asks for anything else is either ignored (WARN) or would run code on the student's side (ERROR). Nothing is
 * ever executed or adapted: the rule only reads the parsed descriptor. Each check cites its source of truth, read in
 * the Sandbox repository at {@code develop} (cut 29/10/2026):
 * <ul>
 *   <li>Java: the runner compiles the {@code .java} sources with {@code javac} and runs JUnit
 *       ({@code runner/.../compile/JavaCompilation.java}, {@code SourceFiles.java}); {@code pom.xml} is not read,
 *       so its dependencies and plugins are ignored.</li>
 *   <li>Node: {@code node --check} and Vitest only; {@code package.json} scripts are never run, the bundle's
 *       {@code node_modules} is discarded and {@code vite.config.*}/{@code vitest.config.*} are not read
 *       ({@code grader-agent/.../supervised/node22-vitest/runner.sh}, {@code VitestBundle.java}). A lifecycle
 *       script or a dependency by URL still runs wherever {@code npm install} is run, which is why they are errors.</li>
 *   <li>C#: only {@code .cs}, {@code .resx} and {@code .txt} under {@code src/Exercise/} are used; the student's
 *       {@code .csproj} is not executed and no package or custom MSBuild is admitted
 *       ({@code docs/app_doc/csharp-runtime.md}). A target, task or import in a visible project would still run
 *       in the student's own build.</li>
 * </ul>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops",
        "PMD.AvoidLiteralsInIfCondition", "PMD.CommentSize"})
public final class BuildConfigRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-005";

    /** npm scripts that run on their own when dependencies are installed. */
    private static final Set<String> LIFECYCLE_SCRIPTS = Set.of("preinstall", "install", "postinstall", "preprepare",
            "prepare", "postprepare");

    /** Sections of package.json that declare dependencies. */
    private static final List<String> DEPENDENCY_SECTIONS = List.of("dependencies", "devDependencies",
            "optionalDependencies", "peerDependencies");

    /** A dependency that points to a URL, a Git repository or a local path. */
    private static final Pattern REMOTE_DEPENDENCY = Pattern.compile(
            "^(?:https?:|git(?:\\+[a-z]{1,10})?:|github:|gitlab:|bitbucket:|file:|link:|git@).*"
                    + "|^[\\w.-]{1,100}/[\\w.-]{1,100}(?:#.{0,100})?$");

    /** MSBuild elements that run custom logic. */
    private static final Set<String> CSHARP_FORBIDDEN_ELEMENTS = Set.of("Target", "UsingTask", "Exec", "Import");

    /** Vite and Vitest configuration file names. */
    private static final Pattern NODE_TOOL_CONFIG = Pattern.compile("(?:vite|vitest)\\.config\\.[a-z]{2,4}");

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.STRUCTURE;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        Findings findings = new Findings();
        TemplateTree main = context.main();
        ProgrammingLanguage language = context.facts().language();
        for (GitTreeEntry entry : main.entries()) {
            if (!entry.isRegularFile()) {
                continue;
            }
            String name = FileNames.nameOf(entry.path()).toLowerCase(Locale.ROOT);
            List<TemplateDiagnostic> found = new ArrayList<>();
            if ("pom.xml".equals(name) && language == ProgrammingLanguage.JAVA) {
                xml(context, main, entry).ifPresent(document -> found.addAll(pom(document, entry)));
            } else if (name.endsWith(".csproj")) {
                xml(context, main, entry).ifPresent(document -> found.addAll(csproj(document, entry)));
            } else if (name.startsWith("directory.build.") && (name.endsWith(".props") || name.endsWith(".targets"))) {
                found.add(diagnostic(DiagnosticSeverity.ERROR, entry, "MSBuild imports this file automatically from "
                        + "every project below it, and the managed .NET executor does not admit custom MSBuild"));
            } else if ("package.json".equals(name)) {
                json(context, main, entry).ifPresent(node -> found.addAll(packageJson(node, entry, language)));
            } else if (NODE_TOOL_CONFIG.matcher(name).matches()) {
                found.add(diagnostic(DiagnosticSeverity.WARN, entry,
                        "The managed Node executor does not read Vite or Vitest configuration files"));
            }
            found.forEach(findings::add);
        }
        return findings.done();
    }

    private static List<TemplateDiagnostic> pom(Document document, GitTreeEntry entry) {
        List<TemplateDiagnostic> found = new ArrayList<>();
        // The Java runner image carries the H2 jar next to JUnit, so a dependency on H2 is one it can resolve.
        long dependencies = SafeXml.elements(document, "dependency").stream()
                .filter(dependency -> !isJUnit(childText(dependency, "groupId")) && !isH2(dependency)).count();
        if (dependencies > 0) {
            found.add(diagnostic(DiagnosticSeverity.WARN, entry, "The pom.xml declares " + dependencies
                    + " dependencies besides JUnit and H2; the managed Java executor compiles with javac and does not "
                    + "resolve them, so code that imports them will not compile"));
        }
        int plugins = SafeXml.elements(document, "plugin").size();
        if (plugins > 0) {
            found.add(diagnostic(DiagnosticSeverity.WARN, entry, "The pom.xml configures " + plugins
                    + " build plugins; the managed Java executor does not run Maven, so they are ignored"));
        }
        return found;
    }

    private static List<TemplateDiagnostic> csproj(Document document, GitTreeEntry entry) {
        List<TemplateDiagnostic> found = new ArrayList<>();
        for (String forbidden : CSHARP_FORBIDDEN_ELEMENTS) {
            if (!SafeXml.elements(document, forbidden).isEmpty()) {
                found.add(diagnostic(DiagnosticSeverity.ERROR, entry, "The project declares custom MSBuild logic ("
                        + forbidden + "); the managed .NET executor admits none and it would run in the student's "
                        + "own build"));
            }
        }
        if (!SafeXml.elements(document, "PackageReference").isEmpty()) {
            found.add(diagnostic(DiagnosticSeverity.WARN, entry, "The project references NuGet packages; the managed "
                    + ".NET executor restores offline from its own cache, so other packages are not available"));
        }
        return found;
    }

    private static List<TemplateDiagnostic> packageJson(JsonNode root, GitTreeEntry entry,
                                                         ProgrammingLanguage language) {
        List<TemplateDiagnostic> found = new ArrayList<>();
        JsonNode scripts = root.path("scripts");
        for (String lifecycle : LIFECYCLE_SCRIPTS) {
            if (scripts.has(lifecycle)) {
                found.add(diagnostic(DiagnosticSeverity.ERROR, entry, "The package declares the lifecycle script "
                        + lifecycle + ", which runs on its own whenever the dependencies are installed"));
            }
        }
        int declared = 0;
        boolean remote = false;
        for (String section : DEPENDENCY_SECTIONS) {
            var dependencies = root.path(section).fields();
            while (dependencies.hasNext()) {
                Map.Entry<String, JsonNode> dependency = dependencies.next();
                JsonNode value = dependency.getValue();
                remote |= value.isTextual() && REMOTE_DEPENDENCY.matcher(value.asText()).matches();
                if (!isManagedTypeScriptTool(language, section, dependency)) {
                    declared++;
                }
            }
        }
        if (remote) {
            found.add(diagnostic(DiagnosticSeverity.ERROR, entry,
                    "A dependency points to a URL, a Git repository or a local path instead of the registry"));
        }
        if (declared > 0) {
            found.add(diagnostic(DiagnosticSeverity.WARN, entry, "The package declares " + declared
                    + " dependencies; the managed Node executor provides only its own node_modules"));
        }
        return found;
    }

    private static boolean isManagedTypeScriptTool(ProgrammingLanguage language, String section,
                                                    Map.Entry<String, JsonNode> dependency) {
        return language == ProgrammingLanguage.TYPESCRIPT && "devDependencies".equals(section)
                && dependency.getValue().isTextual()
                && (("typescript".equals(dependency.getKey())
                        && "5.9.3".equals(dependency.getValue().asText()))
                    || ("vitest".equals(dependency.getKey())
                        && "3.2.7".equals(dependency.getValue().asText())));
    }

    private static boolean isJUnit(String groupId) {
        return groupId != null && (groupId.startsWith("org.junit") || "junit".equals(groupId));
    }

    // Only H2 itself: the jar that the Java runner image ships. Any other database driver is not there.
    private static boolean isH2(Element dependency) {
        return "com.h2database".equals(childText(dependency, "groupId"))
                && "h2".equals(childText(dependency, "artifactId"));
    }

    private static String childText(Element parent, String name) {
        for (Element child : childElements(parent)) {
            if (name.equals(SafeXml.localNameOf(child))) {
                return child.getTextContent() == null ? null : child.getTextContent().trim();
            }
        }
        return null;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> children = new ArrayList<>();
        for (org.w3c.dom.Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                children.add(element);
            }
        }
        return children;
    }

    private static Optional<Document> xml(ValidationContext context, TemplateTree tree, GitTreeEntry entry) {
        try {
            return context.text(tree, entry.path()).map(SafeXml::parse);
        } catch (DescriptorRejectedException malformed) {
            return Optional.empty();
        }
    }

    private static Optional<JsonNode> json(ValidationContext context, TemplateTree tree, GitTreeEntry entry) {
        try {
            return context.text(tree, entry.path()).map(SafeJson::parse);
        } catch (DescriptorRejectedException malformed) {
            return Optional.empty();
        }
    }

    private static TemplateDiagnostic diagnostic(DiagnosticSeverity severity, GitTreeEntry entry, String message) {
        return TemplateDiagnostic.of(severity, RULE_CODE, DiagnosticCategory.UNSUPPORTED, TemplateTree.MAIN,
                entry.path(), message, severity == DiagnosticSeverity.ERROR
                ? "Remove it; this profile uses the configuration the platform manages."
                : "The platform ignores it; keep the exercise free of it so students are not misled.");
    }
}
