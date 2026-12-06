package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ExternalUrlPolicyTest {

    @Test
    void acceptsDiscordWebhooksAndInvites() {
        assertTrue(ExternalUrlPolicy.isDiscordWebhook("https://discord.com/api/webhooks/1/token"));
        assertTrue(ExternalUrlPolicy.isDiscordWebhook("https://discordapp.com/api/webhooks/1/token"));
        assertTrue(ExternalUrlPolicy.isDiscordInvite("https://discord.gg/curso"));
        assertTrue(ExternalUrlPolicy.isDiscordInvite("https://discord.com/invite/curso"));
        assertTrue(ExternalUrlPolicy.isTelegramInvite("https://t.me/+curso"));
    }

    @Test
    void rejectsOtherHostsSchemesUserInfoAndLookalikes() {
        assertFalse(ExternalUrlPolicy.isDiscordWebhook("http://discord.com/api/webhooks/1/token"));
        assertFalse(ExternalUrlPolicy.isDiscordWebhook("https://user:pass@discord.com/api/webhooks/1/token"));
        assertFalse(ExternalUrlPolicy.isDiscordWebhook("https://discord.com.evil.com/api/webhooks/1/token"));
        assertFalse(ExternalUrlPolicy.isDiscordWebhook("https://discord.com/api/webhooks/1/token?x=1"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://t.me.evil.com/curso"));
        assertFalse(ExternalUrlPolicy.isDiscordInvite("https://discord.gg.evil.com/curso"));
        assertThrows(ApiException.class,
                () -> ExternalUrlPolicy.requireDiscordWebhook("https://example.com/hook"));
    }

    @Test
    void rejectsAUrlLongerThan1024Characters() {
        String prefix = "https://discord.com/api/webhooks/1/";
        String accepted = prefix + "a".repeat(CourseExternalGroup.URL_LENGTH - prefix.length());
        String rejected = accepted + "a";

        assertEquals(CourseExternalGroup.URL_LENGTH, accepted.length());
        assertTrue(ExternalUrlPolicy.isDiscordWebhook(accepted));
        assertFalse(ExternalUrlPolicy.isDiscordWebhook(rejected));
        ApiException rejectedUrl = assertThrows(ApiException.class,
                () -> ExternalUrlPolicy.requireDiscordWebhook(rejected));
        assertEquals(HttpStatus.BAD_REQUEST, rejectedUrl.getStatus());
        assertEquals("External URL is longer than 1024 characters.", rejectedUrl.getMessage());
    }

    @Test
    void rejects_missing_codes_bad_paths_queries_fragments_and_unsafe_characters() {
        assertFalse(ExternalUrlPolicy.isDiscordWebhook("https://discord.com/api/webhooks/1"));
        assertFalse(ExternalUrlPolicy.isDiscordInvite("https://discord.gg/"));
        assertFalse(ExternalUrlPolicy.isDiscordInvite("https://discord.com/other/curso"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://t.me//curso"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://t.me/+curso?x=1"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://t.me/+curso#frag"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://user@t.me/+curso"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("https://t.me\\+curso"));
        assertFalse(ExternalUrlPolicy.isTelegramInvite("not a uri"));
    }

    @Test
    void require_methods_trim_valid_urls_and_reject_invalid_ones() {
        assertEquals("https://t.me/+curso", ExternalUrlPolicy.requireTelegramInvite(" https://t.me/+curso "));
        assertEquals("https://discord.gg/curso", ExternalUrlPolicy.requireDiscordInvite(" https://discord.gg/curso "));
        assertThrows(ApiException.class, () -> ExternalUrlPolicy.requireTelegramInvite("https://example.com/x"));
        assertThrows(ApiException.class, () -> ExternalUrlPolicy.requireDiscordInvite("https://example.com/x"));
    }
}
