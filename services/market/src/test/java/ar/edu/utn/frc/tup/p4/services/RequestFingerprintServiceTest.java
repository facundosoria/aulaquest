package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.RequestFingerprintServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestFingerprintServiceTest {

    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Long OFFER_ID = 1L;
    private static final String KNOWN_SHA256_VECTOR =
            "6b829d0b73e854d67b2377bf284efdc8b31802199faaae37511ecd7fc0ffd81c";
    private static final Long GOAL_ID = 7L;
    private static final BigDecimal AMOUNT = new BigDecimal("200");
    private static final String HEX_PATTERN = "^[0-9a-f]{64}$";

    private RequestFingerprintService fingerprintService;

    @BeforeEach
    void setUp() {
        fingerprintService = new RequestFingerprintServiceImpl();
    }

    @Test
    @DisplayName("Returns the known SHA-256 hex digest for the canonical input")
    void fingerprint_shouldReturnKnownSha256_forCanonicalInput() {
        String result = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);

        assertEquals(KNOWN_SHA256_VECTOR, result);
    }

    @Test
    @DisplayName("Is deterministic when called twice with the same input")
    void fingerprint_shouldBeDeterministic_whenCalledTwiceWithSameInput() {
        String first = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);
        String second = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);

        assertEquals(first, second);
    }

    @Test
    @DisplayName("Returns exactly 64 lowercase hex characters")
    void fingerprint_shouldReturn64LowercaseHexChars() {
        String result = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);

        assertTrue(result.matches(HEX_PATTERN));
    }

    @Test
    @DisplayName("Differs when offerId changes")
    void fingerprint_shouldDiffer_whenOfferIdChanges() {
        String original = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);
        String changed = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID + 1);

        assertNotEquals(original, changed);
    }

    @Test
    @DisplayName("Differs when studentId changes")
    void fingerprint_shouldDiffer_whenStudentIdChanges() {
        String original = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);
        String changed = fingerprintService.fingerprint("usr-student-002", COURSE_ID, OFFER_ID);

        assertNotEquals(original, changed);
    }

    @Test
    @DisplayName("Differs when courseId changes")
    void fingerprint_shouldDiffer_whenCourseIdChanges() {
        String original = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID);
        String changed = fingerprintService.fingerprint(STUDENT_ID, "COURSE_OTHER_9999", OFFER_ID);

        assertNotEquals(original, changed);
    }

    @Test
    @DisplayName("Does not collide when a delimiter-like substring shifts across the studentId/courseId boundary")
    void fingerprint_shouldNotCollide_whenDelimiterLikeContentShiftsAcrossFieldBoundary() {
        String first = fingerprintService.fingerprint("a|courseId=b", "c", OFFER_ID);
        String second = fingerprintService.fingerprint("a", "b|courseId=c", OFFER_ID);

        assertNotEquals(first, second);
    }

    @Test
    @DisplayName("Throws when studentId is null")
    void fingerprint_shouldThrow_whenStudentIdIsNull() {
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprint(null, COURSE_ID, OFFER_ID));
    }

    @Test
    @DisplayName("Throws when courseId is null")
    void fingerprint_shouldThrow_whenCourseIdIsNull() {
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprint(STUDENT_ID, null, OFFER_ID));
    }

    @Test
    @DisplayName("Throws when offerId is null")
    void fingerprint_shouldThrow_whenOfferIdIsNull() {
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, null));
    }

    @Test
    @DisplayName("Contribution fingerprint is a deterministic 64-char lowercase hex digest")
    void fingerprintContribution_shouldBeDeterministicHex_whenCalledTwice() {
        String first = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, AMOUNT);
        String second = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, AMOUNT);

        assertTrue(first.matches(HEX_PATTERN));
        assertEquals(first, second);
    }

    @Test
    @DisplayName("Contribution fingerprint ignores the scale of an equal amount (200 and 200.00)")
    void fingerprintContribution_shouldMatch_whenAmountOnlyDiffersInScale() {
        String plain = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, AMOUNT);
        String scaled = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID,
                new BigDecimal("200.00"));

        assertEquals(plain, scaled);
    }

    @Test
    @DisplayName("Contribution fingerprint changes with the student, the course, the goal or the amount")
    void fingerprintContribution_shouldChange_whenAnyFieldChanges() {
        String base = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, AMOUNT);

        assertNotEquals(base, fingerprintService.fingerprintContribution("usr-student-002", COURSE_ID, GOAL_ID, AMOUNT));
        assertNotEquals(base, fingerprintService.fingerprintContribution(STUDENT_ID, "COURSE_OTHER", GOAL_ID, AMOUNT));
        assertNotEquals(base, fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, 8L, AMOUNT));
        assertNotEquals(base, fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID,
                new BigDecimal("300")));
    }

    @Test
    @DisplayName("Contribution fingerprint never equals the purchase fingerprint of the same ids")
    void fingerprintContribution_shouldDifferFromPurchase_whenIdsMatch() {
        String purchase = fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, GOAL_ID);
        String contribution = fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, AMOUNT);

        assertNotEquals(purchase, contribution);
    }

    @Test
    @DisplayName("Contribution fingerprint throws when any field is null")
    void fingerprintContribution_shouldThrow_whenAnyFieldIsNull() {
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprintContribution(null, COURSE_ID, GOAL_ID, AMOUNT));
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprintContribution(STUDENT_ID, null, GOAL_ID, AMOUNT));
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, null, AMOUNT));
        assertThrows(NullPointerException.class,
                () -> fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, null));
    }

    @Test
    @DisplayName("Chest fingerprint is a deterministic 64-char hex digest")
    void fingerprintChest_shouldBeDeterministicHex() {
        String first = fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, OFFER_ID);
        String second = fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, OFFER_ID);

        assertEquals(first, second);
        assertTrue(first.matches(HEX_PATTERN));
    }

    @Test
    @DisplayName("Chest fingerprint never equals the direct one for the same id")
    void fingerprintChest_shouldDifferFromDirect_forTheSameId() {
        assertNotEquals(fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID),
                fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, OFFER_ID));
        assertEquals(KNOWN_SHA256_VECTOR, fingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID));
    }

    @Test
    @DisplayName("Chest fingerprint differs by chest, student and course")
    void fingerprintChest_shouldDiffer_whenAnyPartChanges() {
        String original = fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, OFFER_ID);

        assertNotEquals(original, fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, OFFER_ID + 1));
        assertNotEquals(original, fingerprintService.fingerprintChest("usr-student-002", COURSE_ID, OFFER_ID));
        assertNotEquals(original, fingerprintService.fingerprintChest(STUDENT_ID, "COURSE_OTHER_9999", OFFER_ID));
    }

    @Test
    @DisplayName("Chest fingerprint rejects null arguments")
    void fingerprintChest_shouldRejectNulls() {
        assertThrows(NullPointerException.class, () -> fingerprintService.fingerprintChest(null, COURSE_ID, OFFER_ID));
        assertThrows(NullPointerException.class, () -> fingerprintService.fingerprintChest(STUDENT_ID, null, OFFER_ID));
        assertThrows(NullPointerException.class, () -> fingerprintService.fingerprintChest(STUDENT_ID, COURSE_ID, null));
    }
}
