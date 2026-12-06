package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantRequest;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trims and filters what the client attached before it reaches the model (proposal 4.3, control 4): the system
 * prompt is replaced by the platform's, attachments that point outside the project or to credentials are dropped,
 * secrets are redacted, a copy of the reference solution is removed, and size limits apply. The attachments that stay
 * are reported as path and hash for the evidence, never as content.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.FieldDeclarationsShouldBeAtStartOfClass"})
public class ContextSanitizer {

    /** Replacement of a secret or of a removed text. */
    public static final String REDACTED = "[REDACTED]";

    /** Smallest reference text worth searching for. */
    private static final int MIN_REFERENCE_CHARS = 20;

    /** An attachment block as editors embed it: an attachment element with a filePath attribute. */
    private static final Pattern ATTACHMENT = Pattern.compile(
            "<attachment\\b[^>]*?(?:filePath|path)=\"([^\"]*)\"[^>]*>(.*?)</attachment>", Pattern.DOTALL);

    /** Secrets by shape. */
    private static final List<Pattern> SECRETS = List.of(
            Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----", Pattern.DOTALL),
            Pattern.compile("(?i)\\b(api[_-]?key|secret|token|passwd|password)\\b\\s*[:=]\\s*[\"']?[^\\s\"']{6,}"),
            Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
            Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{20,}\\b"),
            Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{20,}"));

    /** A sanitised conversation.
     * @param messages the messages to send, the platform system prompt first
     * @param contextFiles the attachments that stayed, as path and hash
     */
    public record Sanitized(List<AssistantMessage> messages, List<AiRequestEvidence.ContextFile> contextFiles) {
    }

    /** Limits. */
    private final AssistantProperties properties;

    /** Decides which paths may be attached. */
    private final AssistancePolicy policy;

    /**
     * Creates the sanitiser.
     * @param assistantProperties size limits
     * @param assistancePolicy path rules
     */
    public ContextSanitizer(AssistantProperties assistantProperties, AssistancePolicy assistancePolicy) {
        this.properties = assistantProperties;
        this.policy = assistancePolicy;
    }

    /**
     * Sanitises a conversation.
     * @param level policy of the step
     * @param systemPrompt platform prompt that replaces every client system message
     * @param incoming the messages of the client
     * @param referenceSolution the reference solution to keep out, or null
     * @return the messages to send and the attachments that stayed
     */
    public Sanitized sanitize(AiPolicy level, String systemPrompt, List<AssistantMessage> incoming,
            String referenceSolution) {
        List<AiRequestEvidence.ContextFile> files = new ArrayList<>();
        List<AssistantMessage> kept = new ArrayList<>();
        for (AssistantMessage message : incoming) {
            if (AssistantRequest.SYSTEM.equals(message.role())) {
                continue;
            }
            String content = attachments(level, message.content(), files);
            content = redactSecrets(content);
            content = removeReference(content, referenceSolution);
            if (content.length() > properties.maxMessageChars()) {
                content = content.substring(0, properties.maxMessageChars());
            }
            kept.add(new AssistantMessage(message.role(), content, message.toolCalls(), message.toolCallId()));
        }
        int limit = properties.maxMessages() - 1;
        while (kept.size() > limit || total(kept) > properties.maxContextChars() && kept.size() > 1) {
            kept.remove(0);
        }
        List<AssistantMessage> messages = new ArrayList<>();
        messages.add(new AssistantMessage(AssistantRequest.SYSTEM, systemPrompt, null, null));
        messages.addAll(kept);
        return new Sanitized(List.copyOf(messages), List.copyOf(files));
    }

    private String attachments(AiPolicy level, String content, List<AiRequestEvidence.ContextFile> files) {
        Matcher matcher = ATTACHMENT.matcher(content);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String path = matcher.group(1);
            if (level == AiPolicy.SOCRATIC_TUTOR || !policy.safePath(path)) {
                matcher.appendReplacement(out, Matcher.quoteReplacement("[attachment removed by the platform]"));
            } else {
                files.add(new AiRequestEvidence.ContextFile(path, sha256(matcher.group(2))));
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String redactSecrets(String content) {
        String result = content;
        for (Pattern secret : SECRETS) {
            result = secret.matcher(result).replaceAll(REDACTED);
        }
        return result;
    }

    private static String removeReference(String content, String reference) {
        if (reference == null) {
            return content;
        }
        String wanted = reference.replaceAll("\\s+", " ").trim();
        if (wanted.length() < MIN_REFERENCE_CHARS) {
            return content;
        }
        // Match the reference with any run of whitespace between its tokens, but replace only the matched spans:
        // the rest of the message (indentation, line breaks) reaches the model byte for byte.
        StringBuilder flexible = new StringBuilder();
        for (String token : wanted.split(" ")) {
            flexible.append(flexible.isEmpty() ? "" : "\\s+").append(Pattern.quote(token));
        }
        return Pattern.compile(flexible.toString()).matcher(content).replaceAll(Matcher.quoteReplacement(REDACTED));
    }

    private static int total(List<AssistantMessage> messages) {
        int sum = 0;
        for (AssistantMessage message : messages) {
            sum += message.content().length();
        }
        return sum;
    }

    /**
     * Redacts the secrets of a text and removes any copy of the reference solution.
     * @param content the text about to reach a model
     * @param referenceSolution the reference solution to keep out, or null
     * @return the text, safe to send
     */
    public static String redact(String content, String referenceSolution) {
        return removeReference(redactSecrets(content), referenceSolution);
    }

    /**
     * Hashes a text.
     * @param text the text
     * @return lowercase hex SHA-256
     */
    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
