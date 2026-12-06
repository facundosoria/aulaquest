package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeJson;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeXml;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * SUP-004: a descriptor that does not parse. Only static parsing happens, never evaluation: XML is read with a
 * parser that refuses any DOCTYPE (so no external entity can be resolved), JSON with bounded depth and size, and
 * YAML with the safe constructor, few aliases and a cycle check. The checked files are {@code pom.xml},
 * {@code *.csproj}, {@code NuGet.Config}, MSBuild props and targets, {@code package.json}, {@code global.json},
 * {@code angular.json}, {@code tsconfig*.json} and {@code grading.yml}.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class DescriptorSyntaxRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-004";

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
        for (TemplateTree tree : context.trees()) {
            for (GitTreeEntry entry : tree.entries()) {
                if (entry.isRegularFile() && isParsed(entry.path())) {
                    check(entry, tree, context).ifPresent(findings::add);
                }
            }
        }
        return findings.done();
    }

    private static boolean isParsed(String path) {
        return FileNames.isXmlDescriptor(path) || FileNames.isJsonDescriptor(path) || FileNames.isYamlDescriptor(path);
    }

    private static Optional<TemplateDiagnostic> check(GitTreeEntry entry, TemplateTree tree,
            ValidationContext context) {
        Optional<byte[]> bytes = context.blob(tree, entry.path());
        if (bytes.isEmpty()) {
            return Optional.of(TemplateDiagnostic.warn(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                    entry.path(), "The descriptor was not inspected because it is too large or the read budget ran out",
                    "Keep descriptors small."));
        }
        Optional<String> text = ValidationContext.decode(bytes.get());
        if (text.isEmpty()) {
            return Optional.of(error(tree, entry, "The descriptor is not valid UTF-8 text"));
        }
        try {
            parse(entry.path(), text.get());
            return Optional.empty();
        } catch (DescriptorRejectedException rejected) {
            return Optional.of(error(tree, entry, rejected.getMessage()));
        }
    }

    private static void parse(String path, String text) {
        if (FileNames.isXmlDescriptor(path)) {
            SafeXml.parse(text);
        } else if (FileNames.isJsonDescriptor(path)) {
            if (FileNames.isLenientJson(path)) {
                SafeJson.parseLenient(text);
            } else {
                SafeJson.parse(text);
            }
        } else {
            SafeYaml.parse(text);
        }
    }

    private static TemplateDiagnostic error(TemplateTree tree, GitTreeEntry entry, String message) {
        return TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(), entry.path(),
                message, "Fix the syntax of the file; it must parse without resolving anything external.");
    }
}
