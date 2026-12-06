package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Hosts whose blocked egress is worth a look: AI assistants and sites that publish or share code.
 * A blocked connection to any other host stays a technical note.
 *
 * @param watchedHosts host names; a name also covers its subdomains
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.egress")
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record EgressWatchProperties(
        @DefaultValue({"openai.com", "chatgpt.com", "anthropic.com", "claude.ai", "gemini.google.com",
                "copilot.microsoft.com", "perplexity.ai", "deepseek.com", "stackoverflow.com", "pastebin.com",
                "gist.github.com", "codeshare.io"}) List<String> watchedHosts) {

    /** Copies the list, so the properties stay immutable. */
    public EgressWatchProperties {
        watchedHosts = watchedHosts == null ? List.of() : List.copyOf(watchedHosts);
    }
}
