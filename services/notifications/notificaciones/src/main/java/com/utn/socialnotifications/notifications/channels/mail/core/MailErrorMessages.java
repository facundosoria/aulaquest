package com.utn.socialnotifications.notifications.channels.mail.core;

public final class MailErrorMessages {

    private static final int MAX_LENGTH = 512;

    public static String sanitize(final String raw) {
        if (raw == null) {
            return null;
        }
        String noNewlines = raw.replaceAll("[\\r\\n]+", " ");
        return noNewlines.length() > MAX_LENGTH ? noNewlines.substring(0, MAX_LENGTH) : noNewlines;
    }

    private MailErrorMessages() {
    }
}
