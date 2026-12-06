package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Tutor of the demo mode: it answers with prepared Socratic questions, never
 * with the solution and without any external LLM. The answer depends on the
 * topic the student mentions (the first topic that matches wins); when none
 * matches, the general questions rotate per conversation. It keeps no usage
 * limit, so a demo never runs dry.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class DemoTutorMessageClient implements TutorMessageClient {

    /**
     * Answer for each topic a student may ask about, in order of priority.
     */
    private static final List<Topic> TOPICS = List.of(
            new Topic(Pattern.compile("\\b(resto|modulo|mod)\\b|%"),
                    "Buen camino. ¿Qué operador de Java te da el resto de una división "
                            + "y qué valor esperarías para un número par?"),
            new Topic(Pattern.compile("\\b(vacio|vacia|sin elementos|length)\\b"),
                    "Muy buena pregunta: si el arreglo no tiene elementos, ¿cuánto debería valer la suma? "
                            + "¿Tu código ya se comporta así?"),
            new Topic(Pattern.compile("\\b(negativo|negativos|negativa)\\b"),
                    "¿Un número negativo puede ser par? Probalo a mano con -4 y con -3 "
                            + "y contame qué te da el resto en cada caso."),
            new Topic(Pattern.compile("\\b(for|while|bucle|ciclo|recorrer|iterar)\\b"),
                    "¿Qué necesitás visitar exactamente una vez para no dejar ningún elemento afuera? "
                            + "¿Cuántas veces tiene que repetirse tu ciclo?"),
            new Topic(Pattern.compile("\\b(par|pares|paridad)\\b"),
                    "Pensemos juntos: ¿cómo puede un programa saber si un número es par? "
                            + "¿Qué te devuelve el resto de dividirlo por 2?"));

    /**
     * Questions that rotate when no topic matches.
     */
    private static final List<String> GENERAL_ANSWERS = List.of(
            "Antes de escribir código: ¿podés explicarme con tus palabras qué debería devolver "
                    + "la función para {2, 3, 4}?",
            "Probá resolver el ejemplo a mano, paso a paso. ¿Qué hacés con cada número del arreglo?",
            "¿Qué información necesitás ir guardando mientras recorrés los números? "
                    + "¿Con qué valor tendría que empezar?",
            "Ya tenés varias ideas. ¿Qué caso borde podría romper tu solución y cómo lo comprobarías?");

    /**
     * Greeting shown when the demo chat opens.
     */
    private static final String WELCOME = "¡Hola! Soy tu tutor. Te hago preguntas para que llegues "
            + "a la solución por tu cuenta.";

    /**
     * Turns taken so far in each conversation.
     */
    private final Map<String, AtomicInteger> turnsByConversation = new ConcurrentHashMap<>();

    @Override
    public TutorMessage sendMessage(TutorMessageCommand command) {
        String conversationId = command.conversationId() == null
                ? UUID.randomUUID().toString() : command.conversationId();
        int turn = turnsByConversation.computeIfAbsent(conversationId, id -> new AtomicInteger())
                .getAndIncrement();
        return new TutorMessage(answerFor(command.content(), turn), TutorState.COMPLETED, conversationId);
    }

    @Override
    public TutorConversation createConversation(TutorConversationCommand command, UUID idempotencyKey) {
        return new TutorConversation(UUID.randomUUID().toString(), WELCOME);
    }

    private String answerFor(String content, int turn) {
        String normalized = withoutAccents(content == null ? "" : content).toLowerCase(Locale.ROOT);
        return TOPICS.stream()
                .filter(topic -> topic.keywords().matcher(normalized).find())
                .map(Topic::answer)
                .findFirst()
                .orElseGet(() -> GENERAL_ANSWERS.get(turn % GENERAL_ANSWERS.size()));
    }

    private String withoutAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /**
     * A topic a student may mention and the question that answers it.
     *
     * @param keywords the words that identify the topic
     * @param answer the Socratic question to answer with
     */
    private record Topic(Pattern keywords, String answer) {
    }
}
