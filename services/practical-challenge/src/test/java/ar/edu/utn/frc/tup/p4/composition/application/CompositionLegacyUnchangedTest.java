package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser.Parsed;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that a composition without {@code stack_id} behaves exactly as before the member existed: same raw and
 * canonical hashes, same validation answer on the wire.
 */
class CompositionLegacyUnchangedTest {

    private static final Map<String, String> RAW = Map.of(
            "two-java-backends.json", "9e7ab83562729752e980cfbccfd6b5dd266bbe30280b645536cf1a1e2607baef",
            "java-csharp-angular.json", "af6d5fdeb7234fd6235c01c97a48d811466d53bdcac09d4a27ad31e3c2e92ab8",
            "java-angular-v1-isomorphic.json", "249ea071f70a43492a031fc6f15c9b8cbafc8a43bcd1f755b6c7a41df85a580c");

    private static final Map<String, String> CANONICAL = Map.of(
            "two-java-backends.json", "1cf3a9b6f64369dbf1aab328e7dc872c126f13f9516e87ee1a729b4b31108a3c",
            "java-csharp-angular.json", "cfc9e8cf98e669b30112de2cbdf0ad2f875d00852373886d633129cd9dbe41f3",
            "java-angular-v1-isomorphic.json", "e65edf5d0badb34f0bafb27bcb67a0e182c4cd1a04bca942f3291aeef8faca55");

    private static final String MULTI_SERVICE = "more than 1 HTTP services (app.composition.max-http-services) are "
            + "unavailable: grading and resource limits of several services are not proven";

    private static final String EXPECTED_ANSWER = "{\"status\":\"INVALID\",\"publishable\":false,"
            + "\"composition_sha256\":\"9e7ab83562729752e980cfbccfd6b5dd266bbe30280b645536cf1a1e2607baef\","
            + "\"composition_canonical_sha256\":\"1cf3a9b6f64369dbf1aab328e7dc872c126f13f9516e87ee1a729b4b31108a3c\","
            + "\"v1_projection\":{\"compatible\":false,\"reason\":\"version 1 needs one project at the repository "
            + "root\"},\"diagnostics\":[{\"code\":\"STACK_MULTI_SERVICE_UNAVAILABLE\",\"component_id\":\"api-a\","
            + "\"message\":\"" + MULTI_SERVICE + "\"},{\"code\":\"STACK_MULTI_SERVICE_UNAVAILABLE\",\"component_id\":"
            + "\"api-b\",\"message\":\"" + MULTI_SERVICE + "\"}],\"warnings\":[]}";

    private static Parsed<CompositionDocument> parse(String name) {
        return CompositionParser.parsePublic(CompositionParserTest.fixture(name).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void existingFixturesKeepTheirRawAndCanonicalHashes() {
        RAW.forEach((name, raw) -> {
            Parsed<CompositionDocument> parsed = parse(name);
            assertThat(parsed.rawSha256()).as(name).isEqualTo(raw);
            assertThat(parsed.canonicalSha256()).as(name).isEqualTo(CANONICAL.get(name));
        });
    }

    @Test
    void aDocumentWithoutAStackIdIsWrittenWithoutTheMember() throws Exception {
        String written = ComponentScaffoldPlanner.write(parse("two-java-backends.json").document());

        assertThat(written).doesNotContain("stack_id");
    }

    @Test
    void twoHttpServicesWithoutAStackAreCountedAndTheRestOfTheAnswerIsUnchanged() throws Exception {
        CompositionCapabilityService capabilities = new CompositionCapabilityService(
                definition -> Optional.empty(), new CompositionLimits(6), definition -> true);
        String answer = new ObjectMapper().writeValueAsString(new CompositionValidationService(capabilities,
                new CompositionLimits(6)).validate(CompositionParserTest.fixture("two-java-backends.json"), null));

        assertThat(answer).isEqualTo(EXPECTED_ANSWER);
    }
}
