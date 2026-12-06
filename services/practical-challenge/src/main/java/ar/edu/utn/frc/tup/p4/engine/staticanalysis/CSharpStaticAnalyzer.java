package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.CodeLocation;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.BadCatch;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.CSharpMethod;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.CSharpName;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.CSharpType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.ConsoleCall;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.Literal;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.Spot;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.UnusedLocal;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Static analyzer for C#, built on the tree-sitter grammar already used by the JavaScript criteria.
 * It scores complexity from branching and nesting, and style from the C# conventions (PascalCase types,
 * methods and properties; camelCase parameters, locals and fields), method length, duplicated literals
 * and the optional checks the rubric selects. It only reads the syntax tree: nothing is compiled or run.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.CommentSize", "PMD.CyclomaticComplexity",
    "PMD.AvoidInstantiatingObjectsInLoops", "PMD.IdenticalCatchBranches"})
public final class CSharpStaticAnalyzer implements StaticAnalyzer {

    /** Highest possible value of a static score. */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /** Decimal places kept in a static score. */
    private static final int SCORE_SCALE = 2;

    /** Points subtracted per decision point above a straight-line callable. */
    private static final BigDecimal COMPLEXITY_PENALTY_PER_BRANCH = BigDecimal.valueOf(6);

    /** Points subtracted per level of nesting reached by the deepest callable. */
    private static final BigDecimal NESTING_PENALTY_PER_LEVEL = BigDecimal.valueOf(8);

    /** Points subtracted per declaration that breaks the naming convention. */
    private static final BigDecimal NAMING_PENALTY = BigDecimal.valueOf(10);

    /** Points subtracted per callable over the line threshold. */
    private static final BigDecimal LONG_METHOD_PENALTY = BigDecimal.valueOf(8);

    /** Points subtracted per string literal repeated across the solution. */
    private static final BigDecimal DUPLICATE_LITERAL_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per unused local variable. */
    private static final BigDecimal UNUSED_CODE_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per empty, broad or catch-all catch. */
    private static final BigDecimal BAD_CATCH_PENALTY = BigDecimal.valueOf(8);

    /** Points subtracted per method that prints to the console outside {@code Main}. */
    private static final BigDecimal CONSOLE_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per type that is too large. */
    private static final BigDecimal LARGE_CLASS_PENALTY = BigDecimal.valueOf(8);

    /** Line span above which a callable is considered too long. */
    private static final int LONG_METHOD_LINE_THRESHOLD = 30;

    /** Methods and constructors a type may declare before it is considered too large. */
    private static final int LARGE_CLASS_METHOD_THRESHOLD = 15;

    /** Line span above which a type is considered too large. */
    private static final int LARGE_CLASS_LINE_THRESHOLD = 300;

    /** Nesting depth from which a callable gets a finding. */
    private static final int NESTING_REPORT_THRESHOLD = 3;

    /** Cyclomatic complexity above which a callable gets a finding. */
    private static final int CYCLOMATIC_REPORT_THRESHOLD = 5;

    /** Number of nested loops that is reported as a cubic pattern. */
    private static final int TRIPLE_LOOP_DEPTH = 3;

    /** Minimum length a string literal needs to count towards duplication. */
    private static final int MIN_DUPLICATE_LITERAL_LENGTH = 3;

    /** Occurrences a literal needs before it is considered duplicated. */
    private static final int SINGLE_OCCURRENCE = 1;

    /** Expected naming convention for types, methods and properties. */
    private static final Pattern PASCAL_CASE = Pattern.compile("^[A-Z][a-zA-Z0-9]*$");

    /** Expected naming convention for parameters and local variables. */
    private static final Pattern CAMEL_CASE = Pattern.compile("^[a-z][a-zA-Z0-9]*$");

    /** Expected naming convention for fields, where a leading underscore is idiomatic. */
    private static final Pattern FIELD_CAMEL_CASE = Pattern.compile("^_?[a-z][a-zA-Z0-9]*$");

