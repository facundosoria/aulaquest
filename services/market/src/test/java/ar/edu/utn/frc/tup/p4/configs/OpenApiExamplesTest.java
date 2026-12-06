package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.services.impl.ChestEditGuard;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the examples of the published OpenAPI contract: every example reference must
 * resolve to a registered component and every documented error response must carry an
 * example, so consumers never see the generic placeholders.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiExamplesTest {

    private static final String EXAMPLES_REF_PREFIX = "#/components/examples/";

    private static final String SCHEMAS_REF_PREFIX = "#/components/schemas/";

    private static final int FIRST_ERROR_STATUS = 400;

    private static final int MAX_REPORTED = 5;

    private static final String CONTRIBUTION_PATH = "/api/market/courses/{courseId}/goals/{goalId}/contributions";

    private static final String CONTRIBUTION_INSTANCE = "/api/market/courses/COURSE_PROG4_2026/goals/1/contributions";

    private static final Long EXAMPLE_GOAL_ID = 1L;

    private static final String AUCTION_PATH = "/api/market/courses/{courseId}/auctions";

    private static final String AUCTION_INSTANCE = "/api/market/courses/COURSE_PROG4_2026/auctions";

    private static final String CHESTS_PATH = "/api/market/courses/{courseId}/chests";

    private static final String CHEST_PATH = CHESTS_PATH + "/{chestId}";

    private static final String CHEST_INSTANCE = "/api/market/courses/COURSE_PROG4_2026/chests/1";

    private static final Long EXAMPLE_CHEST_ID = 1L;

    private static final String STUDENT_CHESTS_PATH = "/api/market/courses/{courseId}/catalog/chests";

    private static final String STUDENT_CHEST_PATH = STUDENT_CHESTS_PATH + "/{chestId}";

    /** A UTF-8 lead character followed by a Windows-1252 rendering of a continuation byte, e.g. a mangled accent. */
    private static final Pattern DOUBLE_ENCODED = Pattern.compile(
            "[\\u00C2\\u00C3][\\u0080-\\u00BF\\u0152\\u0153\\u0160\\u0161\\u0178\\u017D\\u017E\\u0192\\u02C6\\u02DC"
                    + "\\u2013-\\u203A\\u20AC\\u2122]|\\u00E2\\u20AC");

    @LocalServerPort
    private int port;

    private String openApiBody() throws IOException, InterruptedException {
        URI uri = URI.create("http://localhost:" + this.port + "/api/market/v3/api-docs");
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        return response.body();
    }

    private JsonNode openApi() throws IOException, InterruptedException {
        return new ObjectMapper().readTree(openApiBody());
    }

    @Test
    void contractTextHasNoDoubleEncodedCharacters() throws IOException, InterruptedException {
        Matcher mojibake = DOUBLE_ENCODED.matcher(openApiBody());

        List<String> found = new ArrayList<>();
        while (mojibake.find() && found.size() < MAX_REPORTED) {
            found.add(mojibake.group());
        }

        assertTrue(found.isEmpty(), "double-encoded characters (UTF-8 read as Windows-1252) in the contract: " + found);
    }

    @Test
    void everyExampleReferenceResolvesToARegisteredExample() throws IOException, InterruptedException {
        JsonNode root = openApi();
        List<String> references = new ArrayList<>();
        collectExampleReferences(root, references);
        JsonNode registered = root.path("components").path("examples");

        List<String> dangling = references.stream()
                .filter(ref -> !registered.has(ref.substring(EXAMPLES_REF_PREFIX.length())))
                .distinct()
                .toList();

        assertTrue(!references.isEmpty(), "the contract does not reference any example");
        assertTrue(dangling.isEmpty(), "references without a registered example: " + dangling);
    }

    @Test
    void everySchemaReferenceResolvesToARegisteredSchema() throws IOException, InterruptedException {
        JsonNode root = openApi();
        List<String> references = new ArrayList<>();
        collectReferences(root, SCHEMAS_REF_PREFIX, references);
        JsonNode registered = root.path("components").path("schemas");

        List<String> dangling = references.stream()
                .filter(ref -> !registered.has(ref.substring(SCHEMAS_REF_PREFIX.length())))
                .distinct()
                .toList();

        assertTrue(!references.isEmpty(), "the contract does not reference any schema");
        assertTrue(dangling.isEmpty(), "references without a registered schema: " + dangling);
    }

    @Test
    void auctionLaunchDocumentsEveryStoryError() throws IOException, InterruptedException {
        JsonNode responses = openApi().path("paths").path(AUCTION_PATH).path("post").path("responses");
        Map<String, Set<String>> expected = Map.of(
                "400", Set.of(OpenApiExamples.BAD_REQUEST_400, OpenApiExamples.AUCTION_DURATION_OUT_OF_RANGE_400,
                        OpenApiExamples.AUCTION_FINAL_PHASE_INVALID_400,
                        OpenApiExamples.AUCTION_MIN_INCREMENT_INVALID_400,
                        OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400,
                        OpenApiExamples.AUCTION_OFFER_TYPE_NOT_ALLOWED_400),
                "401", Set.of(OpenApiExamples.UNAUTHORIZED_401),
                "403", Set.of(OpenApiExamples.FORBIDDEN_403, OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                        OpenApiExamples.PROFESSOR_READ_ONLY_403, OpenApiExamples.COURSE_MARKET_DISABLED_403),
                "500", Set.of(OpenApiExamples.INTERNAL_ERROR_500),
                "503", Set.of(OpenApiExamples.SERVICE_UNAVAILABLE_503));

        assertDocumentedExamples(responses, expected, "auction launch");
    }

    @Test
    void auctionListingDocumentsEveryStoryError() throws IOException, InterruptedException {
        JsonNode responses = openApi().path("paths").path(AUCTION_PATH).path("get").path("responses");
        Map<String, Set<String>> expected = Map.of(
                "401", Set.of(OpenApiExamples.UNAUTHORIZED_401),
                "403", Set.of(OpenApiExamples.FORBIDDEN_403, OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                        OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403, OpenApiExamples.COURSE_MARKET_DISABLED_403),
                "500", Set.of(OpenApiExamples.INTERNAL_ERROR_500),
                "503", Set.of(OpenApiExamples.SERVICE_UNAVAILABLE_503));

        assertDocumentedExamples(responses, expected, "auction listing");
        assertEquals("#/components/schemas/AuctionListItemDto", responses.path("200").path("content")
                        .path("application/json").path("schema").path("items").path("$ref").asText(),
                "the 200 must document the open auctions as an AuctionListItemDto array");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("auctionProfessorExamples")
    void auctionProfessorExamplesMatchTheirErrors(String name, String slug, MarketException error)
            throws IOException, InterruptedException {
        assertExampleMatchesError(name, slug, error, AUCTION_INSTANCE);
    }

    static Stream<Arguments> auctionProfessorExamples() {
        return Stream.of(
                Arguments.of(OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403, "professor-not-assigned",
                        new ProfessorNotAssignedToCourseException(
                                "El docente no está asignado al curso COURSE_PROG4_2026",
                                MarketException.params("courseId", "COURSE_PROG4_2026"))),
                Arguments.of(OpenApiExamples.PROFESSOR_READ_ONLY_403, "professor-read-only",
                        new ProfessorReadOnlyException(
                                "El docente tiene acceso de solo lectura al curso COURSE_PROG4_2026",
                                MarketException.params("courseId", "COURSE_PROG4_2026"))));
    }

    private static void assertDocumentedExamples(JsonNode responses, Map<String, Set<String>> expected,
                                                 String operation) {
        expected.forEach((status, examples) -> {
            JsonNode content = responses.path(status).path("content").path("application/problem+json");
            List<String> references = new ArrayList<>();
            collectExampleReferences(content, references);
            Set<String> documented = new HashSet<>();
            references.forEach(ref -> documented.add(ref.substring(EXAMPLES_REF_PREFIX.length())));
            assertEquals(examples, documented, "examples of the " + operation + " " + status);
            assertTrue(!content.toString().contains("\"value\":null"),
                    operation + " " + status + " must not generate example:null");
        });
    }

    @Test
    void auctionLaunchDocumentsStrictLotAndPerTypeConfigurations() throws IOException, InterruptedException {
        JsonNode schemas = openApi().path("components").path("schemas");
        JsonNode lot = schemas.path("AuctionLaunchDto").path("properties").path("lot");
        assertTrue(lot.has("$ref"), "lot must reference a constrained request schema");
        assertTrue(!lot.path("$ref").asText().endsWith("/JsonNode"), "lot must not expose JsonNode");

        String lotName = lot.path("$ref").asText().substring("#/components/schemas/".length());
        JsonNode lotSchema = schemas.path(lotName);
        assertTrue(lotSchema.path("required").toString().contains("template_id"),
                "lot must require template_id");
        assertEquals(false, lotSchema.path("additionalProperties").asBoolean(true),
                "lot must document unknown fields as forbidden");
        JsonNode variants = lotSchema.path("properties").path("configuration").path("anyOf");
        assertEquals(3, variants.size(), "configuration must document SHIELD, TTL and PER_EXAM shapes");
        variants.forEach(variant -> assertTrue(variant.has("$ref"), "configuration variant must be typed"));

        assertConfigurationSchema(schemas, "AuctionLaunchShieldConfiguration",
                Set.of("charges", "applicable_challenges", "usable_in_exams"));
        assertConfigurationSchema(schemas, "AuctionLaunchBoostTtlConfiguration",
                Set.of("multiplier", "boost_mode", "duration_minutes"));
        assertConfigurationSchema(schemas, "AuctionLaunchBoostPerExamConfiguration",
                Set.of("multiplier", "boost_mode", "attempts", "consumption_rule"));
        assertEquals(0, new BigDecimal("1.10").compareTo(new BigDecimal(schemas
                .path("AuctionLaunchBoostTtlConfiguration").path("properties").path("multiplier")
                .path("minimum").asText())), "TTL multiplier minimum");
        assertEquals(0, new BigDecimal("1.10").compareTo(new BigDecimal(schemas
                .path("AuctionLaunchBoostPerExamConfiguration").path("properties").path("multiplier")
                .path("minimum").asText())), "PER_EXAM multiplier minimum");
        assertTrue(configurationSchemaAllows(schemas, lotSchema, new ObjectMapper().readTree("{}")),
                "empty configuration override is valid at runtime");
        assertTrue(configurationSchemaAllows(schemas, lotSchema,
                        new ObjectMapper().readTree("{\"multiplier\":1.50}")),
                "multiplier-only BOOST override is valid at runtime without boost_mode");
    }

    @Test
    void auctionOperationIdsArePreserved() throws IOException, InterruptedException {
        JsonNode paths = openApi().path("paths");
        assertEquals("list", paths.path(AUCTION_PATH).path("get").path("operationId").asText());
        assertEquals("create", paths.path(AUCTION_PATH + "/drafts").path("post").path("operationId").asText());
        assertEquals("update", paths.path(AUCTION_PATH + "/{auctionId}").path("patch").path("operationId").asText());
    }

    @Test
    void courseMarketDisabledExampleIsRegisteredWithExpectedAttributes() throws IOException, InterruptedException {
        JsonNode root = openApi();
        JsonNode exampleNode = root.path("components").path("examples").path(OpenApiExamples.COURSE_MARKET_DISABLED_403);
        assertTrue(!exampleNode.isMissingNode(), "CourseMarketDisabled403Example is not registered in components.examples");

        String value = exampleNode.path("value").asText();
        JsonNode payload = new ObjectMapper().readTree(value);

        assertEquals("https://tpi.utn.frc/errors/course-market-disabled", payload.path("type").asText());
        assertEquals(403, payload.path("status").asInt());
        assertEquals("COURSE_MARKET_DISABLED", payload.path("error").asText());
        assertEquals("Mercado del curso deshabilitado", payload.path("title").asText());
        assertTrue(payload.hasNonNull("detail"));
        assertTrue(payload.hasNonNull("instance"));
    }

    @Test
    void errorCodeIsDocumentedAsTheFullEnum() throws IOException, InterruptedException {
        JsonNode schemas = openApi().path("components").path("schemas");
        JsonNode codeEnum = schemas.path("ErrorApi").path("properties").path("code").path("enum");
        JsonNode fieldCodeEnum = schemas.path("FieldErrorApi").path("properties").path("code").path("enum");

        List<String> documented = new ArrayList<>();
        codeEnum.forEach(value -> documented.add(value.asText()));
        List<String> expected = Arrays.stream(MarketErrorCode.values()).map(Enum::name).toList();

        assertEquals(expected, documented, "ErrorApi.code must list every MarketErrorCode");
        assertEquals(expected.size(), fieldCodeEnum.size(), "FieldErrorApi.code must list every MarketErrorCode");
        assertTrue(schemas.path("ErrorApi").path("properties").has("params"), "ErrorApi.params is not documented");
    }

    @Test
    void everyErrorExampleCarriesTheCommonContract() throws IOException, InterruptedException {
        JsonNode examples = openApi().path("components").path("examples");
        List<String> incomplete = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> entries = examples.fields();
        while (entries.hasNext()) {
            Map.Entry<String, JsonNode> entry = entries.next();
            String value = entry.getValue().path("value").asText();
            if (!value.trim().startsWith("{") || !value.contains("\"type\"")) {
                continue;
            }
            JsonNode payload = new ObjectMapper().readTree(value);
            boolean known = payload.hasNonNull("code")
                    && Arrays.stream(MarketErrorCode.values()).anyMatch(c -> c.name().equals(payload.path("code").asText()));
            if (!known || !payload.path("params").isObject() || !payload.path("errors").isArray()) {
                incomplete.add(entry.getKey());
            }
        }
        assertTrue(incomplete.isEmpty(), "error examples without code/params/errors: " + incomplete);
    }

    @Test
    void everyErrorResponseCarriesAnExample() throws IOException, InterruptedException {
        List<String> withoutExample = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> paths = openApi().path("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> path = paths.next();
            Iterator<Map.Entry<String, JsonNode>> operations = path.getValue().fields();
            while (operations.hasNext()) {
                Map.Entry<String, JsonNode> operation = operations.next();
                Iterator<Map.Entry<String, JsonNode>> responses = operation.getValue().path("responses").fields();
                while (responses.hasNext()) {
                    Map.Entry<String, JsonNode> response = responses.next();
                    if (isError(response.getKey()) && !hasExample(response.getValue())) {
                        withoutExample.add(operation.getKey().toUpperCase() + " " + path.getKey()
                                + " -> " + response.getKey());
                    }
                }
            }
        }

        assertTrue(withoutExample.isEmpty(), "error responses without an example: " + withoutExample);
    }

    @Test
    void contributionOperationDocumentsEveryStoryError() throws IOException, InterruptedException {
        JsonNode responses = openApi().path("paths").path(CONTRIBUTION_PATH).path("post").path("responses");
        JsonNode accepted = responses.path("202").path("content").path("application/json");

        assertEquals("#/components/schemas/GoalContributionResponseDto", accepted.path("schema").path("$ref").asText(),
                "the 202 must document the contribution response as application/json");
        Map<String, Set<String>> expected = Map.of(
                "400", Set.of(OpenApiExamples.BAD_REQUEST_400, OpenApiExamples.CONTRIBUTION_BELOW_MINIMUM_400),
                "401", Set.of(OpenApiExamples.UNAUTHORIZED_401),
                "403", Set.of(OpenApiExamples.FORBIDDEN_403, OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                        OpenApiExamples.COURSE_MARKET_DISABLED_403),
                "404", Set.of(OpenApiExamples.GOAL_NOT_FOUND_404),
                "409", Set.of(OpenApiExamples.GOAL_NOT_OPEN_409, OpenApiExamples.GOAL_ALREADY_FUNDED_409,
                        OpenApiExamples.CONTRIBUTION_IN_PROGRESS_409, OpenApiExamples.CONTRIBUTION_ABOVE_STUDENT_MAX_409,
                        OpenApiExamples.FIXED_CONTRIBUTION_ALREADY_MADE_409,
                        OpenApiExamples.CONTRIBUTION_IDEMPOTENCY_CONFLICT_409),
                "503", Set.of(OpenApiExamples.SERVICE_UNAVAILABLE_503));
        expected.forEach((status, examples) -> {
            List<String> references = new ArrayList<>();
            collectExampleReferences(responses.path(status).path("content").path("application/problem+json"), references);
            Set<String> documented = new HashSet<>();
            references.forEach(ref -> documented.add(ref.substring(EXAMPLES_REF_PREFIX.length())));
            assertEquals(examples, documented, "examples of the contribution " + status);
        });
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("chestOperations")
    void chestOperationsDocumentEveryStoryError(String method, String path, Map<String, Set<String>> expected)
            throws IOException, InterruptedException {
        JsonNode responses = openApi().path("paths").path(path).path(method).path("responses");

        assertTrue(!responses.isMissingNode(), "operation " + method + " " + path);
        assertDocumentedExamples(responses, expected, "chest " + method + " " + path);
        Set<String> errorStatuses = new HashSet<>();
        responses.fieldNames().forEachRemaining(status -> {
            if (isError(status)) {
                errorStatuses.add(status);
            }
        });
        assertEquals(expected.keySet(), errorStatuses, "error statuses of " + method + " " + path);
    }

    static Stream<Arguments> chestOperations() {
        Set<String> badRequest = Set.of(OpenApiExamples.BAD_REQUEST_400);
        Set<String> badParameters = Set.of(OpenApiExamples.BAD_REQUEST_400, OpenApiExamples.CHEST_INVALID_PARAMETERS_400);
        Set<String> unauthorized = Set.of(OpenApiExamples.UNAUTHORIZED_401);
        Set<String> forbiddenWrite = Set.of(OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                OpenApiExamples.PROFESSOR_READ_ONLY_403, OpenApiExamples.COURSE_MARKET_DISABLED_403);
        Set<String> forbiddenRead = Set.of(OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                OpenApiExamples.COURSE_MARKET_DISABLED_403);
        Set<String> notFound = Set.of(OpenApiExamples.CHEST_NOT_FOUND_404);
        Set<String> stateConflict = Set.of(OpenApiExamples.CHEST_STATE_CONFLICT_409);
        Set<String> unavailable = Set.of(OpenApiExamples.SERVICE_UNAVAILABLE_503);
        Set<String> forbiddenStudent = Set.of(OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                OpenApiExamples.COURSE_MARKET_DISABLED_403);
        return Stream.of(
                Arguments.of("post", CHESTS_PATH, Map.of("400", badParameters, "401", unauthorized,
                        "403", forbiddenWrite, "503", unavailable)),
                Arguments.of("put", CHEST_PATH, Map.of("400", badParameters, "401", unauthorized,
                        "403", forbiddenWrite, "404", notFound, "409", Set.of(OpenApiExamples.CHEST_STATE_CONFLICT_409,
                                OpenApiExamples.CHEST_VERSION_CONFLICT_409), "503", unavailable)),
                Arguments.of("post", CHEST_PATH + "/publish", Map.of("400", badParameters, "401", unauthorized,
                        "403", forbiddenWrite, "404", notFound, "409", stateConflict, "503", unavailable)),
                Arguments.of("post", CHEST_PATH + "/deactivate", Map.of("400", badRequest, "401", unauthorized,
                        "403", forbiddenWrite, "404", notFound, "409", stateConflict, "503", unavailable)),
                Arguments.of("delete", CHEST_PATH, Map.of("400", badRequest, "401", unauthorized,
                        "403", forbiddenWrite, "404", notFound, "409", stateConflict, "503", unavailable)),
                Arguments.of("get", CHEST_PATH, Map.of("400", badRequest, "401", unauthorized,
                        "403", forbiddenRead, "404", notFound, "503", unavailable)),
                Arguments.of("get", CHESTS_PATH, Map.of("400", badParameters, "401", unauthorized,
                        "403", forbiddenRead, "503", unavailable)),
                Arguments.of("get", STUDENT_CHESTS_PATH, Map.of("400", badRequest, "401", unauthorized,
                        "403", forbiddenStudent, "503", unavailable)),
                Arguments.of("get", STUDENT_CHEST_PATH, Map.of("400", badRequest, "401", unauthorized,
                        "403", forbiddenStudent, "404", notFound, "503", unavailable)));
    }

    @Test
    void studentChestListingDocumentsAnArrayOfTheStudentView() throws IOException, InterruptedException {
        JsonNode ok = openApi().path("paths").path(STUDENT_CHESTS_PATH).path("get").path("responses").path("200")
                .path("content").path("application/json").path("schema");

        assertEquals("array", ok.path("type").asText(), "the student listing must document an array");
        assertEquals(SCHEMAS_REF_PREFIX + "ChestStudentViewDto", ok.path("items").path("$ref").asText());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {STUDENT_CHESTS_PATH, STUDENT_CHEST_PATH})
    void studentChestRoutesRequireTheUserIdHeader(String path) throws IOException, InterruptedException {
        JsonNode parameters = openApi().path("paths").path(path).path("get").path("parameters");
        JsonNode userId = null;
        for (JsonNode parameter : parameters) {
            if ("header".equals(parameter.path("in").asText())
                    && IdentityHeaders.USER_ID.equals(parameter.path("name").asText())) {
                userId = parameter;
            }
        }

        assertTrue(userId != null, "X-User-Id must be documented on " + path);
        assertTrue(userId.path("required").asBoolean(), "X-User-Id must be required on " + path);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("chestExamples")
    void chestExamplesMatchTheirErrors(String name, String slug, MarketException error)
            throws IOException, InterruptedException {
        assertExampleMatchesError(name, slug, error, CHEST_INSTANCE);
    }

    static Stream<Arguments> chestExamples() {
        return Stream.of(
                Arguments.of(OpenApiExamples.CHEST_INVALID_PARAMETERS_400, "chest-invalid-parameters",
                        new ChestInvalidParametersException(List.of())),
                Arguments.of(OpenApiExamples.CHEST_NOT_FOUND_404, "chest-not-found",
                        new ChestNotFoundException(EXAMPLE_CHEST_ID, "COURSE_PROG4_2026")),
                Arguments.of(OpenApiExamples.CHEST_STATE_CONFLICT_409, "chest-state-conflict",
                        new ChestStateConflictException(ChestStatus.PUBLISHED, "rarityWeights",
                                ChestEditGuard.MSG_WEIGHTS_FROZEN)),
                Arguments.of(OpenApiExamples.CHEST_VERSION_CONFLICT_409, "chest-version-conflict",
                        new ChestVersionConflictException(4L, null)));
    }

    @Test
    void chestExamplesCarryTheirFieldErrors() throws IOException, InterruptedException {
        JsonNode examples = openApi().path("components").path("examples");
        ObjectMapper mapper = new ObjectMapper();
        JsonNode invalid = mapper.readTree(examples.path(OpenApiExamples.CHEST_INVALID_PARAMETERS_400)
                .path("value").asText());
        JsonNode state = mapper.readTree(examples.path(OpenApiExamples.CHEST_STATE_CONFLICT_409)
                .path("value").asText());

        assertEquals("prizes[0].sourceOfferId", invalid.path("errors").path(0).path("field").asText());
        assertEquals("prizes[1].rewardKind", invalid.path("errors").path(1).path("field").asText());
        assertEquals("rarityWeights", state.path("errors").path(0).path("field").asText());
        assertEquals("MARKET_CHEST_STATE_CONFLICT", state.path("errors").path(0).path("code").asText());
    }

    @Test
    void chestListDocumentsItsItemsAsChestResponses() throws IOException, InterruptedException {
        JsonNode root = openApi();
        JsonNode page = root.path("paths").path(CHESTS_PATH).path("get").path("responses").path("200")
                .path("content").path("application/json").path("schema");
        String name = page.path("$ref").asText().substring("#/components/schemas/".length());
        JsonNode schema = root.path("components").path("schemas").path(name);

        assertTrue(schema.path("properties").path("content").path("items").path("$ref").asText()
                .endsWith("/ChestResponseDto"), "chest list items: " + schema);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contributionExamples")
    void contributionExamplesMatchTheirErrors(String name, String slug, MarketException error)
            throws IOException, InterruptedException {
        assertExampleMatchesError(name, slug, error, CONTRIBUTION_INSTANCE);
    }

    private void assertExampleMatchesError(String name, String slug, MarketException error, String instance)
            throws IOException, InterruptedException {
        JsonNode example = openApi().path("components").path("examples").path(name);
        JsonNode payload = new ObjectMapper().readTree(example.path("value").asText());

        assertEquals("https://tpi.utn.frc/errors/" + slug, payload.path("type").asText(), name + " type");
        assertEquals(error.getStatus().value(), payload.path("status").asInt(), name + " status");
        assertEquals(error.getCode().name(), payload.path("code").asText(), name + " code");
        ObjectMapper mapper = new ObjectMapper();
        assertEquals(mapper.readTree(mapper.writeValueAsString(error.getParams())), payload.path("params"),
                name + " params");
        assertEquals(error.getMessage(), payload.path("detail").asText(), name + " detail");
        assertEquals(instance, payload.path("instance").asText(), name + " instance");
    }

    static Stream<Arguments> contributionExamples() {
        return Stream.of(
                Arguments.of(OpenApiExamples.CONTRIBUTION_BELOW_MINIMUM_400, "contribution-below-minimum",
                        new ContributionBelowMinimumException(EXAMPLE_GOAL_ID, new BigDecimal("50.00"))),
                Arguments.of(OpenApiExamples.GOAL_NOT_FOUND_404, "goal-not-found",
                        new GoalNotFoundException("La meta colectiva con id '1' no existe en el curso 'COURSE_PROG4_2026'.")),
                Arguments.of(OpenApiExamples.GOAL_NOT_OPEN_409, "goal-not-open",
                        new GoalNotOpenException("La meta '1' no está abierta a aportes.")),
                Arguments.of(OpenApiExamples.GOAL_ALREADY_FUNDED_409, "goal-already-funded",
                        new GoalAlreadyFundedException(EXAMPLE_GOAL_ID)),
                Arguments.of(OpenApiExamples.CONTRIBUTION_IN_PROGRESS_409, "contribution-in-progress",
                        new ContributionInProgressException(EXAMPLE_GOAL_ID)),
                Arguments.of(OpenApiExamples.CONTRIBUTION_ABOVE_STUDENT_MAX_409, "contribution-above-student-max",
                        new ContributionAboveStudentMaxException(EXAMPLE_GOAL_ID, new BigDecimal("300.00"))),
                Arguments.of(OpenApiExamples.FIXED_CONTRIBUTION_ALREADY_MADE_409, "fixed-contribution-already-made",
                        new FixedContributionAlreadyMadeException(EXAMPLE_GOAL_ID)),
                Arguments.of(OpenApiExamples.CONTRIBUTION_IDEMPOTENCY_CONFLICT_409, "idempotency-key-conflict",
                        new IdempotencyKeyConflictException("9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d", "un aporte distinto")));
    }

    private static boolean isError(String statusCode) {
        if ("default".equals(statusCode)) {
            return true;
        }
        return Integer.parseInt(statusCode) >= FIRST_ERROR_STATUS;
    }

    private static boolean hasExample(JsonNode response) {
        Iterator<JsonNode> mediaTypes = response.path("content").elements();
        while (mediaTypes.hasNext()) {
            JsonNode mediaType = mediaTypes.next();
            if (mediaType.has("examples") || mediaType.has("example")) {
                return true;
            }
        }
        return false;
    }

    private static void collectExampleReferences(JsonNode node, List<String> references) {
        collectReferences(node, EXAMPLES_REF_PREFIX, references);
    }

    private static void collectReferences(JsonNode node, String prefix, List<String> references) {
        if (node.isObject()) {
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isTextual() && ref.asText().startsWith(prefix)) {
                references.add(ref.asText());
            }
        }
        node.elements().forEachRemaining(child -> collectReferences(child, prefix, references));
    }

    private static void assertConfigurationSchema(JsonNode schemas, String name, Set<String> expectedProperties) {
        JsonNode schema = schemas.path(name);
        assertTrue(!schema.isMissingNode(), name + " must be registered in components.schemas");
        assertEquals(expectedProperties, propertyNames(schema.path("properties")), name + " properties");
        assertEquals(false, schema.path("additionalProperties").asBoolean(true),
                name + " must document unknown fields as forbidden");
    }

    private static boolean configurationSchemaAllows(JsonNode schemas, JsonNode lotSchema, JsonNode value) {
        JsonNode configuration = lotSchema.path("properties").path("configuration");
        JsonNode variants = configuration.has("anyOf") ? configuration.path("anyOf") : configuration.path("oneOf");
        long matches = 0;
        for (JsonNode variant : variants) {
            String name = variant.path("$ref").asText().substring("#/components/schemas/".length());
            if (objectSchemaAllows(schemas.path(name), value)) {
                matches++;
            }
        }
        return configuration.has("anyOf") ? matches >= 1 : matches == 1;
    }

    private static boolean objectSchemaAllows(JsonNode schema, JsonNode value) {
        if (!value.isObject()) {
            return false;
        }
        Set<String> allowed = propertyNames(schema.path("properties"));
        Iterator<String> fields = value.fieldNames();
        while (fields.hasNext()) {
            String field = fields.next();
            if (!allowed.contains(field)) {
                return false;
            }
            JsonNode property = schema.path("properties").path(field);
            JsonNode actual = value.path(field);
            if (property.path("type").asText().equals("number") && !actual.isNumber()) {
                return false;
            }
            if (property.has("minimum")
                    && actual.decimalValue().compareTo(property.path("minimum").decimalValue()) < 0) {
                return false;
            }
        }
        return true;
    }

    private static Set<String> propertyNames(JsonNode properties) {
        Set<String> names = new HashSet<>();
        properties.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static Set<String> requiredFields(JsonNode schema) {
        Set<String> required = new HashSet<>();
        schema.path("required").forEach(field -> required.add(field.asText()));
        return required;
    }

    private static long countStrictMatches(JsonNode schemas, JsonNode variants, JsonNode value) {
        long matches = 0;
        for (JsonNode variant : variants) {
            String name = variant.path("$ref").asText().substring(SCHEMAS_REF_PREFIX.length());
            JsonNode schema = schemas.path(name);
            if (strictObjectSchemaAllows(schema, value)) {
                matches++;
            }
        }
        return matches;
    }

    private static boolean strictObjectSchemaAllows(JsonNode schema, JsonNode value) {
        if (!value.isObject()) {
            return false;
        }
        for (String req : requiredFields(schema)) {
            if (!value.has(req)) {
                return false;
            }
        }
        if (!schema.path("additionalProperties").asBoolean(true)) {
            Set<String> allowed = propertyNames(schema.path("properties"));
            Iterator<String> fields = value.fieldNames();
            while (fields.hasNext()) {
                if (!allowed.contains(fields.next())) {
                    return false;
                }
            }
        }
        return true;
    }
}
