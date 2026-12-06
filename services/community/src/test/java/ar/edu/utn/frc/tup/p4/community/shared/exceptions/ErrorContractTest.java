package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

/**
 * Pins the contract the front translates by: the code of every business error, the invariants of
 * {@link ErrorCode}, the body written outside Spring MVC and the enum published in the OpenAPI.
 */
class ErrorContractTest {

    private static final Pattern SCREAMING_SNAKE = Pattern.compile("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static Stream<Arguments> factories() {
        return Stream.of(
                Arguments.of((Function<String, CommunityException>) CommunityException::notFound,
                        ErrorCode.NOT_FOUND),
                Arguments.of((Function<String, CommunityException>) CommunityException::accessDenied,
                        ErrorCode.FORBIDDEN),
                Arguments.of((Function<String, CommunityException>) CommunityException::validationFailed,
                        ErrorCode.VALIDATION_ERROR),
                Arguments.of((Function<String, CommunityException>) CommunityException::conflict,
                        ErrorCode.CONFLICT),
                Arguments.of((Function<String, CommunityException>) CommunityException::communityReadOnly,
                        ErrorCode.COMMUNITY_READ_ONLY),
                Arguments.of((Function<String, CommunityException>) CommunityException::selfVote,
                        ErrorCode.COMMUNITY_SELF_VOTE),
                Arguments.of((Function<String, CommunityException>) CommunityException::attachmentTooLarge,
                        ErrorCode.COMMUNITY_ATTACHMENT_TOO_LARGE),
                Arguments.of((Function<String, CommunityException>) CommunityException::attachmentTypeNotAllowed,
                        ErrorCode.COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED),
                Arguments.of((Function<String, CommunityException>) CommunityException::challengeNotFound,
                        ErrorCode.COMMUNITY_CHALLENGE_NOT_FOUND),
                Arguments.of((Function<String, CommunityException>) CommunityException::challengeNotPublished,
                        ErrorCode.COMMUNITY_CHALLENGE_NOT_PUBLISHED),
                Arguments.of((Function<String, CommunityException>) CommunityException::resolutionNotAllowedYet,
                        ErrorCode.COMMUNITY_RESOLUTION_NOT_ALLOWED_YET),
                Arguments.of((Function<String, CommunityException>) detail ->
                        CommunityException.serviceUnavailable(detail, null), ErrorCode.SERVICE_UNAVAILABLE));
    }