    /** Category of a method nested too deeply. */
    static final String CATEGORY_NESTING = "NESTING";

    /** Category of a method with too many decision points. */
    static final String CATEGORY_CYCLOMATIC = "CYCLOMATIC";

    /** Category of three nested loops. */
    static final String CATEGORY_TRIPLE_LOOP = "TRIPLE_LOOP";

    /** Category of a name that breaks the naming convention. */
    static final String CATEGORY_NAMING = "NAMING";

    /** Category of a callable that is too long. */
    static final String CATEGORY_LONG_METHOD = "LONG_METHOD";

    /** Category of a repeated string literal. */
    static final String CATEGORY_DUPLICATE_LITERAL = "DUPLICATE_LITERAL";

    /** Category of a local variable that is never read. */
    static final String CATEGORY_UNUSED_CODE = "UNUSED_CODE";

    /** Category of an empty or overly broad catch. */
    static final String CATEGORY_BAD_CATCH = "EMPTY_OR_BROAD_CATCH";

    /** Category of console output outside {@code Main}. */
    static final String CATEGORY_CONSOLE = "SYSTEM_OUT_OUTSIDE_MAIN";

    /** Category of a type that is too large. */
    static final String CATEGORY_LARGE_CLASS = "LARGE_CLASS";

    /** Category of a project the analyzer could not read. */
    static final String CATEGORY_ANALYSIS_UNAVAILABLE = "ANALYSIS_UNAVAILABLE";

    /** Texts of the findings. */
    private final FeedbackMessages messages;

    /** Creates an analyzer whose findings are written in the language of the student. */
    public CSharpStaticAnalyzer() {
        this(FeedbackMessages.forStudent());
    }

    /**
     * Creates an analyzer that reads the texts of its findings from the given bundle.
     * @param feedbackMessages the texts of the findings
     */
    public CSharpStaticAnalyzer(FeedbackMessages feedbackMessages) {
        this.messages = feedbackMessages;
    }

    /** {@inheritDoc} */
    @Override
    public ProgrammingLanguage language() {
        return ProgrammingLanguage.CSHARP;
    }

