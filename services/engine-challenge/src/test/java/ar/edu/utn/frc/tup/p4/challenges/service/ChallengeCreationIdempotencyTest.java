package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChallengeCreationIdempotencyTest {
    @Test
    void acceptsNullAndVisibleAsciiKeysAtTheBoundaries() {
        ChallengeCreationIdempotency.validate(null);
        ChallengeCreationIdempotency.validate("!".repeat(8));
        ChallengeCreationIdempotency.validate("~".repeat(128));
    }

    @Test
    void rejectsKeysOutsideTheVisibleAsciiBoundsWithoutEchoingThem() {
        for (String key : new String[]{"a".repeat(7), "a".repeat(129), "safe key", "ñ1234567", "abc\u0007123"}) {
            assertThatThrownBy(() -> ChallengeCreationIdempotency.validate(key))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageNotContaining(key);
        }
    }

    @Test
    void fingerprintIsStableCanonicalAndA64CharacterLowercaseDigest() {
        ChallengeCreateRequest first = request(" Title ", " Description ", " THEORETICAL ", " BASIC ", 2, 70,
                settings("ACCEPT"), " cohort ");
        ChallengeCreateRequest same = request("Title", "Description", "THEORETICAL", "BASIC", 2, 70,
                settings("ACCEPT"), "cohort");
        String digest = ChallengeCreationIdempotency.fingerprint(first);
        assertThat(digest).isEqualTo(ChallengeCreationIdempotency.fingerprint(same))
                .hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void fingerprintKeepsAbsentAndTrueAutoPublishEqualAndSeparatesFalse() {
        ChallengeCreateRequest omitted = new ChallengeCreateRequest("Title", "Description", "THEORETICAL", "BASIC", 2,
                70, null, "cohort", null, null);
        ChallengeCreateRequest explicit = new ChallengeCreateRequest("Title", "Description", "THEORETICAL", "BASIC", 2,
                70, null, "cohort", true, null);
        ChallengeCreateRequest draftOnly = new ChallengeCreateRequest("Title", "Description", "THEORETICAL", "BASIC",
                2, 70, null, "cohort", false, null);

        assertThat(ChallengeCreationIdempotency.fingerprint(explicit))
                .isEqualTo(ChallengeCreationIdempotency.fingerprint(omitted));
        assertThat(ChallengeCreationIdempotency.fingerprint(draftOnly))
                .isNotEqualTo(ChallengeCreationIdempotency.fingerprint(omitted));
    }

    @Test
    void fingerprintKeepsAbsentAndFalseIdeTutorialEqualAndSeparatesTrue() {
        ChallengeCreateRequest omitted = new ChallengeCreateRequest("Title", "Description", "PRACTICAL", "BASIC", 2,
                70, null, "cohort", null, null);
        ChallengeCreateRequest explicitFalse = new ChallengeCreateRequest("Title", "Description", "PRACTICAL",
                "BASIC", 2, 70, null, "cohort", null, false);
        ChallengeCreateRequest tutorial = new ChallengeCreateRequest("Title", "Description", "PRACTICAL", "BASIC", 2,
                70, null, "cohort", null, true);

        assertThat(ChallengeCreationIdempotency.fingerprint(explicitFalse))
                .isEqualTo(ChallengeCreationIdempotency.fingerprint(omitted));
        assertThat(ChallengeCreationIdempotency.fingerprint(tutorial))
                .isNotEqualTo(ChallengeCreationIdempotency.fingerprint(omitted));
    }

    @Test
    void fingerprintChangesWhenAnyCreationInputChanges() {
        ChallengeCreateRequest base = request("Title", "Description", "THEORETICAL", "BASIC", 2, 70,
                settings("ACCEPT"), "cohort");
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Other", "Description", "THEORETICAL", "BASIC", 2, 70, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Other", "THEORETICAL", "BASIC", 2, 70, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "PRACTICAL", "BASIC", 2, 70, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "THEORETICAL", "ADVANCED", 2, 70, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "THEORETICAL", "BASIC", 3, 70, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "THEORETICAL", "BASIC", 2, 71, settings("ACCEPT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "THEORETICAL", "BASIC", 2, 70, settings("REJECT"), "cohort"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
        assertThat(ChallengeCreationIdempotency.fingerprint(request("Title", "Description", "THEORETICAL", "BASIC", 2, 70, settings("ACCEPT"), "other"))).isNotEqualTo(ChallengeCreationIdempotency.fingerprint(base));
    }

    @Test
    void nullAndBlankDescriptionHaveTheSameFingerprintBecauseTextIsTrimmed() {
        assertThat(ChallengeCreationIdempotency.fingerprint(request("T", null, "THEORETICAL", "BASIC", 1, 50, null, null)))
                .isEqualTo(ChallengeCreationIdempotency.fingerprint(request("T", "   ", "THEORETICAL", "BASIC", 1, 50, null, null)));
    }

    @Test
    void textMovedAcrossFieldBoundariesChangesTheFingerprint() {
        assertThat(ChallengeCreationIdempotency.fingerprint(request("ab", "c", "THEORETICAL", "BASIC", 1, 50, null, null)))
                .isNotEqualTo(ChallengeCreationIdempotency.fingerprint(request("a", "bc", "THEORETICAL", "BASIC", 1, 50, null, null)));
    }

    @Test
    void aSeparatorCharacterInTheTextCannotShiftTheBoundaryBetweenFields() {
        // U+001F is the unit separator: joined with it, these two requests would hash the same text.
        assertThat(ChallengeCreationIdempotency.fingerprint(
                request("a\u001fb", "c", "THEORETICAL", "BASIC", 1, 50, null, null)))
                .isNotEqualTo(ChallengeCreationIdempotency.fingerprint(
                        request("a", "b\u001fc", "THEORETICAL", "BASIC", 1, 50, null, null)));
    }

    @Test
    void utilityClassCannotBeInstantiated() throws Exception {
        Constructor<ChallengeCreationIdempotency> constructor = ChallengeCreationIdempotency.class.getDeclaredConstructor();
        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }

    private ChallengeCreateRequest request(String title, String description, String type, String difficulty,
            int retries, int threshold, ChallengeSettingsBody settings, String cohort) {
        return new ChallengeCreateRequest(title, description, type, difficulty, retries, threshold, settings, cohort, null, null);
    }

    private ChallengeSettingsBody settings(String policy) {
        return new ChallengeSettingsBody(policy, null, null, null, null, null, 100, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
