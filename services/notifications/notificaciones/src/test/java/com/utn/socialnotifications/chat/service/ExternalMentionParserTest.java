package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ExternalMentionParserTest {

    @Test
    void readsTelegramAndDiscordAsStandaloneWords() {
        assertEquals(List.of("TELEGRAM", "DISCORD"),
                ExternalMentionParser.channels("Aviso @Telegram y @discord."));
    }

    @Test
    void ignoresAgenteAndWordsThatOnlyLookSimilar() {
        List<String> channels = ExternalMentionParser.channels("preguntale al @agente sobre @telegramx");

        assertTrue(channels.isEmpty());
    }
}
