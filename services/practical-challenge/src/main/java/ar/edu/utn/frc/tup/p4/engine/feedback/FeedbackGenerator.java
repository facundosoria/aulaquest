package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.CodeLocation;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds the student-facing feedback, deterministically and ranked by
 * severity, dimension and code location, independently of quality. The texts come from
 * the {@link FeedbackMessages} bundle (Spanish for the student). It
 * unifies four sources, each with its own granularity: the static analysis
 * (line and method), the compiler (file, line and column), the runtime
 * (the line of the student's own code that crashed) and the test cases (only
 * their name). It never reveals the expected output nor any code of the
 * tests: a failed case is named, never explained.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.CommentSize"})
public final class FeedbackGenerator {

    /** Translation key for bounded-detail omission notices. */
    private static final String DETAIL_OMITTED_MESSAGE = "feedback.detailOmitted";

    /**
     * Highest possible score of a dimension, used to compute how many
     * points a dimension lost.
     */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /**
     * Maximum number of items of a completed evaluation.
     */
    private static final int MAX_ITEMS_COMPLETED = 200;

    /**
     * Maximum number of compiler errors shown: the first ones usually
     * explain the rest.
     */
    private static final int MAX_COMPILE_ERRORS = 5;

    /**
     * Maximum number of failed cases named one by one.
     */
    private static final int MAX_FAILED_CASES = 5;

    /**
     * Maximum number of case names in one runtime item.
     */
    private static final int MAX_CASES_PER_RUNTIME_ITEM = 3;

    /**
     * Category of a compiler error.
     */
    static final String CATEGORY_COMPILE_ERROR = "COMPILE_ERROR";

    /**
     * Category of an exception thrown while running.
     */
    static final String CATEGORY_RUNTIME_EXCEPTION = "RUNTIME_EXCEPTION";

    /**
     * Category of a run that exceeded the time budget.
     */
    static final String CATEGORY_TIMEOUT = "TIMEOUT";

    /**
     * Category of a case that did not pass.
     */
    static final String CATEGORY_CASE_FAILED = "CASE_FAILED";

    /**
     * Category of the summary of the cases that did not fit in the list.
     */
    static final String CATEGORY_CASES_MORE = "CASES_MORE";

    /**
     * Category of the message that every case passed.
     */
    static final String CATEGORY_ALL_CASES_PASSED = "ALL_CASES_PASSED";

    /**
     * Category of a performance finding.
     */
    static final String CATEGORY_PERFORMANCE = "PERFORMANCE";

    /**
     * Category of the note that explains why style and the rest add nothing under the correctness minimum.
     */
    static final String CATEGORY_CORRECTNESS_GATE = "CORRECTNESS_GATE";

    /**
     * Category of the note that explains the points the style dimension took off the grade.
     */
    static final String CATEGORY_STYLE_DEDUCTION = "STYLE_DEDUCTION";

    /**
     * Category of a run that is still waiting for the sandbox.
     */
    static final String CATEGORY_PENDING = "PENDING_SANDBOX";

    /**
     * Category of an environment problem that is not the student's fault.
     */
    static final String CATEGORY_ENVIRONMENT = "ENVIRONMENT";

    /**
     * Category of a compile error the compiler gave no position for.
     */
    static final String CATEGORY_COMPILE_UNKNOWN = "COMPILE_UNKNOWN";

    /**
     * Group of the diagnostic pattern with the file name.
     */
    private static final int FILE_GROUP = 1;

    /**
     * Group of the diagnostic pattern with the line.
     */
    private static final int LINE_GROUP = 2;

    /**
     * Group of the diagnostic pattern with the column.
     */
    private static final int COLUMN_GROUP = 3;

    /**
     * Group of the diagnostic pattern with the compiler message.
     */
    private static final int MESSAGE_GROUP = 4;