    /** {@inheritDoc} */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files) {
        return analyze(files, StyleCheck.defaults());
    }

    /** {@inheritDoc} */
    @Override
    public Set<StyleCheck> styleCatalog() {
        return StyleCheck.all();
    }

    /** {@inheritDoc} */
    @Override
    public Set<StyleCheck> defaultStyleChecks() {
        return StyleCheck.defaults();
    }

    /** {@inheritDoc} */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files, Set<StyleCheck> styleChecks) {
        CSharpProject project;
        try {
            project = CSharpProject.of(files);
        } catch (StaticAnalysisUnavailableException unavailable) {
            return unavailable(unavailable.getMessage());
        } catch (RuntimeException | LinkageError failure) {
            return unavailable(failure.getMessage());
        }
        if (project.isEmpty()) {
            return unavailable("The solution has no C# source file to analyze");
        }
        if (project.hasErrors()) {
            return unavailable("The C# source has syntax errors, so it cannot be scored statically");
        }
        List<CSharpMethod> methods = project.methods();
        BigDecimal averageExtraBranches = averageExtraBranches(methods);
        BigDecimal maxNesting = maxNesting(methods);
        BigDecimal complexityScore = clamp(MAX_SCORE
                .subtract(averageExtraBranches.multiply(COMPLEXITY_PENALTY_PER_BRANCH))
                .subtract(maxNesting.multiply(NESTING_PENALTY_PER_LEVEL)));
        List<FeedbackItem> complexityIssues = complexityIssues(methods, project.tripleLoops());
        List<FeedbackItem> styleIssues = styleIssues(project, styleChecks);
        BigDecimal styleScore = clamp(MAX_SCORE.subtract(penalties(styleIssues)));
        return StaticAnalysisReport.builder()
                .complexityScore(complexityScore)
                .styleScore(styleScore)
                .cyclomaticComplexity(averageExtraBranches.intValue() + 1)
                .maxNestingDepth(maxNesting.intValue())
                .complexityFindings(messagesOf(complexityIssues))
                .styleFindings(messagesOf(styleIssues))
                .complexityIssues(List.copyOf(complexityIssues))
                .styleIssues(List.copyOf(styleIssues))
                .parseFailure(false)
                .build();
    }

    private StaticAnalysisReport unavailable(String reason) {
        String detail = reason == null || reason.isBlank() ? "unknown reason" : reason;
        FeedbackItem item = FeedbackItem.general(FeedbackSource.STATIC, CATEGORY_ANALYSIS_UNAVAILABLE,
                FeedbackSeverity.WARNING, DimensionType.COMPLEXITY, messages.get("static.analysisUnavailable", detail))
                .withMessage("static.analysisUnavailable", detail);
        return StaticAnalysisReport.builder()
                .parseFailure(true)
                .unavailableReason(detail)
                .cyclomaticComplexity(0)
                .maxNestingDepth(0)
                .complexityFindings(List.of(item.message()))
                .complexityIssues(List.of(item))
                .styleFindings(List.of())
                .styleIssues(List.of())
                .build();
    }

    private static BigDecimal averageExtraBranches(List<CSharpMethod> methods) {
        if (methods.isEmpty()) {
            return BigDecimal.ZERO;
        }
        int total = methods.stream().mapToInt(method -> method.complexity() - 1).sum();
        return BigDecimal.valueOf(total).divide(BigDecimal.valueOf(methods.size()), SCORE_SCALE,
                RoundingMode.HALF_UP);
    }

    private static BigDecimal maxNesting(List<CSharpMethod> methods) {
        return BigDecimal.valueOf(methods.stream().mapToInt(CSharpMethod::nesting).max().orElse(0));
    }

    private List<FeedbackItem> complexityIssues(List<CSharpMethod> methods, List<Spot> tripleLoops) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (CSharpMethod method : methods) {
            if (method.nesting() >= NESTING_REPORT_THRESHOLD) {
                issues.add(item(DimensionType.COMPLEXITY, CATEGORY_NESTING,
                        location(method.file(), method.name(), method.nestingLine()),
                        messages.get("static.nesting", method.nesting(), NESTING_REPORT_THRESHOLD),
                        "static.nesting", method.nesting(), NESTING_REPORT_THRESHOLD));
            }
            if (method.complexity() > CYCLOMATIC_REPORT_THRESHOLD) {
                int extra = method.complexity() - 1;
                issues.add(item(DimensionType.COMPLEXITY, CATEGORY_CYCLOMATIC,
                        location(method.file(), method.name(), method.line()),
                        messages.get("static.cyclomatic", method.complexity(), extra, CYCLOMATIC_REPORT_THRESHOLD),
                        "static.cyclomatic", method.complexity(), extra, CYCLOMATIC_REPORT_THRESHOLD));
            }
        }
        for (Spot loop : tripleLoops) {
            issues.add(item(DimensionType.COMPLEXITY, CATEGORY_TRIPLE_LOOP,
                    location(loop.file(), loop.method(), loop.line()),
                    messages.get("static.tripleLoop", TRIPLE_LOOP_DEPTH), "static.tripleLoop", TRIPLE_LOOP_DEPTH));
        }
        return issues;
    }

    private List<FeedbackItem> styleIssues(CSharpProject project, Set<StyleCheck> checks) {
        List<FeedbackItem> issues = new ArrayList<>();
        if (checks.contains(StyleCheck.NAMING)) {
            issues.addAll(namingIssues(project.names()));
        }
        if (checks.contains(StyleCheck.LONG_METHOD)) {
            issues.addAll(longMethodIssues(project.methods()));
        }
        if (checks.contains(StyleCheck.DUPLICATE_LITERAL)) {
            issues.addAll(duplicateLiteralIssues(project.literals()));
        }
        if (checks.contains(StyleCheck.UNUSED_CODE)) {
            issues.addAll(unusedIssues(project.unusedLocals()));
        }
        if (checks.contains(StyleCheck.EMPTY_OR_BROAD_CATCH)) {
            issues.addAll(badCatchIssues(project.badCatches()));
        }
        if (checks.contains(StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN)) {
            issues.addAll(consoleIssues(project.consoleCallsOutsideMain()));
        }
        if (checks.contains(StyleCheck.LARGE_CLASS)) {
            issues.addAll(largeClassIssues(project.types()));
        }
        return issues;
    }

    private List<FeedbackItem> namingIssues(List<CSharpName> names) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (CSharpName name : names) {
            if (followsConvention(name)) {
                continue;
            }
            String subject = messages.get("static.naming.subject." + subjectOf(name.kind()));
            String convention = messages.get("static.naming." + conventionOf(name.kind()));
            issues.add(item(DimensionType.STYLE, CATEGORY_NAMING, location(name.file(), null, name.line()),
                    messages.get("static.naming", subject, name.name(), convention),
                    "static.naming", subject, name.name(), convention));
        }
        return issues;
    }

    private static boolean followsConvention(CSharpName name) {
        return switch (name.kind()) {
            case TYPE, METHOD, PROPERTY -> PASCAL_CASE.matcher(name.name()).matches();
            case FIELD -> name.constant() ? PASCAL_CASE.matcher(name.name()).matches()
                    || camelCaseOrUnderscore(name.name()) : camelCaseOrUnderscore(name.name());
            case VARIABLE, PARAMETER -> CAMEL_CASE.matcher(name.name()).matches();
        };
    }

    private static boolean camelCaseOrUnderscore(String name) {
        return CAMEL_CASE.matcher(name).matches() || FIELD_CAMEL_CASE.matcher(name).matches();
    }

    private static String subjectOf(CSharpProject.Kind kind) {
        return switch (kind) {
            case TYPE -> "type";
            case METHOD -> "method";
            case PROPERTY -> "property";
            case FIELD -> "field";
            case PARAMETER -> "parameter";
            case VARIABLE -> "variable";
        };
    }

    private static String conventionOf(CSharpProject.Kind kind) {
        return switch (kind) {
            case TYPE, METHOD, PROPERTY -> "pascalCase";
            case FIELD, PARAMETER, VARIABLE -> "camelCase";
        };
    }

    private List<FeedbackItem> longMethodIssues(List<CSharpMethod> methods) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (CSharpMethod method : methods) {
            if (method.length() > LONG_METHOD_LINE_THRESHOLD) {
                issues.add(item(DimensionType.STYLE, CATEGORY_LONG_METHOD,
                        location(method.file(), method.name(), method.line()),
                        messages.get("static.longMethod", method.length(), LONG_METHOD_LINE_THRESHOLD),
                        "static.longMethod", method.length(), LONG_METHOD_LINE_THRESHOLD));
            }
        }
        return issues;
    }

    private List<FeedbackItem> duplicateLiteralIssues(List<Literal> literals) {
        Map<String, List<Literal>> byText = new LinkedHashMap<>();
        for (Literal literal : literals) {
            if (literal.text() != null && literal.text().length() >= MIN_DUPLICATE_LITERAL_LENGTH) {
                byText.computeIfAbsent(literal.text(), key -> new ArrayList<>()).add(literal);
            }
        }
        List<FeedbackItem> issues = new ArrayList<>();
        for (Map.Entry<String, List<Literal>> entry : byText.entrySet()) {
            if (entry.getValue().size() > SINGLE_OCCURRENCE) {
                Literal first = entry.getValue().get(0);
                issues.add(item(DimensionType.STYLE, CATEGORY_DUPLICATE_LITERAL,
                        location(first.file(), null, first.line()),
                        messages.get("static.duplicateLiteral", entry.getKey(), entry.getValue().size()),
                        "static.duplicateLiteral", entry.getKey(), entry.getValue().size()));
            }
        }
        return issues;
    }

    private List<FeedbackItem> unusedIssues(List<UnusedLocal> locals) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (UnusedLocal local : locals) {
            issues.add(item(DimensionType.STYLE, CATEGORY_UNUSED_CODE,
                    location(local.file(), local.method(), local.line()),
                    messages.get("static.unusedVariable", local.name()), "static.unusedVariable", local.name()));
        }
        return issues;
    }

    private List<FeedbackItem> badCatchIssues(List<BadCatch> catches) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (BadCatch badCatch : catches) {
            String key = switch (badCatch.reason()) {
                case EMPTY -> "static.emptyCatch";
                case BROAD -> "static.broadCatch";
                case CATCH_ALL -> "static.broadCatchAll";
            };
            Object[] arguments = badCatch.reason() == CSharpProject.CatchReason.BROAD
                    ? new Object[] {badCatch.type()} : new Object[0];
            issues.add(item(DimensionType.STYLE, CATEGORY_BAD_CATCH,
                    location(badCatch.file(), badCatch.method(), badCatch.line()), messages.get(key, arguments),
                    key, arguments));
        }
        return issues;
    }

    private List<FeedbackItem> consoleIssues(List<ConsoleCall> calls) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ConsoleCall call : calls) {
            issues.add(item(DimensionType.STYLE, CATEGORY_CONSOLE, location(call.file(), call.method(), call.line()),
                    messages.get("static.systemOut", call.calls()), "static.systemOut", call.calls()));
        }
        return issues;
    }

    private List<FeedbackItem> largeClassIssues(List<CSharpType> types) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (CSharpType type : types) {
            if (!type.declarationOnly() && (type.methods() > LARGE_CLASS_METHOD_THRESHOLD
                    || type.length() > LARGE_CLASS_LINE_THRESHOLD)) {
                issues.add(item(DimensionType.STYLE, CATEGORY_LARGE_CLASS, location(type.file(), null, type.line()),
                        messages.get("static.largeClass", type.name(), type.methods(), type.length(),
                                LARGE_CLASS_METHOD_THRESHOLD, LARGE_CLASS_LINE_THRESHOLD),
                        "static.largeClass", type.name(), type.methods(), type.length(),
                        LARGE_CLASS_METHOD_THRESHOLD, LARGE_CLASS_LINE_THRESHOLD));
            }
        }
        return issues;
    }

    private BigDecimal penalties(List<FeedbackItem> issues) {
        BigDecimal total = BigDecimal.ZERO;
        for (FeedbackItem issue : issues) {
            total = total.add(penaltyOf(issue.category()));
        }
        return total;
    }

    private static BigDecimal penaltyOf(String category) {
        return switch (category) {
            case CATEGORY_NAMING -> NAMING_PENALTY;
            case CATEGORY_LONG_METHOD -> LONG_METHOD_PENALTY;
            case CATEGORY_DUPLICATE_LITERAL -> DUPLICATE_LITERAL_PENALTY;
            case CATEGORY_UNUSED_CODE -> UNUSED_CODE_PENALTY;
            case CATEGORY_BAD_CATCH -> BAD_CATCH_PENALTY;
            case CATEGORY_CONSOLE -> CONSOLE_PENALTY;
            case CATEGORY_LARGE_CLASS -> LARGE_CLASS_PENALTY;
            default -> BigDecimal.ZERO;
        };
    }

    private static CodeLocation location(String file, String method, int line) {
        return new CodeLocation(file, method, line == 0 ? null : line, null);
    }

    private FeedbackItem item(DimensionType dimension, String category, CodeLocation location, String message,
            String messageKey, Object... arguments) {
        return FeedbackItem.at(FeedbackSource.STATIC, category, FeedbackSeverity.WARNING, dimension, location, message)
                .withMessage(messageKey, arguments);
    }

    private static List<String> messagesOf(List<FeedbackItem> issues) {
        return issues.stream().map(FeedbackItem::message).toList();
    }

    private static BigDecimal clamp(BigDecimal score) {
        if (score.compareTo(MAX_SCORE) > 0) {
            return MAX_SCORE.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        if (score.signum() < 0) {
            return BigDecimal.ZERO.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        return score.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }
}
