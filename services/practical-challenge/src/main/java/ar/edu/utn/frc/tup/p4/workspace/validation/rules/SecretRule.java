package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * INV-006: files that probably hold a secret. A private key block or a {@code .env} file with values is an ERROR; a
 * string with the shape of a known token, or a file name that usually holds credentials, is a WARN. It is a
 * heuristic over the few files the validation read: it does not promise that a repository has no secrets. Every
 * pattern has bounded quantifiers, so it runs in linear time. A finding names the file, never the value.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class SecretRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "INV-006";

    /** Start of a private key block. */
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN (?:[A-Z0-9]{1,12} ){0,3}PRIVATE KEY-----");

    /** Shapes of known access tokens, with bounded quantifiers. */
    private static final Pattern TOKEN = Pattern.compile("gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{22,82}"
            + "|AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9-]{10,48}|AIza[0-9A-Za-z_-]{35}");

    /** A line of an environment file that assigns a non-empty value. */
    private static final Pattern ENV_VALUE = Pattern.compile(
            "(?m)^[ \\t]{0,8}(?:export[ \\t]{1,8})?[A-Za-z_][A-Za-z0-9_]{0,100}[ \\t]{0,8}=[ \\t]{0,8}[^\\s#]");

    /** How to repair the finding. */
    private static final String HINT = "Remove it from the repository, rotate the credential and keep it out of Git.";

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.CONTENT;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        Findings findings = new Findings();
        for (TemplateTree tree : context.trees()) {
            for (GitTreeEntry entry : tree.entries()) {
                if (entry.isRegularFile()) {
                    inspect(entry, tree, context).ifPresent(findings::add);
                }
            }
        }
        return findings.done();
    }

    private static Optional<TemplateDiagnostic> inspect(GitTreeEntry entry, TemplateTree tree,
            ValidationContext context) {
        Optional<String> text = context.text(tree, entry.path());
        if (text.isPresent()) {
            String body = text.get();
            if (PRIVATE_KEY.matcher(body).find()) {
                return Optional.of(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                        entry.path(), "The file contains a private key", HINT));
            }
            if (FileNames.isEnvFile(entry.path()) && ENV_VALUE.matcher(body).find()) {
                return Optional.of(TemplateDiagnostic.error(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                        entry.path(), "An environment file with values is versioned", HINT));
            }
            if (TOKEN.matcher(body).find()) {
                return Optional.of(TemplateDiagnostic.warn(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                        entry.path(), "The file contains a string shaped like an access token", HINT));
            }
        }
        if (FileNames.isSecretFile(entry.path()) || FileNames.isEnvFile(entry.path()) && text.isEmpty()) {
            return Optional.of(TemplateDiagnostic.warn(RULE_CODE, DiagnosticCategory.INVALID_CONTENT, tree.branch(),
                    entry.path(), "The file name usually holds credentials", HINT));
        }
        return Optional.empty();
    }
}
