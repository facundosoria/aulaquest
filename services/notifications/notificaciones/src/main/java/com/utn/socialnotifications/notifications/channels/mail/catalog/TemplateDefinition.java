package com.utn.socialnotifications.notifications.channels.mail.catalog;

import java.util.List;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Catalog entry of one mail.
 *
 * @param mascot image shown in the layout header, a PNG under {@code mail/} sent embedded (cid).
 */
public record TemplateDefinition(String file, String subjectKey, List<String> requiredVariables,
                                 RetryPolicyClass retryPolicy, @DefaultValue(DEFAULT_MASCOT) String mascot) {

    public static final String DEFAULT_MASCOT = "robot-happy";

    @ConstructorBinding
    public TemplateDefinition {
        mascot = mascot == null || mascot.isBlank() ? DEFAULT_MASCOT : mascot;
    }

    public TemplateDefinition(final String file, final String subjectKey, final List<String> requiredVariables,
                              final RetryPolicyClass retryPolicy) {
        this(file, subjectKey, requiredVariables, retryPolicy, DEFAULT_MASCOT);
    }
}
