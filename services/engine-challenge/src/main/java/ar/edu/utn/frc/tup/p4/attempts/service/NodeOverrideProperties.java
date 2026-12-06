package ar.edu.utn.frc.tup.p4.attempts.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Switches that gate the Roadmap node overrides at opening time (#302).
 *
 * <p>They let a deployment turn the node AI or item decisions off without a code
 * change; the flags are read once, while the application context starts.</p>
 */
@Component
public class NodeOverrideProperties {

    /** Whether node-level AI decisions override the pinned version. */
    private final boolean aiEnabled;

    /** Whether node-level item decisions override the pinned version. */
    private final boolean itemsEnabled;

    /** Reads the switches from configuration.
     * @param aiEnabledValue whether node AI decisions override the pinned version
     * @param itemsEnabledValue whether node item decisions override the pinned version
     */
    public NodeOverrideProperties(
            @Value("${app.attempts.node-ai-override:true}") boolean aiEnabledValue,
            @Value("${app.attempts.node-item-override:true}") boolean itemsEnabledValue) {
        this.aiEnabled = aiEnabledValue;
        this.itemsEnabled = itemsEnabledValue;
    }

    /** Whether node-level AI decisions override the pinned version.
     * @return true when the node AI override applies
     */
    public boolean isAiEnabled() {
        return aiEnabled;
    }

    /** Whether node-level item decisions override the pinned version.
     * @return true when the node item override applies
     */
    public boolean isItemsEnabled() {
        return itemsEnabled;
    }
}
