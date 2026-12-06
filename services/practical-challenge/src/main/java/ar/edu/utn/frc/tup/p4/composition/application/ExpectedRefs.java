package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares the refs an editor observed with the canonical ones, with the same convention as the template save:
 * both {@code main} and {@code tests} must be named, and an absent branch is the zero sha.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ExpectedRefs {

    /** Full ref name of main. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Git's zero sha. */
    private static final String ZERO_SHA = "0".repeat(40);

    /** Result of the comparison. */
    public enum Verdict {
        /** The editor is on the current refs. */
        CURRENT,
        /** The editor did not name both refs. */
        INCOMPLETE,
        /** The refs moved since the editor loaded them. */
        STALE
    }

    private ExpectedRefs() {
    }

    /**
     * Compares.
     * @param baseline the canonical refs
     * @param expected what the editor says it observed
     * @return the verdict
     */
    public static Verdict check(Baseline baseline, List<TemplateRefExpectation> expected) {
        Map<String, String> byRef = new HashMap<>();
        if (expected != null) {
            expected.stream().filter(item -> item != null && item.ref() != null)
                    .forEach(item -> byRef.put(item.ref(), item.sha()));
        }
        if (!byRef.containsKey(MAIN_REF) || !byRef.containsKey(TESTS_REF)) {
            return Verdict.INCOMPLETE;
        }
        boolean current = orZero(baseline.mainSha()).equals(byRef.get(MAIN_REF))
                && orZero(baseline.testsSha()).equals(byRef.get(TESTS_REF));
        return current ? Verdict.CURRENT : Verdict.STALE;
    }

    private static String orZero(String sha) {
        return sha == null ? ZERO_SHA : sha;
    }
}
