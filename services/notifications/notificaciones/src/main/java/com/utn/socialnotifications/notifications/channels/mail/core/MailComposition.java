package com.utn.socialnotifications.notifications.channels.mail.core;

public record MailComposition(String to, String subject, String html, String fromAddress, String fromDisplayName) {

    public MailComposition(final String to, final String subject, final String html) {
        this(to, subject, html, null, null);
    }

    @Override
    public String toString() {
        return "MailComposition{to=%s, subjectLength=%d, htmlLength=%d}"
                .formatted(to, subject == null ? 0 : subject.length(), html == null ? 0 : html.length());
    }
}
