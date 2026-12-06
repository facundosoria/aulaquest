package com.utn.socialnotifications.chat.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finds standalone @telegram and @discord mentions. @agente is left alone.
 */
public final class ExternalMentionParser {

    private ExternalMentionParser() {
        // Utility class.
    }

    /**
     * Returns the channels named as their own words.
     *
     * @param body message text.
     * @return TELEGRAM and DISCORD, in that order, each at most once.
     */
    public static List<String> channels(final String body) {
        List<String> found = new ArrayList<>();
        if (body == null || body.isBlank()) {
            return found;
        }
        boolean telegram = false;
        boolean discord = false;
        for (String raw : body.split("\\s+")) {
            String token = raw.replaceAll("^[^A-Za-z0-9@]+", "").replaceAll("[^A-Za-z0-9@]+$", "");
            if (!telegram && "@telegram".equals(token.toLowerCase(Locale.ROOT))) {
                telegram = true;
                found.add("TELEGRAM");
            } else if (!discord && "@discord".equals(token.toLowerCase(Locale.ROOT))) {
                discord = true;
                found.add("DISCORD");
            }
        }
        return found;
    }
}
