package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Opt-in settings of the full-stack web stacks from {@code app.fullstack}. Nothing is on by default: the
 * contract is code-versioned (classpath) unless {@code contract-location} overrides it, and a stack counts only
 * when its own section sets
 * {@code enabled=true}, a grading profile id, a template repository and a full commit SHA.
 */
@SuppressWarnings("PMD.CommentSize")
@Data
@Component
@ConfigurationProperties(prefix = "app.fullstack")
public class WebStackProperties {

    /** Classpath location of the code-versioned contract used when no override is configured. */
    public static final String BUNDLED_CONTRACT = "classpath:fullstack/web-stacks-v1.json";

    /** Spring resource location of the stack contract JSON; blank means the contract bundled in the classpath. */
    private String contractLocation = "";

    /**
     * Sends {@code component_stacks} to the Sandbox in the execution request. Off by default: the Sandbox refuses
     * unknown members, so it is turned on only after the Sandbox release that accepts the member is deployed.
     */
    private boolean dispatchComponentStacks;

    /** Settings per stack id of the contract, for example {@code spring-boot}. */
    private Map<String, StackEntry> stacks = new LinkedHashMap<>();

    /**
     * Settings of one stack.
     * @param stackId the stack id
     * @return its settings, {@link WebStackSettings#NONE} when the stack is not configured
     */
    public WebStackSettings settingsOf(String stackId) {
        StackEntry entry = stackId == null ? null : stacks.get(stackId);
        return entry == null ? WebStackSettings.NONE : new WebStackSettings(entry.isEnabled(),
                entry.getGradingProfileId(), entry.getTemplateRepository(), entry.getTemplateCommitSha());
    }

    /**
     * Reads the configured contract.
     * @param loader resolves the location
     * @return the validated contract; the bundled one when no location is configured
     * @throws IllegalStateException when the location cannot be read
     */
    public WebStackContract contract(ResourceLoader loader) {
        String location = contractLocation == null || contractLocation.isBlank() ? BUNDLED_CONTRACT
                : contractLocation.trim();
        if (!location.startsWith("classpath:") && !location.startsWith("file:")) {
            throw new IllegalStateException("app.fullstack.contract-location must start with classpath: or file:");
        }
        Resource resource = loader.getResource(location);
        try {
            return WebStackContractReader.parse(resource.getInputStream().readAllBytes());
        } catch (IOException unreadable) {
            throw new IllegalStateException("app.fullstack.contract-location cannot be read", unreadable);
        }
    }

    /** Raw settings of one stack. */
    @Data
    public static class StackEntry {

        /** Explicit opt-in; false unless set. */
        private boolean enabled;

        /** Sandbox grading profile id confirmed for the stack. */
        private String gradingProfileId;

        /** Template repository slug or URL. */
        private String templateRepository;

        /** Full 40-character commit SHA of the template. */
        private String templateCommitSha;
    }
}
