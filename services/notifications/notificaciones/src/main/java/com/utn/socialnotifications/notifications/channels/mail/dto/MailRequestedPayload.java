package com.utn.socialnotifications.notifications.channels.mail.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MailRequestedPayload(String to,
                                   Map<String, Object> variables,
                                   String correlationId,
                                   OrganizationBranding organization) {

    public MailRequestedPayload(final String to, final Map<String, Object> variables) {
        this(to, variables, null, null);
    }

    public MailRequestedPayload(final String to, final Map<String, Object> variables, final String correlationId) {
        this(to, variables, correlationId, null);
    }

    /** Optional branding supplied by a producer that already knows the recipient organization. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OrganizationBranding(String displayName, String logoUrl, String primaryColor, String emailDomain) {
    }
}
