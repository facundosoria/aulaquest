package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AgentMentionParserTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "@agente ¿cómo recorro una lista?",
        "Hola @agente, necesito ayuda",
        "Preguntale al @Agente",
        "AYUDA @AGENTE!",
        "¿Qué opinás? @agente.",
        "(@agente) explicame esto",
        "¡@agente! socorro",
        "@agente",
        "   @agente   ",
        "Hola,  @agente",
        "@agente: ayuda",
        "@agente; mira"
    })
    @DisplayName("Detects standalone @agente mentions case-insensitively with punctuation")
    void detectsValidAgentMentions(final String content) {
        assertTrue(AgentMentionParser.mentionsAgent(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "El agente de seguridad no vino",
        "contacto@agente.com",
        "@agente123 no existe",
        "@miagente tampoco",
        "reagente químico",
        "agente",
        "",
        "   "
    })
    @DisplayName("Rejects false positives that are not standalone @agente mentions")
    void rejectsFalsePositives(final String content) {
        assertFalse(AgentMentionParser.mentionsAgent(content));
    }

    @Test
    @DisplayName("Null content safely returns false")
    void nullContentReturnsFalse() {
        assertFalse(AgentMentionParser.mentionsAgent(null));
    }
}
