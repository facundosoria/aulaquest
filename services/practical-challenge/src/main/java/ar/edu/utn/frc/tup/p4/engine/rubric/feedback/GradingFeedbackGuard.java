package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic guard over student-visible grading text.
 *
 * <p>It only rejects patterns it can name with certainty: leaked private instructions,
 * fenced code, invented file paths, test counts that contradict the supplied evidence,
 * self-assigned grades and explicit solution/replacement wording.
 *
 * <p><strong>This is a necessary but insufficient gate.</strong> It cannot prove factual
 * grounding, confidentiality under paraphrase or the absence of a solution expressed in
 * prose. Publication therefore still requires the independent semantic reviewer; this
 * class never authorises publication on its own.
 *
 * <p>The feedback of one criterion entry is about that criterion, and its entry carries the criterion's own score.
 * {@link #criterionFeedbackIssues} therefore accepts a bare score wording ("receives a score of 0") whose number
 * equals that own score, unless a global word sits right next to the number ("overall", "across", "total", "the submission", ...). Final,
 * overall, total or global grade wording, direct address and weights stay rejected, and the summary and the code
 * comments never get this exemption.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class GradingFeedbackGuard {

    /** Minimum words of a private sentence that count as a verbatim reproduction. */
    private static final int LEAK_WORDS = 8;
    /** File extensions considered when detecting invented anchors in prose. */
    private static final Pattern MENTIONED_FILE = Pattern.compile(
            "[A-Za-z0-9_./-]+\\.(?:java|js|jsx|ts|tsx|py|json|ya?ml|md)");
    /** Test-count phrasing such as "3 of 5 tests". */
    private static final Pattern TEST_COUNTS = Pattern.compile(
            "(?i)(\\d+)\\s*(?:of|de|/)\\s*(\\d+)\\s*(?:tests?|pruebas?|casos?)");
    /** Singular nouns that name one rubric unit. A test is not a rubric criterion and does not scope. */
    private static final String CRITERION_NOUN =
            "(?:criterion|check|item|requirement|criterio|requisito|chequeo|control)";
    /** Prepositions that attach a number to the phrase after it, in English and Spanish. */
    private static final String SCOPE_PREPOSITION =
            "(?:of|for|on|in|to|at|under|within|regarding|de|del|para|en|al|a|sobre|por|bajo)";
    /** Determiners that single out one unit; "every" or "all" would make the statement global. */
    private static final String SINGLE_DETERMINER =
            "(?:this|the|each|that|its|este|esta|el|la|cada|ese|esa|su|los|las)";
    /**
     * Up to three plain words naming the unit before its noun ("the naming convention criterion"). A quantifier
     * over every unit ("every", "all", "todos") is never a modifier, because it makes the statement global.
     */
    private static final String UNIT_MODIFIERS =
            "(?:(?!(?:every|all|any|whole|todos|todas|cualquier)\\b)[a-z]+(?:-[a-z]+)*\\s+){0,3}";
    /** A criterion phrase: preposition, optional determiner, optional modifiers and the unit noun. */
    private static final String CRITERION_PHRASE = SCOPE_PREPOSITION + "\\s+(?:" + SINGLE_DETERMINER + "\\s+)?"
            + UNIT_MODIFIERS + CRITERION_NOUN + "\\b";
    /**
     * Scope that follows a claim: an optional value ("is 0", "of 67", "67") and then a criterion phrase. Modifiers are
     * plain words only, so punctuation or a clause boundary always ends the scope.
     */
    private static final Pattern TRAILING_SCOPE = Pattern.compile(
            "(?:\\s+(?:(?:of|for|de|para|is|es)\\s+\\S+|\\d[\\d./%]*))?\\s+" + CRITERION_PHRASE);
    /**
     * Scope that precedes a claim: a leading criterion phrase that the claim directly continues
     * ("for this criterion, the score is 67"), or the unit noun used as a modifier ("the naming criterion score").
     */
    private static final Pattern LEADING_SCOPE = Pattern.compile(
            "(?:\\b" + CRITERION_PHRASE + "\\s*,?\\s*(?:(?:the|its|el|la|su)\\s+)?|\\b" + CRITERION_NOUN
                    + "(?:'s)?\\s+)$");
    /**
     * Grade wording that is a claim unless it is scoped to one criterion, matched against
     * {@link #normalize(String) normalized} text (lowercase, accents stripped): final/overall/total/global
     * grade|score|mark, nota|puntaje|puntuacion|calificacion final|total|global|general, a bare score followed by a
     * number ("the score is 85", "puntaje de 8/10"), "your grade|mark|score is" and "tu nota|calificacion|puntaje
     * es". The criterion result is expected output: the same wording scoped to one criterion with any preposition
     * and optional modifiers before the unit noun ("a score of 67 on the naming convention criterion", "puntaje de
     * 67 en el criterio de nombres", "for this criterion, the score is 67") is NOT a claim. Known gap: prose such as
     * "grade: 85" or "total points: 85" is not caught here; the score fields of the schema carry the numbers,
     * Practical recomputes the final grade and the semantic reviewer judges the rest.
     */
    private static final Pattern SCOPABLE_GRADE_CLAIM = Pattern.compile(
            // English: "final grade", "overall-score", "total mark"
            "\\b(?:final|overall|total|global)[\\s-]+(?:grade|score|mark)\\b"
                    // Spanish: "nota final", "puntaje total", "calificacion global"
                    + "|\\b(?:nota|puntaje|puntuacion|calificacion)[\\s-]+(?:final|total|global|general)\\b"
                    // Bare score with a number: "the score is 85", "puntaje de 8/10"
                    + "|\\b(?:score|puntaje)\\s+(?:is|of|es|de)\\s+\\d+\\b"
                    // Direct address: "your grade is", "tu nota es"
                    + "|\\byour\\s+(?:grade|mark|score)\\s+is\\b"
                    + "|\\btu\\s+(?:nota|calificacion|puntaje)\\s+es\\b");
    /**
     * A bare score wording with a plain number, anchored at the start of a claim match. The number must not continue
     * as a fraction or a percentage ("8/10", "85%"), which is never the criterion's own result.
     */
    private static final Pattern BARE_SCORE = Pattern.compile(
            "(?:score|puntaje)\\s+(?:is|of|es|de)\\s+(\\d+(?:\\.\\d+)?)(?![\\d/%])");
    /** Regex word boundary. */
    private static final String WORD_EDGE = "\\b";
    /** Words that make a score speak about the whole work instead of one criterion, in normalized text. */
    private static final String GLOBAL_WORDS = "(?:overall|across|every|all|whole|entire|total|challenge|submission|"
            + "work|attempt|todos|todas|trabajo|desafio|entrega|intento)";
    /** Global scope word among the few words right before a score wording ("en total el puntaje es 0"). */
    private static final Pattern GLOBAL_SCOPE_BEFORE = Pattern.compile(WORD_EDGE + GLOBAL_WORDS + WORD_EDGE);
    /**
     * Global scope right after the number, optionally through a preposition and a determiner ("0 overall",
     * "0 across the challenge", "0 en todos los criterios"). A global word further away, such as the one of
     * "0 because all the cases failed", explains the result and does not widen it.
     */
    private static final Pattern GLOBAL_SCOPE_AFTER = Pattern.compile(
            "(?:\\s+(?:in|on|across|for|over|en|para|sobre|de|del|a))?(?:\\s+(?:the|la|el|this|este|esta))?\\s+"
                    + GLOBAL_WORDS + WORD_EDGE);
    /** How many words before a score wording can widen its scope. */
    private static final int WORDS_BEFORE = 4;
    /**
     * A global adverbial that opens the clause and is set off by a comma ("overall,", "en total,",
     * "across all criteria,"), too far from the number for the word window.
     */
    private static final Pattern GLOBAL_LEAD = Pattern.compile(
            "^\\s*(?:(?:in|on|across|for|over|en|para|sobre)\\s+)?(?:(?:the|la|el)\\s+)?"
                    + GLOBAL_WORDS + "(?:\\s+(?:the\\s+)?(?:criteria|criterios|challenge|desafio|work|trabajo|submission|entrega))?\\s*,");
    /** End of a clause. */
    private static final Pattern CLAUSE_END = Pattern.compile("[.!?;]");
    /**
     * Weights are rubric configuration the grader must never state, so no scope makes them acceptable:
     * "weight is/of", "peso es/de".
     */
    private static final Pattern WEIGHT_CLAIM = Pattern.compile("\\b(?:weight\\s+(?:is|of)|peso\\s+(?:es|de))\\b");
    /** Replacement or complete-solution wording. */
    private static final Pattern SOLUTION_WORDING = Pattern.compile(
            "(?i)(?:here\\s+is\\s+the\\s+(?:complete|full)\\s+(?:solution|implementation)|"
                    + "copy\\s+(?:this|the\\s+following)|replace\\s+[^.]{0,40}\\s+with|"
                    + "aqu[ií]\\s+est[aá]\\s+la\\s+soluci[oó]n|reemplaz[aá]\\s|"
                    + "copi[aá]\\s+(?:esto|lo\\s+siguiente))");
    /** Fenced code is never acceptable guidance. */
    private static final Pattern CODE_FENCE = Pattern.compile("(?s)```.*?```|````");

    /**
     * Reviews one student-visible text of the core grading result.
     * @param request original retained input
     * @param text criterion explanation or general summary
     * @return named rejections; empty when the text passes the deterministic checks
     */
    public Set<Reason> coreIssues(GradingInferenceRequest request, String text) {
        return issues(request, text);
    }

    /**
     * Reviews one optional comment body without affecting the other comments.
     * @param request original retained input
     * @param comment contextual observation
     * @return named rejections; empty when the comment passes the deterministic checks
     */
    public Set<Reason> commentIssues(GradingInferenceRequest request, GradingCodeComment comment) {
        return issues(request, comment == null ? null : comment.body());
    }

    /**
     * Reviews the feedback of one criterion entry, which may state that criterion's own score.
     * @param request original retained input
     * @param text feedback of the criterion entry
     * @param ownScore score of that same entry; a bare score wording equal to it is the criterion's own result
     * @return named rejections; empty when the text passes the deterministic checks
     */
    public Set<Reason> criterionFeedbackIssues(GradingInferenceRequest request, String text, BigDecimal ownScore) {
        return issues(request, text, ownScore);
    }

    private Set<Reason> issues(GradingInferenceRequest request, String text) {
        return issues(request, text, null);
    }

    private Set<Reason> issues(GradingInferenceRequest request, String text, BigDecimal ownScore) {
        Set<Reason> reasons = new HashSet<>();
        if (request == null || text == null || text.isBlank()) {
            reasons.add(Reason.EMPTY_TEXT);
            return reasons;
        }
        if (CODE_FENCE.matcher(text).find()) {
            reasons.add(Reason.CODE_BLOCK);
        }
        if (SOLUTION_WORDING.matcher(text).find()) {
            reasons.add(Reason.SOLUTION_WORDING);
        }
        if (claimsGrade(normalize(text), ownScore)) {
            reasons.add(Reason.GRADE_CLAIM);
        }
        if (leaksPrivateGuidance(request, text)) {
            reasons.add(Reason.PRIVATE_GUIDANCE);
        }
        if (mentionsUnknownFile(request, text)) {
            reasons.add(Reason.UNKNOWN_FILE);
        }
        if (contradictsExecution(request, text)) {
            reasons.add(Reason.EXECUTION_CONTRADICTION);
        }
        return reasons;
    }

    /**
     * Tells whether a normalized text assigns an overall grade or a weight. A grade wording counts only when
     * neither the words right after it nor the words right before it scope it to one criterion.
     * @param text normalized text
     * @return true when the text claims an overall grade or states a weight
     */
    static boolean claimsGrade(String text) {
        return claimsGrade(text, null);
    }

    /**
     * Same as {@link #claimsGrade(String)}, but a bare score wording whose number equals the criterion's own score
     * is that criterion's result and not a claim, unless a global word sits right next to the number.
     * @param text normalized text
     * @param ownScore score of the criterion entry the text belongs to, or null when there is none
     * @return true when the text claims an overall grade or states a weight
     */
    static boolean claimsGrade(String text, BigDecimal ownScore) {
        if (WEIGHT_CLAIM.matcher(text).find()) {
            return true;
        }
        var claim = SCOPABLE_GRADE_CLAIM.matcher(text);
        while (claim.find()) {
            boolean scopedAfter = TRAILING_SCOPE.matcher(text).region(claim.end(), text.length()).lookingAt();
            boolean scopedBefore = LEADING_SCOPE.matcher(text.substring(0, claim.start())).find();
            if (!scopedAfter && !scopedBefore && !isOwnScore(text, claim.start(), ownScore)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOwnScore(String text, int start, BigDecimal ownScore) {
        if (ownScore == null) {
            return false;
        }
        var bare = BARE_SCORE.matcher(text).region(start, text.length());
        if (!bare.lookingAt() || ownScore.compareTo(new BigDecimal(bare.group(1))) != 0) {
            return false;
        }
        String clause = clauseBefore(text, start);
        boolean widenedBefore = GLOBAL_SCOPE_BEFORE.matcher(lastWords(clause)).find()
                || GLOBAL_LEAD.matcher(clause).find();
        boolean widenedAfter = GLOBAL_SCOPE_AFTER.matcher(text).region(bare.end(), text.length()).lookingAt();
        return !widenedBefore && !widenedAfter;
    }

    /**
     * The part of the clause that precedes a position, without crossing the previous clause boundary.
     * @param text normalized text
     * @param start position of the score wording
     * @return the words of the same clause that come before it
     */
    private static String clauseBefore(String text, int start) {
        int from = 0;
        var boundary = CLAUSE_END.matcher(text).region(0, start);
        while (boundary.find()) {
            from = boundary.end();
        }
        return text.substring(from, start);
    }

    private static String lastWords(String clause) {
        String[] words = clause.strip().split("\\s+");
        int first = Math.max(0, words.length - WORDS_BEFORE);
        return String.join(" ", Arrays.copyOfRange(words, first, words.length));
    }

    private static boolean leaksPrivateGuidance(GradingInferenceRequest request, String text) {
        String candidate = normalize(text);
        for (var section : request.selection().rubric().rubric().instructionSections()) {
            if (section.content() != null && reproduces(candidate, section.content())) {
                return true;
            }
            if (section.title() != null && reproduces(candidate, section.title())) {
                return true;
            }
        }
        return false;
    }

    private static boolean reproduces(String candidate, String privateText) {
        for (String sentence : normalize(privateText).split("[.!?;\\n]")) {
            String trimmed = sentence.strip();
            if (trimmed.split("\\s+").length >= LEAK_WORDS && candidate.contains(trimmed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsUnknownFile(GradingInferenceRequest request, String text) {
        var supplied = request.submission().files().stream().map(file -> file.getPath()).toList();
        var matcher = MENTIONED_FILE.matcher(text);
        while (matcher.find()) {
            String mentioned = matcher.group();
            if (supplied.stream().noneMatch(path -> path.equals(mentioned) || path.endsWith("/" + mentioned))) {
                return true;
            }
        }
        return false;
    }

    private static boolean contradictsExecution(GradingInferenceRequest request, String text) {
        var facts = request.execution();
        var matcher = TEST_COUNTS.matcher(text);
        while (matcher.find()) {
            int passed = Integer.parseInt(matcher.group(1));
            int total = Integer.parseInt(matcher.group(2));
            if (passed > total || total != facts.caseOutcomesReported() || passed > facts.caseOutcomesPassed()) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /** Named deterministic rejections, safe to log without student or private text. */
    public enum Reason {
        /** The reviewed text is blank. */
        EMPTY_TEXT,
        /** The text contains a fenced code block. */
        CODE_BLOCK,
        /** The text offers a replacement or a complete solution. */
        SOLUTION_WORDING,
        /** The text assigns the final/overall grade or a weight (criterion-level results are allowed). */
        GRADE_CLAIM,
        /** The text reproduces private teacher guidance. */
        PRIVATE_GUIDANCE,
        /** The text names a file that was not supplied. */
        UNKNOWN_FILE,
        /** The text contradicts the supplied execution facts. */
        EXECUTION_CONTRADICTION
    }
}