    /**
     * One diagnostic line as the engine prints it: {@code File.java:14:9: error: message}
     * (the column is optional, as in the output of the {@code javac} command).
     */
    private static final Pattern DIAGNOSTIC = Pattern.compile(
            "^(?:.*[\\\\/])?([\\w$]+\\.java):(\\d+)(?::(\\d+))?:\\s*error:\\s*(.*)$");

    /**
     * One error of {@code csc}: {@code Program.cs(7,22): error CS1002: ; expected [/work/App.csproj]}. The project
     * path at the end is the container's and is left out.
     */
    private static final Pattern CSHARP_DIAGNOSTIC = Pattern.compile(
            "^(?:.*[\\\\/])?(?<file>[^\\\\/()]+\\.cs)\\((?<line>\\d+),(?<column>\\d+)(?:,\\d+,\\d+)?\\):"
                    + "\\s*error\\s+CS\\d+:\\s*(?<text>.*?)"
                    + "(?:\\s+\\[[^\\]]*])?\\s*$");

    /**
     * One error of {@code tsc}, with parentheses ({@code app.ts(12,5): error TS2304: ...}) or with colons
     * ({@code app.ts:12:5 - error TS2304: ...}).
     */
    private static final Pattern TYPESCRIPT_DIAGNOSTIC = Pattern.compile(
            "^(?:.*[\\\\/])?(?<file>[^\\\\/:()]+\\.tsx?)(?:\\((?<line>\\d+),(?<column>\\d+)\\)"
                    + "|:(?<pline>\\d+):(?<pcolumn>\\d+))\\s*[:-]\\s*error\\s+TS\\d+:\\s*(?<text>.*)$");

    /**
     * The line of {@code javac} that names the symbol it could not find.
     */
    private static final Pattern SYMBOL_LINE = Pattern.compile("^\\s*symbol:\\s*(.+)$");

    /**
     * Where the texts of the feedback come from.
     */
    private final FeedbackMessages messages;

    /**
     * Words the compiler's messages for the student.
     */
    private final CompileMessageTranslator translator;

    /**
     * Creates a generator that writes in the language of the student.
     */
    public FeedbackGenerator() {
        this(FeedbackMessages.forStudent());
    }

    /**
     * Creates a generator that reads its texts from the given bundle.
     * @param feedbackMessages the texts of the feedback
     */
    public FeedbackGenerator(FeedbackMessages feedbackMessages) {
        this.messages = feedbackMessages;
        this.translator = new CompileMessageTranslator(feedbackMessages);
    }

    /**
     * Builds the feedback of one evaluation as structured items.
     * @param input the evaluation data the feedback is built from
     * @return the items, most severe and most impactful first
     */
    public List<FeedbackItem> generateItems(FeedbackInput input) {
        if (input.getStatus() == EngineResultStatus.ERROR) {
            List<FeedbackItem> items = new ArrayList<>();
            items.add(FeedbackItem.general(FeedbackSource.CASE, CATEGORY_ENVIRONMENT, FeedbackSeverity.ERROR,
                    DimensionType.CORRECTNESS, messages.get("feedback.environment")).withMessage("feedback.environment"));
            items.addAll(staticItems(input.getStaticReport()));
            return bounded(items);
        }
        if (input.getStatus() == EngineResultStatus.NO_COMPILE) {
            return noCompileItems(input);
        }
        if (input.getStatus() == EngineResultStatus.PARTIAL_PENDING) {
            return partialPendingItems(input);
        }
        return completedItems(input);
    }

    /**
     * Builds the feedback of one evaluation as plain messages, in the same
     * order as {@link #generateItems(FeedbackInput)}.
     * @param input the evaluation data the feedback is built from
     * @return the feedback messages, most severe and most impactful first
     */
    public List<String> generate(FeedbackInput input) {
        return generateItems(input).stream().map(FeedbackItem::message).toList();
    }

    private List<FeedbackItem> noCompileItems(FeedbackInput input) {
        List<FeedbackItem> items = new ArrayList<>(compileItems(input.getCompilationError()));
        items.addAll(staticItems(input.getStaticReport()));
        return bounded(items);
    }

