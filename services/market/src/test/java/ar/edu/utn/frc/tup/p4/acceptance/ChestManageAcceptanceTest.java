package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end acceptance of the professor's chest management (US-12002 T07, Taiga
 * #12011): criteria CA1 to CA5 and BDD 1 to 3 over real HTTP, through the gateway
 * identity filter, {@code @PreAuthorize}, the services and the database, with real
 * course offers. The application, the Cursos stub, the cleanup and the shared
 * helpers live in {@link ChestAcceptanceSupport}.
 * {@link ChestManageAcceptancePostgresTest} runs the same scenarios on PostgreSQL.
 */
@DisplayName("US-12002 T07: gestión de cofres de punta a punta")
class ChestManageAcceptanceTest extends ChestAcceptanceSupport {

    private static final int RACERS = 8;

    private static final long RACE_TIMEOUT_SECONDS = 30;

    // ------------------------------------------------------------------ CA1

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "nombre en blanco | {\"name\": \" \", \"coin_price\": 100, \"prizes\": [PRIZE]} | name",
        "precio 0 | {\"name\": \"Cofre\", \"coin_price\": 0, \"prizes\": [PRIZE]} | coinPrice",
        "premios nulos | {\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": null} | prizes",
        "límite sin período | {\"name\": \"Cofre\", \"coin_price\": 100, \"purchase_limit\": {\"max_per_student\": 2},"
                + " \"prizes\": [PRIZE]} | purchaseLimit.period",
        "campo desconocido | {\"name\": \"Cofre\", \"coin_price\": 100, \"publish\": true, \"prizes\": [PRIZE]} | publish",
        "entero no exacto | {\"name\": \"Cofre\", \"coin_price\": 100.5, \"prizes\": [PRIZE]} | coinPrice",
        "forma fuera de rango | {\"name\": \"Cofre\", \"coin_price\": 100, \"icon_shape\": 7, \"prizes\": [PRIZE]}"
                + " | icon_shape",
        "forma no entera | {\"name\": \"Cofre\", \"coin_price\": 100, \"icon_shape\": 2.5, \"prizes\": [PRIZE]}"
                + " | iconShape",
        "color desconocido | {\"name\": \"Cofre\", \"coin_price\": 100, \"icon_variant\": \"gold\", \"prizes\": [PRIZE]}"
                + " | icon_variant"
    })
    @DisplayName("CA1: cada validación responde 400 con el campo y no guarda nada")
    void invalidBodies_should_beFieldErrors_andSaveNothing(String name, String body, String field) {
        String course = course("ca1");
        Long shield = shield(course, 40);

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course),
                body.replace("PRIZE", prize(shield)), as(PROFESSOR_ROLE, PROFESSOR));

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(400);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .isTrue();
        assertThat(errorFields(response)).contains(field);
        assertThat(chestsOf(course)).isEmpty();
    }

    // ------------------------------------------------------------------ CA2

    @Test
    @DisplayName("CA2: un premio de XP y uno de monedas sin cantidad responden 400 y no se guarda nada")
    void xpAndCoinsWithoutAmount_should_beRejected() {
        String course = course("ca2");

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course),
                "{\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": [{\"reward_kind\": \"COINS\"},"
                        + " {\"reward_kind\": \"XP\"}]}", as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).contains("prizes[0].coin_amount", "prizes[1].xp_amount");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("DEC-035 H6: con el flag apagado, un premio de monedas responde 400 en su clase")
    void coinsPrize_should_beRejected_whileTheFlagIsOff() {
        String course = course("coins-off");

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course),
                "{\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": [{\"reward_kind\": \"COINS\","
                        + " \"coin_amount\": 50}]}", as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).containsExactly("prizes[0].reward_kind");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("DEC-035 H6: con el flag apagado, un premio de XP completo responde 400 en su clase")
    void xpPrize_should_beRejected_whileTheFlagIsOff() {
        String course = course("xp-off");

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course),
                "{\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": [{\"reward_kind\": \"XP\","
                        + " \"xp_amount\": 50, \"rarity\": \"RARE\"}]}", as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).containsExactly("prizes[0].reward_kind");
        assertThat(chestsOf(course)).isEmpty();
    }

    // ------------------------------------------------------------------ CA3

    @Test
    @DisplayName("CA3: crear y editar el cofre no descuentan stock de la oferta")
    void creatingAndEditing_should_notConsumeStock() {
        String course = course("ca3");
        Long shield = shield(course, 40);
        Long other = shield(course, 120);

        JsonNode created = body(created(course, chestBody("Cofre", 100, prize(shield))));
        ResponseEntity<String> edited = send(HttpMethod.PUT, chest(course, id(created)),
                chestBody("Cofre", 100, created.path("version").asLong(), prize(shield), prize(other)),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertThat(edited.getStatusCode().value()).as("body %s", edited.getBody()).isEqualTo(200);
        for (Long offerId : List.of(shield, other)) {
            CourseCatalogOfferEntity offer = offerRepository.findById(offerId).orElseThrow();
            assertThat(offer.getAvailableStock()).as("available stock of %s", offerId).isEqualTo(5);
            assertThat(offer.getTotalStock()).as("total stock of %s", offerId).isEqualTo(5);
        }
    }

    @Test
    @DisplayName("CA3 / BDD 3: el cofre publicado conserva su copia aunque la oferta se edite, se desactive y se borre")
    void publishedChest_should_keepItsCopy_whenTheOfferIsEditedDeactivatedAndDeleted() {
        String course = course("bdd3");
        Long shield = shield(course, 40);
        long chestId = id(body(created(course, chestBody("Cofre", 100, prize(shield)))));
        assertThat(send(HttpMethod.POST, chest(course, chestId) + "/publish", null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(200);

        changeOffer(shield, offer -> {
            offer.setCoinPrice(90);
            offer.setCharges(5);
        });
        assertFrozenCopy(course, chestId);
        changeOffer(shield, offer -> offer.setActive(false));
        assertFrozenCopy(course, chestId);
        changeOffer(shield, offer -> offer.setDeleted(true));
        assertFrozenCopy(course, chestId);
    }

    // ------------------------------------------------------------------ CA4

    @Test
    @DisplayName("CA4 / BDD 1: dos escudos y una vida sin rarezas quedan en borrador con valores por defecto y rarezas sugeridas")
    void twoShieldsAndALife_should_beADraftWithDefaultsAndSuggestedRarities() {
        String course = course("bdd1");
        Long shieldA = shield(course, 40);
        Long shieldB = shield(course, 120);
        Long life = life(course, 100);

        JsonNode chest = body(created(course, chestBody("Cofre de bronce", 100, prize(shieldA), prize(shieldB),
                prize(life))));

        assertThat(chest.path("status").asText()).isEqualTo("DRAFT");
        assertThat(chest.path("show_probabilities").asBoolean()).isTrue();
        JsonNode weights = chest.path("rarity_weights");
        assertThat(List.of(weights.path("common").asInt(), weights.path("rare").asInt(), weights.path("epic").asInt(),
                weights.path("legendary").asInt())).containsExactly(60, 25, 12, 3);
        List<String> rarities = new ArrayList<>();
        for (JsonNode prize : chest.path("prizes")) {
            rarities.add(prize.path("rarity").asText());
            assertThat(prize.path("suggested_rarity").asText()).isEqualTo(prize.path("rarity").asText());
            assertThat(prize.path("probability").isNumber()).as("probability of %s", prize).isTrue();
        }
        assertThat(rarities).containsExactly("COMMON", "RARE", "RARE");
        assertThat(chest.path("version").asLong()).isZero();
    }

    @Test
    @DisplayName("CA4 / BDD 2: un premio que vale más que el cofre se guarda con un aviso")
    void prizeWorthMoreThanTheChest_should_beSavedWithAWarning() {
        String course = course("bdd2");
        Long expensive = shield(course, 150);

        JsonNode created = body(created(course, chestBody("Cofre", 100, prize(expensive))));
        JsonNode read = body(send(HttpMethod.GET, chest(course, id(created)), null, as(PROFESSOR_ROLE, PROFESSOR)));

        for (JsonNode chest : List.of(created, read)) {
            List<String> codes = new ArrayList<>();
            chest.path("warnings").forEach(warning -> codes.add(warning.path("code").asText()));
            assertThat(codes).contains("PRIZE_WORTH_MORE_THAN_CHEST");
        }
        assertThat(chestsOf(course)).hasSize(1);
    }

    // ------------------------------------------------------------------ CA5

    @Test
    @DisplayName("CA5: un alumno y un docente no asignado reciben 403 y no se guarda nada")
    void studentAndUnassignedProfessor_should_beForbidden_andSaveNothing() {
        String course = course("ca5-403");
        Long shield = shield(course, 40);
        String body = chestBody("Cofre", 100, prize(shield));

        assertProblem(send(HttpMethod.POST, chests(course), body, as("STUDENT", "student-chest")),
                403, "access-denied");
        assertProblem(send(HttpMethod.GET, chests(course), null, as("STUDENT", "student-chest")),
                403, "access-denied");
        assertProblem(send(HttpMethod.POST, chests(course), body,
                as(PROFESSOR_ROLE, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)), 403, "professor-not-assigned");
        assertProblem(send(HttpMethod.GET, chests(course), null,
                as(PROFESSOR_ROLE, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)), 403, "professor-not-assigned");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("CA5: un cofre de otro curso o descartado responde 404 en cada operación y no cambia")
    void chestOfAnotherCourseOrDiscarded_should_beNotFound_inEveryOperation() {
        String courseA = course("ca5-a");
        String courseB = course("ca5-b");
        Long shieldA = shield(courseA, 40);
        Long shieldB = shield(courseB, 40);
        JsonNode foreign = body(created(courseB, chestBody("Cofre B", 100, prize(shieldB))));
        long discarded = id(body(created(courseA, chestBody("Borrador A", 100, prize(shieldA)))));
        assertThat(send(HttpMethod.DELETE, chest(courseA, discarded), null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(204);

        for (long chestId : List.of(id(foreign), discarded)) {
            String path = chest(courseA, chestId);
            String edit = chestBody("Editado", 100, 0L, prize(shieldA));
            assertProblem(send(HttpMethod.GET, path, null, as(PROFESSOR_ROLE, PROFESSOR)), 404, CHEST_NOT_FOUND);
            assertProblem(send(HttpMethod.PUT, path, edit, as(PROFESSOR_ROLE, PROFESSOR)), 404, CHEST_NOT_FOUND);
            assertProblem(send(HttpMethod.POST, path + "/publish", null, as(PROFESSOR_ROLE, PROFESSOR)),
                    404, CHEST_NOT_FOUND);
            assertProblem(send(HttpMethod.POST, path + "/deactivate", null, as(PROFESSOR_ROLE, PROFESSOR)),
                    404, CHEST_NOT_FOUND);
            assertProblem(send(HttpMethod.DELETE, path, null, as(PROFESSOR_ROLE, PROFESSOR)), 404, CHEST_NOT_FOUND);
        }

        JsonNode foreignAfter = body(send(HttpMethod.GET, chest(courseB, id(foreign)), null,
                as(PROFESSOR_ROLE, PROFESSOR)));
        assertThat(foreignAfter.path("status").asText()).isEqualTo("DRAFT");
        assertThat(foreignAfter.path("name").asText()).isEqualTo("Cofre B");
        assertThat(foreignAfter.path("version").asLong()).isEqualTo(foreign.path("version").asLong());
        assertProblem(send(HttpMethod.GET, chest(courseA, discarded), null, as(PROFESSOR_ROLE, PROFESSOR)),
                404, CHEST_NOT_FOUND);
    }

    // ------------------------------------------------------------------ name search (US-14145, Task #14157)

    @Test
    @DisplayName("Búsqueda: search filtra por nombre sin mayúsculas ni acentos, con status y paginado, solo en el curso")
    void search_should_filterByName_withStatusAndPaging_onlyInTheCourse() {
        String course = course("search");
        String other = course("search-other");
        Long shield = shield(course, 40);
        Long otherShield = shield(other, 40);
        Consumer<HttpHeaders> professor = as(PROFESSOR_ROLE, PROFESSOR);
        long first = id(body(created(course, chestBody("Práctica uno", 100, prize(shield)))));
        long second = id(body(created(course, chestBody("Practica dos", 100, prize(shield)))));
        long third = id(body(created(course, chestBody("PRÁCTICA tres", 100, prize(shield)))));
        created(course, chestBody("Teoría", 100, prize(shield)));
        long discarded = id(body(created(course, chestBody("Práctica borrada", 100, prize(shield)))));
        assertThat(send(HttpMethod.DELETE, chest(course, discarded), null, professor).getStatusCode().value())
                .isEqualTo(204);
        created(other, chestBody("Práctica ajena", 100, prize(otherShield)));
        body(send(HttpMethod.POST, chest(course, second) + "/publish", null, professor));

        JsonNode all = body(send(HttpMethod.GET, chests(course) + "?search=practica", null, professor));
        JsonNode drafts = body(send(HttpMethod.GET, chests(course) + "?status=DRAFT&search=PRÁCTICA", null,
                professor));
        JsonNode last = body(send(HttpMethod.GET, chests(course) + "?search=Práctica&size=2&page=1", null,
                professor));
        JsonNode beyond = body(send(HttpMethod.GET, chests(course) + "?search=Práctica&size=2&page=2", null,
                professor));

        assertThat(all.path("content").findValuesAsText("chest_id")).containsExactly(
                String.valueOf(second), String.valueOf(third), String.valueOf(first));
        assertThat(all.path("page").path("total_elements").asLong()).isEqualTo(3);
        assertThat(drafts.path("content").findValuesAsText("chest_id")).containsExactly(
                String.valueOf(third), String.valueOf(first));
        assertThat(last.path("content").findValuesAsText("chest_id")).containsExactly(String.valueOf(first));
        assertThat(last.path("page").path("total_pages").asLong()).isEqualTo(2);
        assertThat(beyond.path("content")).isEmpty();
        assertThat(beyond.path("page").path("total_elements").asLong()).isEqualTo(3);
    }

    @Test
    @DisplayName("Búsqueda: un carácter nulo en search se ignora y no rompe la consulta")
    void searchWithANul_should_ignoreIt() {
        String course = course("search-nul");
        Long shield = shield(course, 40);
        Consumer<HttpHeaders> professor = as(PROFESSOR_ROLE, PROFESSOR);
        long gold = id(body(created(course, chestBody("Cofre de oro", 100, prize(shield)))));
        created(course, chestBody("Plata", 100, prize(shield)));

        JsonNode only = body(send(HttpMethod.GET, chests(course) + "?search=\u0000", null, professor));
        JsonNode inside = body(send(HttpMethod.GET, chests(course) + "?search=co\u0000fre", null, professor));

        assertThat(only.path("page").path("total_elements").asLong()).isEqualTo(2);
        assertThat(inside.path("content").findValuesAsText("chest_id")).containsExactly(String.valueOf(gold));
    }

    @Test
    @DisplayName("Búsqueda: search de más de 100 caracteres responde 400 en el campo search")
    void searchLongerThan100_should_be400_onTheSearchField() {
        ResponseEntity<String> response = send(HttpMethod.GET, chests(course("search-long")) + "?search="
                + "a".repeat(101), null, as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
        assertThat(read(response).path("errors").get(0).path("field").asText()).isEqualTo("search");
        assertThat(read(response).path("errors").get(0).path("code").asText()).isEqualTo("VALIDATION_TOO_LONG");
    }

    @Test
    @DisplayName("Búsqueda: search figura en OpenAPI como parámetro opcional de hasta 100 caracteres")
    void openApi_should_documentTheSearchParameter() {
        JsonNode list = body(send(HttpMethod.GET, "/api/market/v3/api-docs", null, as(PROFESSOR_ROLE, PROFESSOR)))
                .path("paths").path("/api/market/courses/{courseId}/chests").path("get");
        JsonNode search = null;
        for (JsonNode parameter : list.path("parameters")) {
            if ("search".equals(parameter.path("name").asText())) {
                search = parameter;
            }
        }

        assertThat(search).as("search parameter in %s", list.path("parameters")).isNotNull();
        assertThat(search.path("in").asText()).isEqualTo("query");
        assertThat(search.path("required").asBoolean(false)).isFalse();
        assertThat(search.path("schema").path("type").asText()).isEqualTo("string");
        assertThat(search.path("schema").path("maxLength").asInt()).isEqualTo(100);
        assertThat(list.path("responses").path("400").path("description").asText()).contains("search");
        assertThat(list.path("description").asText()).contains("del último editado al primero");
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    @DisplayName("El ícono se elige al crear, cambia aunque el cofre esté publicado y se conserva si se omite")
    void icon_should_followTheRequest_and_beKeptWhenOmitted() {
        String course = course("icon");
        Long shield = shield(course, 40);
        Consumer<HttpHeaders> professor = as(PROFESSOR_ROLE, PROFESSOR);

        JsonNode created = body(created(course, withIcon(chestBody("Cofre", 100, prize(shield)), 2, "azure")));
        String path = chest(course, id(created));
        long version = body(send(HttpMethod.POST, path + "/publish", null, professor)).path("version").asLong();
        JsonNode changed = body(send(HttpMethod.PUT, path,
                withIcon(chestBody("Cofre", 100, version, prize(shield)), 6, "crimson"), professor));
        JsonNode stored = body(send(HttpMethod.GET, path, null, professor));
        JsonNode omitted = body(send(HttpMethod.PUT, path,
                chestBody("Cofre", 100, changed.path("version").asLong(), prize(shield)), professor));

        assertThat(created.path("icon_shape").asInt()).isEqualTo(2);
        assertThat(created.path("icon_variant").asText()).isEqualTo("azure");
        assertThat(stored.path("icon_shape").asInt()).isEqualTo(6);
        assertThat(stored.path("icon_variant").asText()).isEqualTo("crimson");
        assertThat(omitted.path("icon_shape").asInt()).isEqualTo(6);
        assertThat(omitted.path("icon_variant").asText()).isEqualTo("crimson");
    }

    @Test
    @DisplayName("Un tono libre #rrggbb se guarda y se devuelve en el cofre")
    void freeTint_should_beStoredAndReturned() {
        String course = course("tint");
        Long shield = shield(course, 40);

        JsonNode created = body(created(course, withIcon(chestBody("Cofre", 100, prize(shield)), 3, "#a1b2c3")));

        assertThat(created.path("icon_shape").asInt()).isEqualTo(3);
        assertThat(created.path("icon_variant").asText()).isEqualTo("#a1b2c3");
    }

    @Test
    @DisplayName("El ciclo completo funciona por HTTP: crear, leer, editar, publicar, desactivar, reactivar, listar y descartar")
    void lifecycle_should_workOverHttp() {
        String course = course("life");
        Long shield = shield(course, 40);
        Long other = shield(course, 120);
        Consumer<HttpHeaders> professor = as(PROFESSOR_ROLE, PROFESSOR);

        JsonNode created = body(created(course, chestBody("Cofre", 100, prize(shield))));
        String path = chest(course, id(created));
        assertThat(body(send(HttpMethod.GET, path, null, professor)).path("version").asLong()).isZero();
        JsonNode edited = body(send(HttpMethod.PUT, path,
                chestBody("Cofre editado", 120, 0L, prize(shield), prize(other)), professor));
        JsonNode published = body(send(HttpMethod.POST, path + "/publish", null, professor));
        JsonNode deactivated = body(send(HttpMethod.POST, path + "/deactivate", null, professor));
        JsonNode reactivated = body(send(HttpMethod.POST, path + "/publish", null, professor));

        assertThat(edited.path("name").asText()).isEqualTo("Cofre editado");
        assertThat(edited.path("prizes")).hasSize(2);
        assertThat(List.of(published.path("status").asText(), deactivated.path("status").asText(),
                reactivated.path("status").asText())).containsExactly("PUBLISHED", "DEACTIVATED", "PUBLISHED");
        assertThat(List.of(edited.path("version").asLong(), published.path("version").asLong(),
                deactivated.path("version").asLong(), reactivated.path("version").asLong()))
                .isSorted().doesNotHaveDuplicates();

        long draft = id(body(created(course, chestBody("Borrador", 100, prize(shield)))));
        assertThat(send(HttpMethod.DELETE, chest(course, draft), null, professor).getStatusCode().value())
                .isEqualTo(204);
        assertProblem(send(HttpMethod.GET, chest(course, draft), null, professor), 404, CHEST_NOT_FOUND);

        JsonNode listing = body(send(HttpMethod.GET, chests(course), null, professor));
        assertThat(listing.path("content")).hasSize(1);
        assertThat(listing.path("content").path(0).path("chest_id").asLong()).isEqualTo(id(created));
        assertThat(listing.path("content").path(0).path("status").asText()).isEqualTo("PUBLISHED");
        assertThat(listing.path("page").path("total_elements").asLong()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ concurrency

    @RepeatedTest(3)
    @DisplayName("Ocho docentes editan a la vez con la misma versión: gana uno y los demás reciben 409")
    void eightProfessorsEditingTheSameVersion_should_haveExactlyOneWinner() throws InterruptedException {
        String course = course("race");
        Long shieldA = shield(course, 40);
        Long shieldB = shield(course, 120);
        JsonNode draft = body(created(course, chestBody("Cofre", 100, prize(shieldA))));
        long version = draft.path("version").asLong();
        String path = chest(course, id(draft));

        List<ResponseEntity<String>> answers = race(RACERS, racer -> send(HttpMethod.PUT, path,
                chestBody("Carrera " + racer, 100 + racer, version,
                        racer % 2 == 0 ? new String[] {prize(shieldA), prize(shieldB)}
                                : new String[] {prize(shieldB), prize(shieldA)}),
                as(PROFESSOR_ROLE, "prof-chest-race-" + racer)));

        List<ResponseEntity<String>> winners = answers.stream()
                .filter(answer -> answer.getStatusCode().value() == 200).toList();
        assertThat(winners).as("answers %s", answers).hasSize(1);
        for (ResponseEntity<String> answer : answers) {
            if (answer.getStatusCode().value() != 200) {
                assertProblem(answer, 409, "chest-version-conflict");
                JsonNode current = read(answer).path("params").path("currentVersion");
                assertThat(current.isMissingNode() || current.isNull() || current.asLong() == version + 1)
                        .as("currentVersion of %s", answer.getBody()).isTrue();
            }
        }
        JsonNode winner = read(winners.get(0));
        JsonNode stored = body(send(HttpMethod.GET, path, null, as(PROFESSOR_ROLE, PROFESSOR)));
        assertThat(stored.path("version").asLong()).isEqualTo(version + 1);
        assertThat(stored.path("name").asText()).isEqualTo(winner.path("name").asText());
        assertThat(stored.path("coin_price").asInt()).isEqualTo(winner.path("coin_price").asInt());
        assertThat(sourceOffers(stored)).isEqualTo(sourceOffers(winner));
        assertThat(prizesOf(id(draft))).extracting(ChestRewardEntity::getSourceOfferId)
                .containsExactlyElementsOf(sourceOffers(winner));
    }

    @RepeatedTest(3)
    @DisplayName("Publicar y editar a la vez deja un cofre coherente con las respuestas y sin errores 5xx")
    void publishAndEditTogether_should_leaveAConsistentChest() throws InterruptedException {
        String course = course("race-publish");
        Long shield = shield(course, 40);
        JsonNode draft = body(created(course, chestBody("Cofre", 100, prize(shield))));
        long version = draft.path("version").asLong();
        String path = chest(course, id(draft));

        List<ResponseEntity<String>> answers = race(2, racer -> racer == 0
                ? send(HttpMethod.POST, path + "/publish", null, as(PROFESSOR_ROLE, "prof-chest-publisher"))
                : send(HttpMethod.PUT, path, chestBody("Renombrado", 100, version, prize(shield)),
                        as(PROFESSOR_ROLE, "prof-chest-editor")));

        ResponseEntity<String> publish = answers.get(0);
        ResponseEntity<String> edit = answers.get(1);
        for (ResponseEntity<String> answer : answers) {
            assertThat(answer.getStatusCode().value()).as("answer %s", answer.getBody()).isIn(200, 409);
            if (answer.getStatusCode().value() == 409) {
                assertThat(read(answer).path("type").asText()).as("409 %s", answer.getBody())
                        .isIn("https://tpi.utn.frc/errors/chest-version-conflict",
                                "https://tpi.utn.frc/errors/chest-state-conflict");
            }
        }
        assertThat(publish.getStatusCode().value() == 200 || edit.getStatusCode().value() == 200)
                .as("someone wins: %s", answers).isTrue();
        JsonNode stored = body(send(HttpMethod.GET, path, null, as(PROFESSOR_ROLE, PROFESSOR)));
        boolean published = publish.getStatusCode().value() == 200;
        boolean renamed = edit.getStatusCode().value() == 200;
        assertThat(stored.path("status").asText()).isEqualTo(published ? "PUBLISHED" : "DRAFT");
        assertThat(stored.path("name").asText()).isEqualTo(renamed ? "Renombrado" : "Cofre");
        assertThat(stored.path("version").asLong()).isEqualTo(version + (published ? 1 : 0) + (renamed ? 1 : 0));
    }

    /**
     * Runs the calls together: every racer waits on a start gate, then all are
     * released at once (as in {@code GoalContributionAcceptanceSupport}).
     *
     * @param racers number of concurrent calls
     * @param call call of each racer, by index
     * @return the answers, by racer index
     * @throws InterruptedException when interrupted while waiting
     */
    protected static List<ResponseEntity<String>> race(int racers, IntFunction<ResponseEntity<String>> call)
            throws InterruptedException {
        CountDownLatch ready = new CountDownLatch(racers);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(racers);
        try {
            List<Future<ResponseEntity<String>>> futures = new ArrayList<>();
            for (int i = 0; i < racers; i++) {
                int racer = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for the race start");
                    }
                    return call.apply(racer);
                }));
            }
            assertThat(ready.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("every racer is ready").isTrue();
            start.countDown();
            List<ResponseEntity<String>> answers = new ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                try {
                    answers.add(future.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                } catch (ExecutionException | TimeoutException ex) {
                    throw new IllegalStateException("A racer failed or timed out", ex);
                }
            }
            return answers;
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static List<Long> sourceOffers(JsonNode chest) {
        List<Long> offers = new ArrayList<>();
        chest.path("prizes").forEach(prize -> offers.add(prize.path("source_offer_id").asLong()));
        return offers;
    }

    // ------------------------------------------------------------------ support

    private Long life(String course, int price) {
        return saveOffer(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(course).templateId("TPL_CHEST_" + UUID.randomUUID())
                .itemType(ItemType.LIFE).customName("Vida " + price).coinPrice(price).livesGranted(1)
                .active(true).deleted(false).build());
    }

    private void changeOffer(Long offerId, Consumer<CourseCatalogOfferEntity> change) {
        CourseCatalogOfferEntity offer = offerRepository.findById(offerId).orElseThrow();
        change.accept(offer);
        offerRepository.save(offer);
    }

    private void assertFrozenCopy(String course, long chestId) {
        JsonNode chest = body(send(HttpMethod.GET, chest(course, chestId), null, as(PROFESSOR_ROLE, PROFESSOR)));
        assertThat(chest.path("status").asText()).isEqualTo("PUBLISHED");
        JsonNode prize = chest.path("prizes").path(0);
        assertThat(prize.path("item_value").asInt()).as("frozen value").isEqualTo(40);
        assertThat(prize.path("charges").asInt()).as("frozen charges").isEqualTo(3);
        assertThat(prize.path("name").asText()).isEqualTo("Escudo 40");
    }

    private static List<String> errorFields(ResponseEntity<String> response) {
        List<String> fields = new ArrayList<>();
        read(response).path("errors").forEach(error -> fields.add(error.path("field").asText()));
        return fields;
    }
}
