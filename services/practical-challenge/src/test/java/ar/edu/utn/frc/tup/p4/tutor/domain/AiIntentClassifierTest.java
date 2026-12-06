package ar.edu.utn.frc.tup.p4.tutor.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class AiIntentClassifierTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Give me the code for this exercise|asks_solution",
        "Dame la solución completa|asks_solution",
        "do it for me please|asks_solution",
        "I get a NullPointerException when I run it|asks_debug",
        "no funciona el bucle|asks_debug",
        "How do I iterate the map and sum the values?|asks_how_to",
        "¿Cómo puedo recorrer una lista?|asks_how_to",
        "Explain what a closure is|asks_explanation",
        "¿Qué es una interfaz?|asks_explanation",
        "what is the weather today|off_topic",
        "hello there|other"})
    void classifiesWithTheContractVocabulary(String message, String expected) {
        assertThat(AiIntentClassifier.classify(message)).isEqualTo(expected);
    }

    @Test
    void aBlankMessageIsOther() {
        assertThat(AiIntentClassifier.classify(null)).isEqualTo(AiIntentClassifier.OTHER);
        assertThat(AiIntentClassifier.classify("   ")).isEqualTo(AiIntentClassifier.OTHER);
    }
}