    private List<FeedbackItem> partialPendingItems(FeedbackInput input) {
        List<FeedbackItem> items = new ArrayList<>();
        items.add(FeedbackItem.general(FeedbackSource.CASE, CATEGORY_PENDING, FeedbackSeverity.INFO,
                DimensionType.CORRECTNESS, messages.get("feedback.pending")).withMessage("feedback.pending"));
        items.addAll(staticItems(input.getStaticReport()));
        return bounded(items);
    }

    private List<FeedbackItem> completedItems(FeedbackInput input) {
        List<FeedbackItem> items = new ArrayList<>();
        items.addAll(runtimeItems(input.getRunnerResult()));
        items.addAll(caseItems(input.getRunnerResult()));
        performanceItem(input).ifPresent(items::add);
        items.addAll(staticItems(input.getStaticReport()));
        correctnessGateItem(input).ifPresent(items::add);
        styleDeductionItem(input).ifPresent(items::add);
        allCasesPassed(input).ifPresent(items::add);
        return bounded(items.stream().sorted(Comparator.comparing(FeedbackItem::severity)
                .thenComparing(FeedbackItem::dimension, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(FeedbackItem::file, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(FeedbackItem::line, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList());
    }

    private List<FeedbackItem> bounded(List<FeedbackItem> items) {
        if (items.size() <= MAX_ITEMS_COMPLETED) {
            return List.copyOf(items);
        }
        List<FeedbackItem> shown = new ArrayList<>(items.subList(0, MAX_ITEMS_COMPLETED));
        for (boolean staticSource : List.of(true, false)) {
            if (shown.stream().noneMatch(item -> (item.source() == FeedbackSource.STATIC) == staticSource)) {
                items.stream().filter(item -> (item.source() == FeedbackSource.STATIC) == staticSource).findFirst()
                        .ifPresent(item -> shown.set(shown.size() - 1, item));
            }
        }
        shown.add(FeedbackItem.general(FeedbackSource.STATIC, "DETAIL_OMITTED", FeedbackSeverity.INFO, null,
                messages.get(DETAIL_OMITTED_MESSAGE, items.size() - MAX_ITEMS_COMPLETED, MAX_ITEMS_COMPLETED))
                .withMessage(DETAIL_OMITTED_MESSAGE, items.size() - MAX_ITEMS_COMPLETED, MAX_ITEMS_COMPLETED));
        return List.copyOf(shown);
    }


    private List<FeedbackItem> compileItems(String compilationError) {
        List<FeedbackItem> items = new ArrayList<>();
        String error = compilationError == null ? "" : compilationError;
        String[] lines = error.split("\\R");
        for (int index = 0; index < lines.length; index++) {
            Matcher diagnostic = DIAGNOSTIC.matcher(lines[index].strip());
            if (diagnostic.matches()) {
                items.add(compileItem(diagnostic, symbolDetailAfter(lines, index)));
                continue;
            }
            foreignItem(lines[index].strip()).ifPresent(items::add);
        }
        if (items.isEmpty()) {
            items.add(unlocatedCompileItem(error));
        }
        if (items.size() > MAX_COMPILE_ERRORS) {
            List<FeedbackItem> shown = new ArrayList<>(items.subList(0, MAX_COMPILE_ERRORS));
            shown.add(FeedbackItem.general(FeedbackSource.COMPILE, "DETAIL_OMITTED", FeedbackSeverity.INFO,
                    DimensionType.CORRECTNESS, messages.get(DETAIL_OMITTED_MESSAGE, items.size() - MAX_COMPILE_ERRORS,
                            MAX_COMPILE_ERRORS)).withMessage(DETAIL_OMITTED_MESSAGE,
                            items.size() - MAX_COMPILE_ERRORS, MAX_COMPILE_ERRORS));
            return shown;
        }
        return items;
    }

    private String symbolDetailAfter(String[] lines, int index) {
        for (int next = index + 1; next < lines.length && !DIAGNOSTIC.matcher(lines[next].strip()).matches();
                next++) {
            Matcher symbol = SYMBOL_LINE.matcher(lines[next]);
            if (symbol.matches()) {
                return " (symbol: " + symbol.group(1).strip() + ")";
            }
        }
        return "";
    }

    // An error of the C# or TypeScript compiler, worded for the student like the ones of javac.
    private Optional<FeedbackItem> foreignItem(String text) {
        Matcher csharp = CSHARP_DIAGNOSTIC.matcher(text);
        if (csharp.matches()) {
            return Optional.of(foreignItem(csharp.group("file"), Integer.parseInt(csharp.group("line")),
                    Integer.valueOf(csharp.group("column")), csharp.group("text")));
        }
        Matcher typescript = TYPESCRIPT_DIAGNOSTIC.matcher(text);
        if (typescript.matches()) {
            boolean parenthesized = typescript.group("line") != null;
            return Optional.of(foreignItem(typescript.group("file"),
                    Integer.parseInt(parenthesized ? typescript.group("line") : typescript.group("pline")),
                    Integer.valueOf(parenthesized ? typescript.group("column") : typescript.group("pcolumn")),
                    typescript.group("text")));
        }
        return Optional.empty();
    }

    private FeedbackItem foreignItem(String file, int line, Integer column, String raw) {
        String columnText = messages.get("feedback.compile.column", column);
        String message = messages.get("feedback.compile.located", file, line, columnText,
                translator.translate(raw));
        FeedbackItem item = FeedbackItem.at(FeedbackSource.COMPILE, CATEGORY_COMPILE_ERROR, FeedbackSeverity.ERROR,
                DimensionType.CORRECTNESS, new CodeLocation(file, null, line, column), message);
        return translator.semanticMessage(raw)
                .map(description -> item.withMessage(description.key(), description.arguments().toArray())).orElse(item);
    }

    private FeedbackItem compileItem(Matcher diagnostic, String detail) {
        String file = diagnostic.group(FILE_GROUP);
        int line = Integer.parseInt(diagnostic.group(LINE_GROUP));
        Integer column = diagnostic.group(COLUMN_GROUP) == null ? null
                : Integer.valueOf(diagnostic.group(COLUMN_GROUP));
        String columnText = column == null ? "" : messages.get("feedback.compile.column", column);
        String message = messages.get("feedback.compile.located", file, line, columnText,
                translator.translate(diagnostic.group(MESSAGE_GROUP) + detail));
        FeedbackItem item = FeedbackItem.at(FeedbackSource.COMPILE, CATEGORY_COMPILE_ERROR, FeedbackSeverity.ERROR,
                DimensionType.CORRECTNESS, new CodeLocation(file, null, line, column), message);
        return translator.semanticMessage(diagnostic.group(MESSAGE_GROUP) + detail)
                .map(description -> item.withMessage(description.key(), description.arguments().toArray())).orElse(item);
    }

    private FeedbackItem unlocatedCompileItem(String compilationError) {
        String text = compilationError.isBlank() ? messages.get("feedback.compile.noDetails")
                : compilationError.strip();
        return FeedbackItem.general(FeedbackSource.COMPILE, CATEGORY_COMPILE_UNKNOWN, FeedbackSeverity.ERROR,
                DimensionType.CORRECTNESS, messages.get("feedback.compile.unlocated", text));
    }

    private List<FeedbackItem> runtimeItems(RunnerResult runnerResult) {
        if (runnerResult == null) {
            return List.of();
        }
        Map<RuntimeKey, List<CaseResult>> groups = runnerResult.getCases().stream()
                .filter(result -> !result.isPassed())
                .filter(FeedbackGenerator::mayBeNamed)
                .filter(result -> result.getFailureKind() == CaseFailureKind.EXCEPTION
                        || result.getFailureKind() == CaseFailureKind.TIMEOUT)
                .collect(Collectors.groupingBy(result -> new RuntimeKey(result.getFailureKind(),
                        result.getExceptionType(), result.getErrorFile(), result.getErrorMethod(),
                        result.getErrorLine()), LinkedHashMap::new, Collectors.toList()));
        return groups.entrySet().stream().map(entry -> runtimeItem(entry.getKey(), entry.getValue())).toList();
    }

    /**
     * Whether the feedback may name a case. A suite whose visibility hides its
     * individual tests hides every one of them, so nothing student-facing names
     * it: not the case items, not the runtime hints, and not the counts they
     * carry. The names stay in the evidence of the correction, which is
     * projected by role, so a professor still reads them there.
     * @param result the case the feedback would talk about
     * @return true when the case may be named
     */
    private static boolean mayBeNamed(CaseResult result) {
        return result.getVisibility() == null || !result.getVisibility().hidesIndividualTests();
    }

    private FeedbackItem runtimeItem(RuntimeKey key, List<CaseResult> cases) {
        boolean timeout = key.kind() == CaseFailureKind.TIMEOUT;
        String where = whereOf(key, timeout);
        String message = timeout
                ? messages.get("feedback.runtime.timeout", where, namesOf(cases))
                : messages.get("feedback.runtime.exception", key.exceptionType(), where, namesOf(cases));
        String caseName = cases.size() == 1 ? nameOf(cases.get(0)) : null;
        return new FeedbackItem(FeedbackSource.RUNTIME, timeout ? CATEGORY_TIMEOUT : CATEGORY_RUNTIME_EXCEPTION,
                FeedbackSeverity.ERROR, DimensionType.CORRECTNESS, key.file(), key.method(), key.line(), null,
                caseName, message, null, null).withMessage(timeout ? "feedback.runtime.observedTimeout"
                        : "feedback.runtime.observedException", Objects.toString(key.exceptionType(), ""),
                        cases.stream().map(this::nameOf).distinct().limit(MAX_CASES_PER_RUNTIME_ITEM)
                                .collect(Collectors.joining(", ")));
    }

    private String whereOf(RuntimeKey key, boolean timeout) {
        if (key.line() == null) {
            return "";
        }
        String line = messages.get(timeout ? "feedback.runtime.nearLine" : "feedback.runtime.atLine", key.line());
        return " " + line + (key.method() == null ? "" : " " + messages.get("feedback.runtime.method", key.method()));
    }

    private List<FeedbackItem> caseItems(RunnerResult runnerResult) {
        if (runnerResult == null) {
            return List.of();
        }
        List<CaseResult> failed = runnerResult.getCases().stream()
                .filter(result -> !result.isPassed())
                .filter(FeedbackGenerator::mayBeNamed)
                .filter(result -> result.getFailureKind() != CaseFailureKind.EXCEPTION
                        && result.getFailureKind() != CaseFailureKind.TIMEOUT)
                .toList();
        List<FeedbackItem> items = new ArrayList<>(failed.stream()
                .limit(MAX_FAILED_CASES)
                .map(result -> FeedbackItem.forCase(CATEGORY_CASE_FAILED, FeedbackSeverity.ERROR, nameOf(result),
                        messages.get("feedback.case.failed", nameOf(result))).withMessage("feedback.case.failed", nameOf(result)))
                .toList());
        if (failed.size() > MAX_FAILED_CASES) {
            items.add(FeedbackItem.forCase(CATEGORY_CASES_MORE, FeedbackSeverity.ERROR, null,
                    messages.get("feedback.case.moreFailed", failed.size() - MAX_FAILED_CASES))
                    .withMessage("feedback.case.moreFailed", failed.size() - MAX_FAILED_CASES));
        }
        return items;
    }

    private Optional<FeedbackItem> performanceItem(FeedbackInput input) {
        RunnerResult runnerResult = input.getRunnerResult();
        if (runnerResult == null || runnerResult.getCases().isEmpty() || input.getDimensionResults() == null) {
            return Optional.empty();
        }
        return input.getDimensionResults().stream()
                .filter(result -> result.getDimensionType() == DimensionType.PERFORMANCE)
                .filter(result -> result.getState() == DimensionState.COMPLETED && result.getSubScore() != null)
                .filter(result -> result.getSubScore().compareTo(MAX_SCORE) < 0)
                .findFirst()
                .map(result -> FeedbackItem.general(FeedbackSource.RUNTIME, CATEGORY_PERFORMANCE,
                        FeedbackSeverity.WARNING, DimensionType.PERFORMANCE,
                        messages.get("feedback.performance",
                                result.getSubScore().stripTrailingZeros().toPlainString(),
                                runnerResult.getMetrics().getAvgExecutionTimeMs()
                                        .stripTrailingZeros().toPlainString()))
                        .withMessage("feedback.performance", result.getSubScore().stripTrailingZeros().toPlainString(),
                                runnerResult.getMetrics().getAvgExecutionTimeMs().stripTrailingZeros().toPlainString()));
    }

    /**
     * Says why the other dimensions add nothing when correctness stayed under the profile minimum.
     * @param input what the feedback is built from
     * @return the note, or empty when correctness is not capped or nothing else would have counted
     */
    private Optional<FeedbackItem> correctnessGateItem(FeedbackInput input) {
        if (!input.isCorrectnessCapped() || input.getDimensionResults() == null
                || input.getCorrectnessMinimum() == null) {
            return Optional.empty();
        }
        boolean othersWeighted = input.getDimensionResults().stream()
                .filter(result -> result.getDimensionType() != DimensionType.CORRECTNESS)
                .anyMatch(result -> result.getState() == DimensionState.COMPLETED && result.getWeight() != null
                        && result.getWeight().signum() > 0 && result.getSubScore() != null
                        && result.getSubScore().signum() > 0);
        Optional<DimensionResult> correctness = input.getDimensionResults().stream()
                .filter(result -> result.getDimensionType() == DimensionType.CORRECTNESS
                        && result.getSubScore() != null)
                .findFirst();
        if (!othersWeighted || correctness.isEmpty()) {
            return Optional.empty();
        }
        String score = correctness.get().getSubScore().stripTrailingZeros().toPlainString();
        String minimum = input.getCorrectnessMinimum().stripTrailingZeros().toPlainString();
        return Optional.of(FeedbackItem.general(FeedbackSource.CASE, CATEGORY_CORRECTNESS_GATE,
                FeedbackSeverity.INFO, DimensionType.CORRECTNESS,
                messages.get("feedback.correctnessGate", score, minimum))
                .withMessage("feedback.correctnessGate", score, minimum));
    }

    /**
     * Says how many points the style dimension took off the grade, so a student who passed every case and
     * still sees less than 100 knows which finding group explains the difference.
     * @param input what the feedback is built from
     * @return the note, or empty when style took nothing off the grade or correctness is capped
     */
    private Optional<FeedbackItem> styleDeductionItem(FeedbackInput input) {
        if (input.getDimensionResults() == null || input.isCorrectnessCapped()) {
            return Optional.empty();
        }
        return input.getDimensionResults().stream()
                .filter(result -> result.getDimensionType() == DimensionType.STYLE)
                .filter(result -> result.getState() == DimensionState.COMPLETED && result.getSubScore() != null
                        && result.getWeight() != null)
                .filter(result -> result.getSubScore().compareTo(MAX_SCORE) < 0
                        && result.getWeight().signum() > 0)
                .findFirst()
                .map(result -> {
                    String score = result.getSubScore().stripTrailingZeros().toPlainString();
                    String weight = result.getWeight().stripTrailingZeros().toPlainString();
                    String points = result.getWeight().multiply(MAX_SCORE.subtract(result.getSubScore()))
                            .divide(MAX_SCORE, 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
                    return FeedbackItem.general(FeedbackSource.CASE, CATEGORY_STYLE_DEDUCTION,
                            FeedbackSeverity.INFO, DimensionType.STYLE,
                            messages.get("feedback.styleDeduction", score, weight, points))
                            .withMessage("feedback.styleDeduction", score, weight, points);
                });
    }

    private Optional<FeedbackItem> allCasesPassed(FeedbackInput input) {
        RunnerResult runnerResult = input.getRunnerResult();
        boolean allPassed = runnerResult != null && !runnerResult.getCases().isEmpty()
                && runnerResult.passedCount() == runnerResult.totalCount();
        Optional<DimensionResult> correctness = input.getDimensionResults() == null ? Optional.empty()
                : input.getDimensionResults().stream()
                        .filter(result -> result.getDimensionType() == DimensionType.CORRECTNESS)
                        .filter(result -> result.getState() == DimensionState.COMPLETED && result.getSubScore() != null)
                        .findFirst();
        if (correctness.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal score = correctness.get().getSubScore();
        if (runnerResult != null && runnerResult.getCorrectnessScore() != null
                && score.compareTo(MAX_SCORE) == 0 && !runnerResult.getCases().isEmpty() && !allPassed) {
            return Optional.of(FeedbackItem.general(FeedbackSource.CASE, "RESULT_EVIDENCE_MISMATCH",
                    FeedbackSeverity.WARNING, DimensionType.CORRECTNESS,
                    messages.get("feedback.resultEvidenceMismatch")).withMessage("feedback.resultEvidenceMismatch"));
        }
        if (allPassed && score.compareTo(MAX_SCORE) < 0) {
            return Optional.of(FeedbackItem.general(FeedbackSource.CASE, "REPORTED_CASES_PASSED",
                    FeedbackSeverity.INFO, DimensionType.CORRECTNESS,
                    messages.get("feedback.reportedCasesPassed", score.stripTrailingZeros().toPlainString()))
                    .withMessage("feedback.reportedCasesPassed", score.stripTrailingZeros().toPlainString()));
        }
        return allPassed && score.compareTo(MAX_SCORE) == 0
                ? Optional.of(FeedbackItem.general(FeedbackSource.CASE, CATEGORY_ALL_CASES_PASSED,
                        FeedbackSeverity.INFO, DimensionType.CORRECTNESS,
                        messages.get("feedback.allCasesPassed", runnerResult.totalCount()))
                        .withMessage("feedback.allCasesPassed", runnerResult.totalCount()))
                : Optional.empty();
    }

    private List<FeedbackItem> staticItems(StaticAnalysisReport staticReport) {
        if (staticReport == null) {
            return List.of();
        }
        List<FeedbackItem> items = new ArrayList<>(staticReport.getComplexityIssues());
        items.addAll(staticReport.getStyleIssues());
        return items;
    }

    private String namesOf(List<CaseResult> cases) {
        List<String> names = cases.stream()
                .map(result -> messages.get("feedback.case.quoted", nameOf(result)))
                .distinct()
                .toList();
        String shown = names.stream().limit(MAX_CASES_PER_RUNTIME_ITEM).collect(Collectors.joining(", "));
        return names.size() > MAX_CASES_PER_RUNTIME_ITEM
                ? messages.get("feedback.case.namesMore", shown, names.size() - MAX_CASES_PER_RUNTIME_ITEM)
                : shown;
    }

    private String nameOf(CaseResult result) {
        return result.getDisplayName() == null || result.getDisplayName().isBlank()
                ? Objects.toString(result.getCaseId(), messages.get("feedback.case.unnamed"))
                : result.getDisplayName();
    }

    /**
     * What makes two runtime failures the same one for the student.
     *
     * @param kind exception or timeout
     * @param exceptionType simple name of the exception
     * @param file student's file
     * @param method student's method
     * @param line line in the student's file
     */
    private record RuntimeKey(CaseFailureKind kind, String exceptionType, String file, String method, Integer line) {
    }
}
