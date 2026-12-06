package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.DraftLimits;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** HU107-CA1 · HU47, HU7281, HU79 y H-06: el formato, los topes y la forma de las respuestas del borrador. */
class DraftAnswersTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final ItemVersionRepository itemVersions = mock(ItemVersionRepository.class);

    private final DraftAnswers answers = new DraftAnswers(MAPPER, new DraftLimits(200, 200), itemVersions);

    /** Con el tope del borrador en 60 caracteres, para los rechazos por borrador demasiado grande. */
    private final DraftAnswers capped = new DraftAnswers(MAPPER, new DraftLimits(60, 60), itemVersions);

    private static DraftAnswers.StoredAnswer stored(final long version, final String response) {
        return new DraftAnswers.StoredAnswer(version, MAPPER.readTree(response));
    }

    /** H-06: las versiones existen en la base y son de este tipo. */
    private void givenTypes(final ItemType type, final Long... ids) {
        final List<ItemVersionEntity> found = new ArrayList<>();
        for (final Long id : ids) {
            final ItemVersionEntity version = new ItemVersionEntity();
            version.setId(id);
            version.setType(type);
            found.add(version);
        }
        when(itemVersions.findAllById(any())).thenReturn(found);
    }

    /** H-06: la version 1 es un Cloze como lo guarda el alta: el payload sin subtipos y la clave con ellos. */
    private void givenCloze(final String payload, final String criterion) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(1L);
        version.setType(ItemType.CLOZE);
        version.setPayload(payload);
        version.setCriterion(criterion);
        when(itemVersions.findAllById(any())).thenReturn(List.of(version));
    }

    @Test
    @DisplayName("HU107-CA1 · HU47: sin texto guardado no hay respuestas; con texto se leen con su version")
    void readGivesNoAnswersForNullAndTheStoredOnesOtherwise() {
        assertThat(answers.read(null)).isEmpty();

        final List<DraftAnswers.StoredAnswer> read = answers.read("[{\"item_version_id\":3,\"response\":{\"value\":1}}]");

        assertThat(read).hasSize(1);
        assertThat(read.getFirst().itemVersionId()).isEqualTo(3L);
        assertThat(read.getFirst().response().path("value").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: serializar un borrador que supera el tope da 400 con el tope en el mensaje")
    void serializingADraftOverTheCapIsRejected() {
        final List<DraftAnswers.StoredAnswer> big = List.of(
                stored(1L, "{\"answer\":\"aaaaaaaaaaaaaaaaaaaaaa\"}"), stored(2L, "{\"answer\":\"bbbbbbbbbbbbbbbbbbbbbb\"}"));

        assertThatThrownBy(() -> capped.serialize(big)).isInstanceOfSatisfying(ResponseStatusException.class,
                rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: el borrador supera los 60 caracteres");
                });
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: un borrador dentro del tope se serializa en snake_case")
    void aDraftWithinTheCapIsSerializedInSnakeCase() {
        assertThat(answers.serialize(List.of(stored(1L, "{\"v\":1}"))))
                .isEqualTo("[{\"item_version_id\":1,\"response\":{\"v\":1}}]");
    }

    @Test
    @DisplayName("HU107-CA1 · HU79: el guardado completo con un borrador sobre el tope da 400 y no devuelve nada")
    void replaceAllRejectsADraftOverTheCap() {
        givenTypes(ItemType.OPEN_ANSWER, 1L, 2L);
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, MAPPER.readTree("{\"answer\":\"aaaaaaaaaaaaaaa\"}")),
                new StudentContentResponse.Answer(2L, MAPPER.readTree("{\"answer\":\"bbbbbbbbbbbbbbb\"}"))));

        assertThatThrownBy(() -> capped.replaceAll(request, Set.of(1L, 2L), List.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: el borrador supera los 60 caracteres");
                });
    }

    private static StudentContentResponse.Answer answer(final Long version) {
        return new StudentContentResponse.Answer(version, MAPPER.readTree("{\"answer\":\"x\"}"));
    }

    private static final String MISSING_ANSWERS = "answers: es obligatorio";

    private static final String BAD_VERSION = "answers: version desconocida, ajena, repetida o no presentada";

    static Stream<Arguments> rejectedRequests() {
        return Stream.of(
                Arguments.of("pedido nulo", null, MISSING_ANSWERS),
                Arguments.of("answers nulo", new SaveDraftRequest(null), MISSING_ANSWERS),
                Arguments.of("respuesta nula",
                        new SaveDraftRequest(Arrays.asList(answer(1L), null)), BAD_VERSION),
                Arguments.of("version nula",
                        new SaveDraftRequest(List.of(answer(null))), BAD_VERSION),
                Arguments.of("version ajena",
                        new SaveDraftRequest(List.of(answer(9L))), BAD_VERSION),
                Arguments.of("version repetida",
                        new SaveDraftRequest(List.of(answer(1L), answer(1L))), BAD_VERSION));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedRequests")
    @DisplayName("HU107-CA1 · HU47: el guardado completo rechaza con 400 un pedido sin answers o con una version invalida")
    void replaceAllRejectsMissingAnswersAndInvalidVersions(final String caseName, final SaveDraftRequest request,
            final String reason) {
        givenTypes(ItemType.OPEN_ANSWER, 1L, 2L);

        assertThatThrownBy(() -> answers.replaceAll(request, Set.of(1L, 2L), List.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(reason);
                });
    }

    @Test
    @DisplayName("H-06 - confirmar una version que no existe en la base responde 400 y no guarda nada")
    void normalizeRejectsAVersionThatIsNotInTheDatabase() {
        givenTypes(ItemType.OPEN_ANSWER);

        assertThatThrownBy(() -> answers.normalize(1L, MAPPER.readTree("{\"value\":true}")))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(BAD_VERSION);
                });
    }

    static Stream<Arguments> wrongShapes() {
        return Stream.of(
                Arguments.of("clave desconocida en verdadero/falso", ItemType.TRUE_FALSE, "{\"index\":1}",
                        "answers: la clave index no existe en una pregunta TRUE_FALSE (version 1)"),
                Arguments.of("valor de texto en verdadero/falso", ItemType.TRUE_FALSE, "{\"value\":\"abc\"}",
                        "answers: value tiene que ser verdadero o falso (version 1)"),
                Arguments.of("valor nulo en verdadero/falso", ItemType.TRUE_FALSE, "{\"value\":null}",
                        "answers: value tiene que ser verdadero o falso (version 1)"),
                Arguments.of("clave desconocida en opcion multiple", ItemType.MULTIPLE_CHOICE, "{\"index\":1}",
                        "answers: la clave index no existe en una pregunta MULTIPLE_CHOICE (version 1)"),
                Arguments.of("texto en selected_index", ItemType.MULTIPLE_CHOICE, "{\"selected_index\":\"abc\"}",
                        "answers: selected_index tiene que ser un entero (version 1)"),
                Arguments.of("decimal en selected_index", ItemType.MULTIPLE_CHOICE, "{\"selected_index\":1.5}",
                        "answers: selected_index tiene que ser un entero (version 1)"),
                Arguments.of("nulo en selected_index", ItemType.MULTIPLE_CHOICE, "{\"selected_index\":null}",
                        "answers: selected_index tiene que ser un entero (version 1)"),
                Arguments.of("entero suelto en selected_indexes", ItemType.MULTIPLE_CHOICE, "{\"selected_indexes\":1}",
                        "answers: selected_indexes tiene que ser un arreglo de enteros (version 1)"),
                Arguments.of("texto dentro de selected_indexes", ItemType.MULTIPLE_CHOICE,
                        "{\"selected_indexes\":[0,\"x\"]}",
                        "answers: selected_indexes tiene que ser un arreglo de enteros (version 1)"),
                Arguments.of("texto en lugar de objeto en verdadero/falso", ItemType.TRUE_FALSE, "\"abc\"",
                        "answers: la respuesta tiene que ser un objeto (version 1)"),
                Arguments.of("texto en lugar de objeto en respuesta corta", ItemType.SHORT_ANSWER, "\"abc\"",
                        "answers: la respuesta tiene que ser un objeto (version 1)"),
                Arguments.of("numero en respuesta corta", ItemType.SHORT_ANSWER, "{\"answer\":5}",
                        "answers: answer tiene que ser un texto (version 1)"),
                Arguments.of("clave ajena en respuesta corta", ItemType.SHORT_ANSWER, "{\"value\":\"x\"}",
                        "answers: la clave value no existe en una pregunta SHORT_ANSWER (version 1)"),
                Arguments.of("texto en numerica", ItemType.NUMERIC, "{\"value\":\"3\"}",
                        "answers: value tiene que ser un numero (version 1)"),
                Arguments.of("booleano en calculada", ItemType.CALCULATED, "{\"value\":true}",
                        "answers: value tiene que ser un numero (version 1)"),
                Arguments.of("clave ajena en calculada de opcion multiple", ItemType.CALCULATED_MULTIPLE_CHOICE,
                        "{\"selected_indexes\":[0]}",
                        "answers: la clave selected_indexes no existe en una pregunta CALCULATED_MULTIPLE_CHOICE (version 1)"),
                Arguments.of("texto en lugar de arreglo en ordenar", ItemType.ORDERING, "{\"order\":\"abc\"}",
                        "answers: order tiene que ser un arreglo de textos (version 1)"),
                Arguments.of("numero dentro de ordenar", ItemType.ORDERING, "{\"order\":[\"a\",2]}",
                        "answers: order tiene que ser un arreglo de textos (version 1)"),
                Arguments.of("par sin right", ItemType.MATCHING, "{\"pairs\":[{\"left\":\"a\"}]}",
                        "answers: cada par de pairs tiene que traer left y right (version 1)"),
                Arguments.of("clave ajena dentro de un par", ItemType.MATCHING,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"b\",\"x\":1}]}",
                        "answers: la clave x no existe en un par de pairs (version 1)"),
                Arguments.of("par que no es objeto en emparejamiento aleatorio", ItemType.RANDOM_MATCHING,
                        "{\"pairs\":[\"a\"]}", "answers: cada par de pairs tiene que ser un objeto (version 1)"),
                Arguments.of("indice menor que -1 en palabra perdida", ItemType.MISSING_WORD,
                        "{\"selected_indexes\":[-2]}", "answers: selected_indexes no puede ser menor que -1 (version 1)"),
                Arguments.of("texto en palabra perdida", ItemType.MISSING_WORD, "{\"selected_indexes\":[\"x\"]}",
                        "answers: selected_indexes tiene que ser un arreglo de enteros (version 1)"),
                Arguments.of("texto en lugar de arreglo en palabra perdida", ItemType.MISSING_WORD,
                        "{\"selected_indexes\":-1}", "answers: selected_indexes tiene que ser un arreglo de enteros (version 1)"),
                Arguments.of("respuesta abierta con numero", ItemType.OPEN_ANSWER, "{\"answer\":5}",
                        "answers: answer tiene que ser un texto (version 1)"),
                Arguments.of("respuesta abierta con clave ajena", ItemType.OPEN_ANSWER, "{\"answer\":\"x\",\"otra\":1}",
                        "answers: la clave otra no existe en una pregunta OPEN_ANSWER (version 1)"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wrongShapes")
    @DisplayName("H-06 - una respuesta que no tiene la forma de su tipo se rechaza con 400 antes de guardarse")
    void normalizeRejectsAResponseThatIsNotTheShapeOfItsType(final String caseName, final ItemType type,
            final String response, final String reason) {
        givenTypes(type, 1L);

        assertThatThrownBy(() -> answers.normalize(1L, MAPPER.readTree(response)))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(reason);
                });
    }

    static Stream<Arguments> rightShapes() {
        return Stream.of(
                Arguments.of("verdadero/falso con su booleano", ItemType.TRUE_FALSE, "{\"value\":true}", "{\"value\":true}"),
                Arguments.of("verdadero/falso sin contestar", ItemType.TRUE_FALSE, "{}", "{}"),
                Arguments.of("opcion multiple de una opcion", ItemType.MULTIPLE_CHOICE,
                        "{\"selected_index\":1}", "{\"selected_index\":1}"),
                Arguments.of("opcion multiple de varias opciones", ItemType.MULTIPLE_CHOICE,
                        "{\"selected_indexes\":[0,2]}", "{\"selected_indexes\":[0,2]}"),
                Arguments.of("opcion multiple sin marcar", ItemType.MULTIPLE_CHOICE,
                        "{\"selected_indexes\":[]}", "{\"selected_indexes\":[]}"),
                Arguments.of("opcion multiple con -1 (deseleccionado, como antes de H-06)", ItemType.MULTIPLE_CHOICE,
        "{\"selected_index\":-1}", "{\"selected_index\":-1}"),
Arguments.of("opcion multiple con -1 dentro de selected_indexes", ItemType.MULTIPLE_CHOICE,
        "{\"selected_indexes\":[-1,2]}", "{\"selected_indexes\":[-1,2]}"),
Arguments.of("calculada de opcion multiple con -1", ItemType.CALCULATED_MULTIPLE_CHOICE,
        "{\"selected_index\":-1}", "{\"selected_index\":-1}"),
Arguments.of("opcion multiple con clave en camelCase", ItemType.MULTIPLE_CHOICE,
                        "{\"selectedIndex\":1}", "{\"selected_index\":1}"),
                Arguments.of("respuesta abierta como texto suelto (historico)", ItemType.OPEN_ANSWER,
                        "\"texto suelto\"", "\"texto suelto\""),
                Arguments.of("respuesta corta vacia (el front no recorta)", ItemType.SHORT_ANSWER,
                        "{\"answer\":\"\"}", "{\"answer\":\"\"}"),
                Arguments.of("numerica con decimal", ItemType.NUMERIC, "{\"value\":2.5}", "{\"value\":2.5}"),
                Arguments.of("calculada sin contestar", ItemType.CALCULATED_SIMPLE, "{}", "{}"),
                Arguments.of("calculada de opcion multiple en camelCase", ItemType.CALCULATED_MULTIPLE_CHOICE,
                        "{\"selectedIndex\":2}", "{\"selected_index\":2}"),
                Arguments.of("ordenar con todos los items", ItemType.ORDERING,
                        "{\"order\":[\"b\",\"a\"]}", "{\"order\":[\"b\",\"a\"]}"),
                Arguments.of("emparejamiento parcial", ItemType.MATCHING,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"b\"}]}", "{\"pairs\":[{\"left\":\"a\",\"right\":\"b\"}]}"),
                Arguments.of("palabra perdida con -1 y null sin elegir", ItemType.MISSING_WORD,
                        "{\"selected_indexes\":[-1,null,2]}", "{\"selected_indexes\":[-1,null,2]}"),
                Arguments.of("arrastrar y soltar sin regla aca no se valida", ItemType.DRAG_AND_DROP_MARKERS,
                        "{\"drops\":[{\"marker_index\":0,\"x\":1,\"y\":2}]}",
                        "{\"drops\":[{\"marker_index\":0,\"x\":1,\"y\":2}]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rightShapes")
    @DisplayName("H-06 - una respuesta con la forma de su tipo se guarda normalizada")
    void normalizeKeepsAResponseWithTheShapeOfItsType(final String caseName, final ItemType type,
            final String response, final String expected) {
        givenTypes(type, 1L);

        assertThat(answers.normalize(1L, MAPPER.readTree(response))).isEqualTo(MAPPER.readTree(expected));
    }

    /** H-06: el payload como lo guarda el alta: los huecos no traen el subtipo. */
    private static final String CLOZE_PAYLOAD = "{\"text\":\"a ___ b ___ c ___ d ___\",\"blanks\":["
            + "{\"payload\":{}},{\"payload\":{}},{\"payload\":{}},{\"payload\":{\"options\":[\"A\",\"B\"]}}]}";

    /** H-06: la clave de ese Cloze, con un hueco de cada subtipo que se contesta: aca vive el subtipo. */
    private static final String CLOZE_KEY = "{\"total_points\":100,\"blanks\":["
            + "{\"type\":\"TRUE_FALSE\",\"points\":25,\"criterion\":{\"correct\":true}},"
            + "{\"type\":\"SHORT_ANSWER\",\"points\":25,\"criterion\":{\"answers\":[\"x\"]}},"
            + "{\"type\":\"NUMERIC\",\"points\":25,\"criterion\":{\"value\":1}},"
            + "{\"type\":\"MULTIPLE_CHOICE\",\"points\":25,\"criterion\":{\"correct_index\":0}}]}";

    static Stream<Arguments> validClozeResponses() {
        return Stream.of(
                Arguments.of("solo algunos huecos", "{\"blanks\":[{\"index\":0,\"response\":{\"value\":true}}]}",
                        "{\"blanks\":[{\"index\":0,\"response\":{\"value\":true}}]}"),
                Arguments.of("sin huecos contestados", "{}", "{}"),
                Arguments.of("opcion multiple del hueco con -1",
        "{\"blanks\":[{\"index\":3,\"response\":{\"selected_index\":-1}}]}",
        "{\"blanks\":[{\"index\":3,\"response\":{\"selected_index\":-1}}]}"),
Arguments.of("respuesta corta vacia y opcion multiple en camelCase",
                        "{\"blanks\":[{\"index\":1,\"response\":{\"answer\":\"\"}},"
                                + "{\"index\":3,\"response\":{\"selectedIndex\":1}}]}",
                        "{\"blanks\":[{\"index\":1,\"response\":{\"answer\":\"\"}},"
                                + "{\"index\":3,\"response\":{\"selected_index\":1}}]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validClozeResponses")
    @DisplayName("H-06 - un Cloze parcial o con cada hueco en su forma se guarda normalizado")
    void aClozeResponseWithTheShapeOfEachBlankIsKept(final String caseName, final String response, final String expected) {
        givenCloze(CLOZE_PAYLOAD, CLOZE_KEY);

        assertThat(answers.normalize(1L, MAPPER.readTree(response))).isEqualTo(MAPPER.readTree(expected));
    }

    @Test
    @DisplayName("H-06 - una respuesta identica a la ya guardada pasa sin validar: un borrador con una forma vieja no traba el resto")
    void replaceAllDoesNotRevalidateAnAnswerThatDidNotChange() {
        givenTypes(ItemType.OPEN_ANSWER, 1L, 2L);
        final JsonNode historic = MAPPER.readTree("{\"answer\":\"x\",\"otra\":1}");
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, historic),
                new StudentContentResponse.Answer(2L, MAPPER.readTree("{\"answer\":\"nueva\"}"))));
        final List<DraftAnswers.StoredAnswer> current = List.of(new DraftAnswers.StoredAnswer(1L, historic));

        assertThat(answers.replaceAll(request, Set.of(1L, 2L), current))
                .isEqualTo("[{\"item_version_id\":1,\"response\":{\"answer\":\"x\",\"otra\":1}},"
                        + "{\"item_version_id\":2,\"response\":{\"answer\":\"nueva\"}}]");
    }

    @Test
    @DisplayName("H-06 · HU79 - reconfirmar en el mago la respuesta ya guardada con una forma vieja no se revalida")
    void normalizeWithTheSavedAnswerDoesNotRevalidateIt() {
        givenTypes(ItemType.OPEN_ANSWER, 1L);
        final JsonNode historic = MAPPER.readTree("{\"answer\":\"x\",\"otra\":1}");

        assertThat(answers.normalize(1L, historic, historic)).isEqualTo(historic);
    }

    @Test
    @DisplayName("H-06 · HU79 - en el mago una respuesta distinta de la guardada se valida igual")
    void normalizeWithADifferentSavedAnswerStillValidates() {
        givenTypes(ItemType.OPEN_ANSWER, 1L);
        final JsonNode saved = MAPPER.readTree("{\"answer\":\"x\",\"otra\":1}");

        assertThatThrownBy(() -> answers.normalize(1L, MAPPER.readTree("{\"answer\":\"y\",\"otra\":1}"), saved))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: la clave otra no existe en una pregunta OPEN_ANSWER (version 1)");
                });
    }

    @Test
    @DisplayName("H-06 - una respuesta cambiada respecto de la guardada se valida: la forma vieja no la exime")
    void replaceAllStillValidatesAnAnswerThatChanged() {
        givenTypes(ItemType.OPEN_ANSWER, 1L);
        final List<DraftAnswers.StoredAnswer> current = List.of(stored(1L, "{\"answer\":\"x\",\"otra\":1}"));
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, MAPPER.readTree("{\"answer\":\"y\",\"otra\":1}"))));

        assertThatThrownBy(() -> answers.replaceAll(request, Set.of(1L), current))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: la clave otra no existe en una pregunta OPEN_ANSWER (version 1)");
                });
    }

    @Test
    @DisplayName("H-06 - una respuesta nueva con la forma mal sigue rechazada aunque haya otra guardada de otra version")
    void replaceAllValidatesANewAnswerNextToStoredOnes() {
        givenTypes(ItemType.TRUE_FALSE, 1L, 2L);
        final List<DraftAnswers.StoredAnswer> current = List.of(stored(1L, "{\"value\":true}"));
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, MAPPER.readTree("{\"value\":true}")),
                new StudentContentResponse.Answer(2L, MAPPER.readTree("{\"value\":\"si\"}"))));

        assertThatThrownBy(() -> answers.replaceAll(request, Set.of(1L, 2L), current))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected ->
                        assertThat(rejected.getReason()).isEqualTo("answers: value tiene que ser verdadero o falso (version 2)"));
    }

    /**
     * H-06: lo que el front emite hoy, tal cual, relevado sobre {@code origin/develop} del front. Las claves llegan
     * en camelCase y se guardan en snake_case. La carpeta es
     * {@code src/app/features/challenges/theoretical-challenges/ui/theory-question-answer/}; el arcade usa el mismo
     * componente ({@code ui/arcade-walkway/arcade-question-dialog.component.ts} lo incrusta), asi que no arma otras
     * respuestas. "Deseleccionar" (repetir el clic, Espacio, vaciar un campo) deja la respuesta en {@code undefined}
     * y {@code pages/attempt-page/attempt-page.component.ts} (flush del autoguardado) la saca del pedido: no viaja
     * un {@code -1}.
     */
    static Stream<Arguments> frontShapes() {
        return Stream.of(
                // theory-question-answer.component.ts: chooseOption (opcion unica) y toggleOption (varias).
                Arguments.of("MC opcion unica", ItemType.MULTIPLE_CHOICE, "{\"selectedIndex\":2}", "{\"selected_index\":2}"),
                Arguments.of("MC varias opciones", ItemType.MULTIPLE_CHOICE, "{\"selectedIndexes\":[0,2]}",
                        "{\"selected_indexes\":[0,2]}"),
                Arguments.of("MC una sola opcion tildada de varias", ItemType.MULTIPLE_CHOICE, "{\"selectedIndexes\":[1]}",
                        "{\"selected_indexes\":[1]}"),
                // theory-question-answer.component.ts: chooseTrueFalse.
                Arguments.of("V/F verdadero", ItemType.TRUE_FALSE, "{\"value\":true}", "{\"value\":true}"),
                Arguments.of("V/F falso", ItemType.TRUE_FALSE, "{\"value\":false}", "{\"value\":false}"),
                // theory-question-answer.component.ts: el campo de respuesta corta hace response.set({ answer }), sin recortar.
                Arguments.of("respuesta corta con texto", ItemType.SHORT_ANSWER, "{\"answer\":\"JVM\"}", "{\"answer\":\"JVM\"}"),
                Arguments.of("respuesta corta con solo espacios", ItemType.SHORT_ANSWER, "{\"answer\":\"  \"}",
                        "{\"answer\":\"  \"}"),
                // theory-question-answer.component.ts: setOpenAnswer.
                Arguments.of("abierta", ItemType.OPEN_ANSWER, "{\"answer\":\"un texto largo\"}", "{\"answer\":\"un texto largo\"}"),
                // theory-question-answer.component.ts: setNumber, un numero finito (entero, decimal o negativo).
                Arguments.of("numerica entera", ItemType.NUMERIC, "{\"value\":42}", "{\"value\":42}"),
                Arguments.of("numerica decimal negativa", ItemType.NUMERIC, "{\"value\":-3.5}", "{\"value\":-3.5}"),
                Arguments.of("calculada", ItemType.CALCULATED, "{\"value\":12.25}", "{\"value\":12.25}"),
                Arguments.of("calculada simple", ItemType.CALCULATED_SIMPLE, "{\"value\":7}", "{\"value\":7}"),
                // theory-question-answer.component.ts: chooseOption, la opcion calculada se contesta por posicion.
                Arguments.of("calculada de opcion multiple", ItemType.CALCULATED_MULTIPLE_CHOICE, "{\"selectedIndex\":1}",
                        "{\"selected_index\":1}"),
                // theory-question-answer.component.ts: confirmOrder y reorder, siempre con todos los elementos.
                Arguments.of("ordenar", ItemType.ORDERING, "{\"order\":[\"b\",\"a\",\"c\"]}", "{\"order\":[\"b\",\"a\",\"c\"]}"),
                // theory-question-answer.models.ts: withPair, parcial, y {pairs: []} al quitar el ultimo par.
                Arguments.of("emparejar parcial", ItemType.MATCHING, "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}",
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"}]}"),
                Arguments.of("emparejar sin ningun par", ItemType.MATCHING, "{\"pairs\":[]}", "{\"pairs\":[]}"),
                Arguments.of("emparejamiento aleatorio", ItemType.RANDOM_MATCHING,
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"2\"}]}",
                        "{\"pairs\":[{\"left\":\"a\",\"right\":\"1\"},{\"left\":\"b\",\"right\":\"2\"}]}"),
                // theory-question-answer.models.ts: withGap, un valor por hueco y -1 el que falta elegir.
                Arguments.of("palabra perdida a medias", ItemType.MISSING_WORD, "{\"selectedIndexes\":[-1,1,-1]}",
                        "{\"selected_indexes\":[-1,1,-1]}"),
                Arguments.of("palabra perdida completa", ItemType.MISSING_WORD, "{\"selectedIndexes\":[0,1,2]}",
                        "{\"selected_indexes\":[0,1,2]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontShapes")
    @DisplayName("H-06 - cada forma que emite hoy el front se guarda sin 400")
    void everyShapeTheFrontEmitsIsKept(final String caseName, final ItemType type, final String sent, final String expected) {
        givenTypes(type, 1L);

        assertThat(answers.normalize(1L, MAPPER.readTree(sent))).isEqualTo(MAPPER.readTree(expected));
    }

    /**
     * H-06: las respuestas de Cloze del front, de {@code theory-question-answer.models.ts} (withClozeBlank, que ordena
     * por indice y saca el hueco vacio) y de {@code theory-question-answer.component.ts} (chooseClozeOption,
     * chooseClozeBoolean, setClozeText, setClozeNumber). La clave es CLOZE_KEY: hueco 0 = V/F, 1 = respuesta corta,
     * 2 = numerico, 3 = opcion multiple.
     */
    static Stream<Arguments> frontClozeShapes() {
        return Stream.of(
                Arguments.of("un solo hueco de opcion multiple", "{\"blanks\":[{\"index\":3,\"response\":{\"selectedIndex\":1}}]}",
                        "{\"blanks\":[{\"index\":3,\"response\":{\"selected_index\":1}}]}"),
                Arguments.of("los cuatro subtipos, en orden",
                        "{\"blanks\":[{\"index\":0,\"response\":{\"value\":false}},{\"index\":1,\"response\":{\"answer\":\"x\"}},"
                                + "{\"index\":2,\"response\":{\"value\":3.5}},{\"index\":3,\"response\":{\"selectedIndex\":0}}]}",
                        "{\"blanks\":[{\"index\":0,\"response\":{\"value\":false}},{\"index\":1,\"response\":{\"answer\":\"x\"}},"
                                + "{\"index\":2,\"response\":{\"value\":3.5}},{\"index\":3,\"response\":{\"selected_index\":0}}]}"),
                Arguments.of("huecos salteados (el vacio sale de la lista)",
                        "{\"blanks\":[{\"index\":1,\"response\":{\"answer\":\"x\"}},{\"index\":3,\"response\":{\"selectedIndex\":1}}]}",
                        "{\"blanks\":[{\"index\":1,\"response\":{\"answer\":\"x\"}},{\"index\":3,\"response\":{\"selected_index\":1}}]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontClozeShapes")
    @DisplayName("H-06 - cada forma de Cloze que emite hoy el front se guarda, con el subtipo tomado de la clave")
    void everyClozeShapeTheFrontEmitsIsKept(final String caseName, final String sent, final String expected) {
        givenCloze(CLOZE_PAYLOAD, CLOZE_KEY);

        assertThat(answers.normalize(1L, MAPPER.readTree(sent))).isEqualTo(MAPPER.readTree(expected));
    }

    @Test
    @DisplayName("H-06 - un Cloze real: el subtipo sale de la clave y el payload guardado no lo trae")
    void aClozeTakesTheBlankSubtypeFromTheKeyNotFromThePayload() {
        givenCloze(CLOZE_PAYLOAD, CLOZE_KEY);

        assertThat(MAPPER.readTree(CLOZE_PAYLOAD).path("blanks").get(0).has("type")).isFalse();
        assertThat(answers.normalize(1L, MAPPER.readTree("{\"blanks\":[{\"index\":0,\"response\":{\"value\":true}}]}")))
                .isEqualTo(MAPPER.readTree("{\"blanks\":[{\"index\":0,\"response\":{\"value\":true}}]}"));
    }

    static Stream<Arguments> wrongClozeResponses() {
        return Stream.of(
                Arguments.of("indice fuera de rango", "{\"blanks\":[{\"index\":4,\"response\":{\"value\":true}}]}",
                        "answers: blanks.index tiene que ser un hueco de la pregunta, desde 0 hasta 3 (version 1)"),
                Arguments.of("indice negativo", "{\"blanks\":[{\"index\":-1,\"response\":{\"value\":true}}]}",
                        "answers: blanks.index tiene que ser un hueco de la pregunta, desde 0 hasta 3 (version 1)"),
                Arguments.of("hueco repetido", "{\"blanks\":[{\"index\":0,\"response\":{\"value\":true}},"
                        + "{\"index\":0,\"response\":{\"value\":false}}]}",
                        "answers: blanks.index 0 viene repetido (version 1)"),
                Arguments.of("booleano en texto de verdadero/falso", "{\"blanks\":[{\"index\":0,\"response\":{\"value\":\"true\"}}]}",
                        "answers: hueco 0: value tiene que ser verdadero o falso (version 1)"),
                Arguments.of("texto en numerico", "{\"blanks\":[{\"index\":2,\"response\":{\"value\":\"3\"}}]}",
                        "answers: hueco 2: value tiene que ser un numero (version 1)"),
                Arguments.of("numero en respuesta corta", "{\"blanks\":[{\"index\":1,\"response\":{\"answer\":5}}]}",
                        "answers: hueco 1: answer tiene que ser un texto (version 1)"),
                Arguments.of("hueco sin response", "{\"blanks\":[{\"index\":0}]}",
                        "answers: el hueco 0 no trae response (version 1)"),
                Arguments.of("clave ajena dentro de un hueco", "{\"blanks\":[{\"index\":0,\"response\":{\"value\":true},\"x\":1}]}",
                        "answers: la clave x no existe en un elemento de blanks (version 1)"),
                Arguments.of("blanks que no es arreglo", "{\"blanks\":{}}",
                        "answers: blanks tiene que ser un arreglo de huecos (version 1)"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wrongClozeResponses")
    @DisplayName("H-06 - un Cloze con un hueco mal indexado o con una respuesta de otro subtipo se rechaza con 400")
    void aClozeResponseWithAWrongBlankIsRejected(final String caseName, final String response, final String reason) {
        givenCloze(CLOZE_PAYLOAD, CLOZE_KEY);

        assertThatThrownBy(() -> answers.normalize(1L, MAPPER.readTree(response)))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(reason);
                });
    }

    @Test
    @DisplayName("H-06 - un hueco de un subtipo que no se contesta se rechaza con 400")
    void aClozeBlankOfAnUnanswerableSubtypeIsRejected() {
        givenCloze("{\"text\":\"a ___\",\"blanks\":[{\"payload\":{}}]}",
                "{\"total_points\":100,\"blanks\":[{\"type\":\"DRAG_AND_DROP_MARKERS\",\"points\":100}]}");

        assertThatThrownBy(() -> answers.normalize(1L, MAPPER.readTree("{\"blanks\":[{\"index\":0,\"response\":{}}]}")))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: el hueco 0 tiene un subtipo que no se contesta (version 1)");
                });
    }

    @Test
    @DisplayName("H-06 - un guardado con una respuesta mal formada da 400 y no devuelve un borrador a medias")
    void replaceAllWithABadShapeReturnsNoDraft() {
        givenTypes(ItemType.TRUE_FALSE, 1L, 2L);
        final SaveDraftRequest request = new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(1L, MAPPER.readTree("{\"value\":true}")),
                new StudentContentResponse.Answer(2L, MAPPER.readTree("{\"value\":\"si\"}"))));

        assertThatThrownBy(() -> answers.replaceAll(request, Set.of(1L, 2L), List.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: value tiene que ser verdadero o falso (version 2)");
                });
    }

    @Test
    @DisplayName("H-06 - dos claves que colisionan al normalizar siguen dando 400 en el guardado y en la confirmacion")
    void aKeyCollisionIsStillRejected() {
        givenTypes(ItemType.MULTIPLE_CHOICE, 1L);
        final JsonNode colliding = MAPPER.readTree("{\"selectedIndex\":1,\"selected_index\":2}");

        assertThatThrownBy(() -> answers.normalize(1L, colliding))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("answers: la respuesta contiene claves que colisionan");
                });
    }
}
