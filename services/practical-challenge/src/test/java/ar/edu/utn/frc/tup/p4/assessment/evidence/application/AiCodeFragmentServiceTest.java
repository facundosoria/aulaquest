package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AiFragment;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiCodeFragmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** P2.5: the fingerprints of the returned code are read from the events and indexed once. */
class AiCodeFragmentServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant AT = Instant.parse("2026-11-09T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(AT, ZoneOffset.UTC);

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AiCodeFragmentRepository repository = mock(AiCodeFragmentRepository.class);
    private final AiCodeFragmentService service =
            new AiCodeFragmentService(events, repository, JsonMapper.builder().build(), CLOCK);

    @Test
    void readsTheFragmentsOfAResponseAndTheFingerprintsOfAllowedToolCalls() {
        UUID response = UUID.randomUUID();
        UUID call = UUID.randomUUID();
        UUID denied = UUID.randomUUID();
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event(response, "AI_RESPONSE", "{\"codeFragments\":[{\"fingerprint\":\"sha256:aa\","
                        + "\"normalizedFingerprint\":\"sha256:bb\",\"lines\":4},{\"fingerprint\":\"\"}]}"),
                event(call, "AI_TOOL_CALL", "{\"allowed\":true,\"linesAdded\":6,\"fingerprints\":[\"sha256:cc\"]}"),
                event(denied, "AI_TOOL_CALL", "{\"allowed\":false,\"linesAdded\":6,\"fingerprints\":[\"sha256:dd\"]}"),
                event(UUID.randomUUID(), "AI_RESPONSE", "{\"erased\":true}")));
        UUID organization = UUID.randomUUID();
        when(repository.organizationOf(ATTEMPT)).thenReturn(Optional.of(organization));
        List<AiFragment> stored = List.of(new AiFragment(SESSION, response, "AI_RESPONSE", "sha256:aa", null, 4, AT));
        when(repository.findByAttempt(ATTEMPT)).thenReturn(stored);

        List<AiFragment> result = service.sync(ATTEMPT);

        assertThat(result).isSameAs(stored);
        verify(repository).insertMissing(eq(ATTEMPT), eq(organization), argThatSize(2), eq(AT));
    }

    @Test
    void withoutAnOrganizationItStillAnswersFromTheEvents() {
        UUID response = UUID.randomUUID();
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event(response, "AI_RESPONSE", "{\"codeFragments\":[{\"fingerprint\":\"sha256:aa\",\"lines\":2}]}")));
        when(repository.organizationOf(ATTEMPT)).thenReturn(Optional.empty());

        assertThat(service.sync(ATTEMPT)).singleElement()
                .satisfies(fragment -> assertThat(fragment.normalizedFingerprint()).isNull());
        verify(repository, never()).insertMissing(any(), any(), any(), any());
    }

    @Test
    void nothingReturnedMeansNothingIsStored() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(event(UUID.randomUUID(), "AI_RESPONSE", "{}")));

        assertThat(service.sync(ATTEMPT)).isEmpty();
        verify(repository, never()).organizationOf(any());
    }

    @Test
    void matchesByHashWithOrWithoutThePrefixAndByTheTextItself() {
        String text = "return   a  +  b;";
        List<AiFragment> fragments = List.of(
                new AiFragment(SESSION, UUID.randomUUID(), "AI_RESPONSE", "SHA256:" + "AB".repeat(32), null, 3, AT),
                new AiFragment(SESSION, UUID.randomUUID(), "AI_RESPONSE", "sha256:zz",
                        "sha256:" + AiFragmentFingerprints.normalizedFingerprintOf("return a + b;"), 3, AT));

        assertThat(AiCodeFragmentService.matching(fragments, "ab".repeat(32), null)).isSameAs(fragments.get(0));
        assertThat(AiCodeFragmentService.matching(fragments, null, text)).isSameAs(fragments.get(1));
        assertThat(AiCodeFragmentService.matching(fragments, "sha256:nothing", "other text")).isNull();
        assertThat(AiCodeFragmentService.matching(fragments, null, null)).isNull();
    }

    @Test
    void fingerprintHelpersNormalizeWhitespaceAndPrefix() {
        assertThat(AiFragmentFingerprints.canonical(null)).isEmpty();
        assertThat(AiFragmentFingerprints.canonical(" SHA256:AbC ")).isEqualTo("abc");
        assertThat(AiFragmentFingerprints.normalize("  a \n\t b  ")).isEqualTo("a b");
        assertThat(AiFragmentFingerprints.fingerprintOf("a")).hasSize(64);
        assertThat(AiFragmentFingerprints.normalizedFingerprintOf("a  b"))
                .isEqualTo(AiFragmentFingerprints.fingerprintOf("a b"));
    }

    @Test
    void followsTheFrozenDefinitionOfContractEight() {
        String original = "int a = 1; // keep\n/* block\n comment */\nint b = 2;\n# python style\nreturn a + b;";
        String reindented = "    int a = 1;\n\n        int b = 2;\n  return a   +  b;  ";

        assertThat(AiFragmentFingerprints.normalize(original)).isEqualTo("int a = 1; int b = 2; return a + b;");
        assertThat(AiFragmentFingerprints.normalizedFingerprintOf(original))
                .isEqualTo(AiFragmentFingerprints.normalizedFingerprintOf(reindented));
        // the plain fingerprint only ignores the ends: removing a comment or indenting inside changes it
        assertThat(AiFragmentFingerprints.fingerprintOf("  " + original + "\n"))
                .isEqualTo(AiFragmentFingerprints.fingerprintOf(original));
        assertThat(AiFragmentFingerprints.fingerprintOf(original))
                .isNotEqualTo(AiFragmentFingerprints.fingerprintOf(reindented));
        assertThat(AiFragmentFingerprints.fingerprintOf(original)).isEqualTo(java.util.HexFormat.of().formatHex(
                sha("int a = 1; // keep\n/* block\n comment */\nint b = 2;\n# python style\nreturn a + b;")));
        assertThat(AiFragmentFingerprints.normalizedFingerprintOf("a /* x */ b"))
                .isNotEqualTo(AiFragmentFingerprints.normalizedFingerprintOf("a c b"));
    }

    private static byte[] sha(String text) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static List<AiFragment> argThatSize(int size) {
        return org.mockito.ArgumentMatchers.argThat(list -> list != null && list.size() == size);
    }

    private static AttemptEvent event(UUID id, String type, String payload) {
        return new AttemptEvent(id, SESSION, 1, type, AT, AT, payload);
    }
}