    @ParameterizedTest
    @MethodSource("factories")
    void everyFactoryCarriesItsCodeAndNoParamsByDefault(final Function<String, CommunityException> factory,
            final ErrorCode code) {
        final CommunityException ex = factory.apply("detail");

        assertThat(ex.getCode()).isEqualTo(code);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    void paramsAreImmutable() {
        final CommunityException ex = CommunityException.attachmentTooLarge("big", 10L);

        assertThatThrownBy(() -> ex.getParams().put("other", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void attachmentFactoriesExposeTheLimitAndTheAllowedTypes() {
        assertThat(CommunityException.attachmentTooLarge("big", 5_242_880L).getParams())
                .containsExactly(Map.entry("max", 5_242_880L));
        assertThat(CommunityException.attachmentTypeNotAllowed("type", List.of("image/png")).getParams())
                .containsExactly(Map.entry("allowed", List.of("image/png")));
    }

    @Test
    void forumLimitFactoryIsAConflictOfItsOwnTellingTheLimit() {
        final CommunityException ex = CommunityException.forumLimitReached("Too many forums", 50);

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getType()).isEqualTo(ErrorTypes.FORUM_LIMIT_REACHED);
        assertThat(ex.getType()).isNotEqualTo(ErrorTypes.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(ErrorCode.COMMUNITY_FORUM_LIMIT_REACHED);
        assertThat(ex.getParams()).containsExactly(Map.entry("max", 50));
    }

    @Test
    void forumArchivedFactoryIsAConflictOfItsOwn() {
        final CommunityException ex = CommunityException.forumArchived();

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getType()).isEqualTo(ErrorTypes.FORUM_ARCHIVED);
        assertThat(ex.getType()).isNotEqualTo(ErrorTypes.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(ErrorCode.COMMUNITY_FORUM_ARCHIVED);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    void dependencyFactoriesNameTheDependency() {
        final CommunityException unavailable = CommunityException.serviceUnavailable("down", 30, "courses");
        final CommunityException gateway = CommunityException.badGateway("unreadable", "identity");

        assertThat(unavailable.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(unavailable.getRetryAfterSeconds()).isEqualTo(30);
        assertThat(unavailable.getParams()).containsExactly(Map.entry("dependency", "courses"));
        assertThat(gateway.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(gateway.getType()).isEqualTo(ErrorTypes.BAD_GATEWAY);
        assertThat(gateway.getCode()).isEqualTo(ErrorCode.BAD_GATEWAY);
        assertThat(gateway.getParams()).containsExactly(Map.entry("dependency", "identity"));
    }

    @Test
    void everyCodeIsScreamingSnakeCaseAndBusinessCodesAreOnlyTheCommunityOnes() {
        assertThat(Arrays.stream(ErrorCode.values()).map(Enum::name)).allMatch(name -> SCREAMING_SNAKE.matcher(name)
                .matches());
        assertThat(Arrays.stream(ErrorCode.values()).map(Enum::name).distinct().count())
                .isEqualTo(ErrorCode.values().length);
        final List<String> business = Arrays.stream(ErrorCode.values()).map(Enum::name)
                .filter(name -> name.startsWith("COMMUNITY_")).toList();
        assertThat(business).containsExactlyInAnyOrder("COMMUNITY_READ_ONLY", "COMMUNITY_SELF_VOTE",
                "COMMUNITY_ATTACHMENT_TOO_LARGE", "COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED",
                "COMMUNITY_CHALLENGE_NOT_FOUND", "COMMUNITY_CHALLENGE_NOT_PUBLISHED",
                "COMMUNITY_RESOLUTION_NOT_ALLOWED_YET", "COMMUNITY_EDIT_WINDOW_EXPIRED",
                "COMMUNITY_FORUM_LIMIT_REACHED", "COMMUNITY_FORUM_ARCHIVED", "COMMUNITY_SELF_ACCEPTANCE");
    }

    @Test
    void theCodesTheFrontAlreadyTranslatesByNeverChange() {
        // Frozen on purpose: a code is never renamed or reused. Adding one is fine; removing one is not.
        assertThat(Arrays.stream(ErrorCode.values()).map(Enum::name)).contains(
                "NOT_FOUND", "FORBIDDEN", "UNAUTHORIZED", "VALIDATION_ERROR", "CONFLICT", "BAD_REQUEST",
                "METHOD_NOT_ALLOWED", "NOT_ACCEPTABLE", "UNSUPPORTED_MEDIA_TYPE", "INTERNAL_ERROR",
                "SERVICE_UNAVAILABLE", "BAD_GATEWAY", "COMMUNITY_READ_ONLY", "COMMUNITY_SELF_VOTE",
                "COMMUNITY_ATTACHMENT_TOO_LARGE", "COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED",
                "COMMUNITY_CHALLENGE_NOT_FOUND", "COMMUNITY_CHALLENGE_NOT_PUBLISHED",
                "COMMUNITY_RESOLUTION_NOT_ALLOWED_YET", "COMMUNITY_EDIT_WINDOW_EXPIRED", "COMMUNITY_FORUM_LIMIT_REACHED",
                "VALIDATION_REQUIRED", "VALIDATION_TOO_LONG",
                "VALIDATION_TOO_SHORT", "VALIDATION_OUT_OF_RANGE", "VALIDATION_INVALID_FORMAT",
                "VALIDATION_INVALID");
    }

    @Test
    void errorTypeSlugsStayKebabCaseAndIncludeTheNewOnes() {
        final List<String> slugs = Arrays.stream(ErrorTypes.class.getDeclaredFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()) && field.getType() == String.class
                        && !field.getName().equals("BASE_URI"))
                .map(field -> {
                    try {
                        return (String) field.get(null);
                    } catch (final IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                }).toList();

        assertThat(slugs).contains("not-authenticated", "bad-gateway", "forum-limit-reached", "forum-archived");
        assertThat(slugs).allMatch(slug -> slug.equals(slug.toLowerCase(Locale.ROOT)));
    }

    @Test
    void securityBodiesCarryTheSameMembersAsTheHandlerResponses() throws Exception {
        final Instant before = Instant.now();

        final JsonNode body = MAPPER.readTree(ProblemJson.body(ErrorTypes.NOT_AUTHENTICATED,
                ErrorCode.UNAUTHORIZED, HttpStatus.UNAUTHORIZED, "Not authenticated", "No identity",
                "/api/community/x\"y"));

        assertThat(body.get("type").asText()).isEqualTo("https://tpi.utn.frc/errors/not-authenticated");
        assertThat(body.get("title").asText()).isEqualTo("Not authenticated");
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("detail").asText()).isEqualTo("No identity");
        assertThat(body.get("instance").asText()).isEqualTo("/api/community/x\"y");
        assertThat(body.get("code").asText()).isEqualTo("UNAUTHORIZED");
        assertThat(body.get("params").isObject()).isTrue();
        assertThat(body.get("params")).isEmpty();
        assertThat(body.get("errors").isArray()).isTrue();
        assertThat(body.get("errors")).isEmpty();
        assertThat(Instant.parse(body.get("timestamp").asText())).isBetween(before, Instant.now().plusSeconds(1));
    }

    @Test
    void openApiListsEveryCodeAsTheEnumOfCode() {
        final OpenAPI openApi = new OpenAPI();

        ProblemOpenApiConfig.addProblemSchemas(openApi);

        final Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        final List<String> expected = Arrays.stream(ErrorCode.values()).map(Enum::name).toList();
        assertThat(schemas).containsKeys(ProblemOpenApiConfig.PROBLEM_SCHEMA, ProblemOpenApiConfig.FIELD_ERROR_SCHEMA);
        final Schema<?> problem = schemas.get(ProblemOpenApiConfig.PROBLEM_SCHEMA);
        final Schema<?> fieldError = schemas.get(ProblemOpenApiConfig.FIELD_ERROR_SCHEMA);
        assertThat(problem.getProperties()).containsKeys("type", "title", "status", "detail", "instance", "code",
                "params", "errors", "timestamp");
        assertThat(problem.getProperties().get("code").getEnum()).containsExactlyElementsOf(expected);
        assertThat(fieldError.getProperties().get("code").getEnum()).containsExactlyElementsOf(expected);
        assertThat(fieldError.getProperties()).containsKeys("field", "code", "params", "message");
    }
}
