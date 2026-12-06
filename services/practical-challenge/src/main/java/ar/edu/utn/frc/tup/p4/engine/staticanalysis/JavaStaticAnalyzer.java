package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.CodeLocation;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.Name;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.Type;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Static analyzer for Java, built on JavaParser. It scores complexity
 * from branching and nesting, and style from naming, method length and
 * literal duplication, purely by parsing the AST: it never compiles or
 * runs the solution. Every finding carries the file, method and line it
 * points at, and a message for the student read from {@link FeedbackMessages}.
 */
@SuppressWarnings({
    "PMD.GodClass",
    "PMD.TooManyMethods",
    "PMD.CommentSize",
    "PMD.AvoidInstantiatingObjectsInLoops"})
public final class JavaStaticAnalyzer implements StaticAnalyzer {

    /**
     * Highest possible value of a static score.
     */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /**
     * Lowest possible value of a static score.
     */
    private static final BigDecimal MIN_SCORE = BigDecimal.ZERO;

    /**
     * Decimal places kept in a static score.
     */
    private static final int SCORE_SCALE = 2;

    /**
     * Points subtracted from the complexity score per decision point a
     * method has above a straight-line method (average across methods).
     */
    private static final BigDecimal COMPLEXITY_PENALTY_PER_BRANCH = BigDecimal.valueOf(6);

    /**
     * Points subtracted from the complexity score per level of nesting
     * reached by the deepest method.
     */
    private static final BigDecimal NESTING_PENALTY_PER_LEVEL = BigDecimal.valueOf(8);

    /**
     * Points subtracted from the style score per declaration that
     * breaks the expected naming convention.
     */
    private static final BigDecimal NAMING_PENALTY = BigDecimal.valueOf(10);

    /**
     * Points subtracted from the style score per method that exceeds
     * {@link #LONG_METHOD_LINE_THRESHOLD} lines.
     */
    private static final BigDecimal LONG_METHOD_PENALTY = BigDecimal.valueOf(8);

    /**
     * Points subtracted from the style score per string literal that
     * appears more than once across the solution.
     */
    private static final BigDecimal DUPLICATE_LITERAL_PENALTY = BigDecimal.valueOf(5);

    /**
     * Line span above which a method is considered too long.
     */
    private static final int LONG_METHOD_LINE_THRESHOLD = 30;

    /**
     * Points subtracted from the style score per unused local variable or import.
     */
    private static final BigDecimal UNUSED_CODE_PENALTY = BigDecimal.valueOf(5);

    /**
     * Points subtracted from the style score per empty or overly broad catch.
     */
    private static final BigDecimal BAD_CATCH_PENALTY = BigDecimal.valueOf(8);

    /**
     * Points subtracted from the style score per method that prints to the
     * console outside {@code main}.
     */
    private static final BigDecimal SYSTEM_OUT_PENALTY = BigDecimal.valueOf(5);

    /**
     * Points subtracted from the style score per class that is too large.
     */
    private static final BigDecimal LARGE_CLASS_PENALTY = BigDecimal.valueOf(8);

    /**
     * Methods a class may declare before it is considered too large.
     */
    private static final int LARGE_CLASS_METHOD_THRESHOLD = 15;

    /**
     * Line span above which a class is considered too large.
     */
    private static final int LARGE_CLASS_LINE_THRESHOLD = 300;

    /**
     * Name of the only method that may print to the console.
     */
    private static final String MAIN_METHOD = "main";

    /**
     * Exceptions that are too generic to catch.
     */
    private static final Set<String> BROAD_EXCEPTIONS = Set.of("Exception", "Throwable");

    /**
     * Nesting depth from which a method gets a finding.
     */
    private static final int NESTING_REPORT_THRESHOLD = 3;

    /**
     * Cyclomatic complexity above which a method gets a finding.
     */
    private static final int CYCLOMATIC_REPORT_THRESHOLD = 5;

    /**
     * Number of nested loops that is reported as a cubic pattern.
     */
    private static final int TRIPLE_LOOP_DEPTH = 3;

    /**
     * Bundle key of the subject of a naming finding about a class, which
     * is the one that expects PascalCase.
     */
    private static final String CLASS_SUBJECT_KEY = "static.naming.subject.class";

    /**
     * Minimum length a string literal needs to count towards
     * duplication, so trivial literals (e.g. {@code ""}, {@code ","})
     * are not flagged.
     */
    private static final int MIN_DUPLICATE_LITERAL_LENGTH = 3;

    /**
     * Category of a method nested too deeply.
     */
    static final String CATEGORY_NESTING = "NESTING";

    /**
     * Category of a method with too many decision points.
     */
    static final String CATEGORY_CYCLOMATIC = "CYCLOMATIC";

    /**
     * Category of three nested loops.
     */
    static final String CATEGORY_TRIPLE_LOOP = "TRIPLE_LOOP";

    /**
     * Category of a name that breaks the naming convention.
     */
    static final String CATEGORY_NAMING = "NAMING";

    /**
     * Category of a name that says nothing about what it holds.
     */
    static final String CATEGORY_NAME_NOT_DESCRIPTIVE = "NAME_NOT_DESCRIPTIVE";

    /**
     * Category of a method that is too long.
     */
    static final String CATEGORY_LONG_METHOD = "LONG_METHOD";

    /**
     * Category of a repeated string literal.
     */
    static final String CATEGORY_DUPLICATE_LITERAL = "DUPLICATE_LITERAL";

    /**
     * Category of a local variable or import that is never used.
     */
    static final String CATEGORY_UNUSED_CODE = "UNUSED_CODE";

    /**
     * Category of an empty or overly broad catch.
     */
    static final String CATEGORY_BAD_CATCH = "EMPTY_OR_BROAD_CATCH";

    /**
     * Category of console output outside {@code main}.
     */
    static final String CATEGORY_SYSTEM_OUT = "SYSTEM_OUT_OUTSIDE_MAIN";

    /**
     * Category of a class that is too large.
     */
    static final String CATEGORY_LARGE_CLASS = "LARGE_CLASS";

    /**
     * Expected naming convention for methods, fields and variables.
     */
    private static final Pattern CAMEL_CASE = Pattern.compile("^[a-z][a-zA-Z0-9]*$");

    /**
     * Expected naming convention for classes and interfaces.
     */
    private static final Pattern PASCAL_CASE = Pattern.compile("^[A-Z][a-zA-Z0-9]*$");

    /**
     * Placeholder names that say nothing about the value they hold.
     */
    private static final Pattern GENERIC_NAME = Pattern.compile(
            "^(data|temp|tmp|aux|var|val|foo|bar|baz|thing|stuff|obj|dato|cosa)\\d*$");

    /**
     * One-letter names that are fine as loop counters.
     */
    private static final Set<String> COUNTER_NAMES = Set.of("i", "j", "k");

    /**
     * Where the texts of the findings come from.
     */
    private final FeedbackMessages messages;

    /**
     * Creates an analyzer whose findings are written in the language of
     * the student.
     */
    public JavaStaticAnalyzer() {
        this(FeedbackMessages.forStudent());
    }

    /**
     * Creates an analyzer that reads the texts of its findings from the
     * given bundle.
     * @param feedbackMessages the texts of the findings
     */
    public JavaStaticAnalyzer(FeedbackMessages feedbackMessages) {
        this.messages = feedbackMessages;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return ProgrammingLanguage.JAVA;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files) {
        return analyze(files, StyleCheck.defaults());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<StyleCheck> styleCatalog() {
        return StyleCheck.all();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<StyleCheck> defaultStyleChecks() {
        return StyleCheck.defaults();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean hasCalibratedPerformance() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files, Set<StyleCheck> styleChecks) {
        List<SourceFile> javaFiles = files.stream().filter(JavaStaticAnalyzer::isJavaSource).toList();
        List<ParsedFile> parsed = parseAll(javaFiles);
        boolean parseFailure = parsed.size() < javaFiles.size();
        List<MethodDeclaration> methods = methodsOf(parsed);
        boolean multiFile = parsed.size() > 1;

        BigDecimal avgExtraBranches = averageExtraBranches(methods);
        BigDecimal maxNesting = maxNestingDepth(methods);
        BigDecimal complexityScore = clamp(MAX_SCORE
                .subtract(avgExtraBranches.multiply(COMPLEXITY_PENALTY_PER_BRANCH))
                .subtract(maxNesting.multiply(NESTING_PENALTY_PER_LEVEL)));

        NamingFindings naming = namingFindings(parsed, multiFile, styleChecks.contains(StyleCheck.NAMING));
        List<FeedbackItem> longMethodIssues = styleChecks.contains(StyleCheck.LONG_METHOD)
                ? longMethodIssues(parsed, multiFile) : List.of();
        List<FeedbackItem> duplicateIssues = styleChecks.contains(StyleCheck.DUPLICATE_LITERAL)
                ? duplicateLiteralIssues(parsed, multiFile) : List.of();
        List<FeedbackItem> optionalIssues = optionalStyleIssues(parsed, multiFile, styleChecks);
        BigDecimal styleScore = clamp(MAX_SCORE
                .subtract(BigDecimal.valueOf(naming.violations()).multiply(NAMING_PENALTY))
                .subtract(BigDecimal.valueOf(longMethodIssues.size()).multiply(LONG_METHOD_PENALTY))
                .subtract(BigDecimal.valueOf(duplicateIssues.size()).multiply(DUPLICATE_LITERAL_PENALTY))
                .subtract(optionalPenalty(optionalIssues)));

        List<FeedbackItem> complexityIssues = complexityIssues(parsed, multiFile);
        List<FeedbackItem> styleIssues = new ArrayList<>(naming.issues());
        styleIssues.addAll(longMethodIssues);
        styleIssues.addAll(duplicateIssues);
        styleIssues.addAll(optionalIssues);

        return StaticAnalysisReport.builder()
                .complexityScore(complexityScore)
                .styleScore(styleScore)
                .cyclomaticComplexity(avgExtraBranches.intValue() + 1)
                .maxNestingDepth(maxNesting.intValue())
                .complexityFindings(messagesOf(complexityIssues))
                .styleFindings(messagesOf(styleIssues))
                .complexityIssues(List.copyOf(complexityIssues))
                .styleIssues(List.copyOf(styleIssues))
                .parseFailure(parseFailure)
                .build();
    }

    private List<String> messagesOf(List<FeedbackItem> issues) {
        return issues.stream().map(FeedbackItem::message).toList();
    }

    private static boolean isJavaSource(SourceFile file) {
        return file.getPath() != null && file.getPath().endsWith(".java");
    }

    private List<ParsedFile> parseAll(List<SourceFile> files) {
        return files.stream()
                .map(this::parse)
                .flatMap(Optional::stream)
                .toList();
    }

    private Optional<ParsedFile> parse(SourceFile file) {
        ParseResult<CompilationUnit> result = new JavaParser().parse(file.getContent());
        if (!result.isSuccessful()) {
            return Optional.empty();
        }
        return result.getResult().map(unit -> new ParsedFile(fileNameOf(file.getPath()), unit));
    }

    private static String fileNameOf(String path) {
        if (path == null) {
            return null;
        }
        String normalized = path.replace('\\', '/');
        return normalized.substring(normalized.lastIndexOf('/') + 1);
    }

    private List<MethodDeclaration> methodsOf(List<ParsedFile> parsed) {
        return parsed.stream()
                .flatMap(file -> file.unit().findAll(MethodDeclaration.class).stream())
                .toList();
    }

    private BigDecimal averageExtraBranches(List<MethodDeclaration> methods) {
        if (methods.isEmpty()) {
            return BigDecimal.ZERO;
        }
        int totalExtraBranches = methods.stream().mapToInt(method -> cyclomaticComplexity(method) - 1).sum();
        return BigDecimal.valueOf(totalExtraBranches)
                .divide(BigDecimal.valueOf(methods.size()), SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private int cyclomaticComplexity(MethodDeclaration method) {
        return JavaMetrics.cyclomaticComplexity(method);
    }

    private BigDecimal maxNestingDepth(List<MethodDeclaration> methods) {
        int deepest = methods.stream().mapToInt(method -> nestingOfMethod(method).depth()).max().orElse(0);
        return BigDecimal.valueOf(deepest);
    }

    private Nesting nestingOfMethod(MethodDeclaration method) {
        JavaMetrics.Nesting nesting = JavaMetrics.nestingOf(method);
        return new Nesting(nesting.depth(), nesting.line());
    }

    private boolean isLoop(Node node) {
        return node instanceof ForStmt
                || node instanceof ForEachStmt
                || node instanceof WhileStmt
                || node instanceof DoStmt;
    }

    private List<FeedbackItem> complexityIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (MethodDeclaration method : file.unit().findAll(MethodDeclaration.class)) {
                nestingIssue(file, method, multiFile).ifPresent(issues::add);
                cyclomaticIssue(file, method, multiFile).ifPresent(issues::add);
                tripleLoopIssue(file, method, multiFile).ifPresent(issues::add);
            }
        }
        return issues;
    }

    private Optional<FeedbackItem> nestingIssue(ParsedFile file, MethodDeclaration method, boolean multiFile) {
        Nesting nesting = nestingOfMethod(method);
        if (nesting.depth() < NESTING_REPORT_THRESHOLD) {
            return Optional.empty();
        }
        String message = where(method, nesting.line(), file, multiFile)
                + messages.get("static.nesting", nesting.depth(), NESTING_REPORT_THRESHOLD);
        return Optional.of(issue(DimensionType.COMPLEXITY, CATEGORY_NESTING, FeedbackSeverity.WARNING, file,
                method, nesting.line(), message).withMessage("static.nesting", nesting.depth(), NESTING_REPORT_THRESHOLD));
    }

    private Optional<FeedbackItem> cyclomaticIssue(ParsedFile file, MethodDeclaration method, boolean multiFile) {
        int complexity = cyclomaticComplexity(method);
        if (complexity <= CYCLOMATIC_REPORT_THRESHOLD) {
            return Optional.empty();
        }
        int line = lineOf(method);
        String message = where(method, line, file, multiFile)
                + messages.get("static.cyclomatic", complexity, complexity - 1, CYCLOMATIC_REPORT_THRESHOLD);
        return Optional.of(issue(DimensionType.COMPLEXITY, CATEGORY_CYCLOMATIC, FeedbackSeverity.WARNING, file,
                method, line, message).withMessage("static.cyclomatic", complexity, complexity - 1, CYCLOMATIC_REPORT_THRESHOLD));
    }

    private Optional<FeedbackItem> tripleLoopIssue(ParsedFile file, MethodDeclaration method, boolean multiFile) {
        return method.findAll(Node.class, this::isLoop).stream()
                .filter(loop -> loopDepth(loop) >= TRIPLE_LOOP_DEPTH)
                .findFirst()
                .map(loop -> {
                    int line = lineOf(loop);
                    String message = where(method, line, file, multiFile)
                            + messages.get("static.tripleLoop", TRIPLE_LOOP_DEPTH);
                    return issue(DimensionType.COMPLEXITY, CATEGORY_TRIPLE_LOOP, FeedbackSeverity.WARNING, file,
                            method, line, message).withMessage("static.tripleLoop", TRIPLE_LOOP_DEPTH);
                });
    }

    private int loopDepth(Node loop) {
        int depth = 1;
        Optional<Node> parent = loop.getParentNode();
        while (parent.isPresent() && !(parent.get() instanceof MethodDeclaration)) {
            if (isLoop(parent.get())) {
                depth++;
            }
            parent = parent.get().getParentNode();
        }
        return depth;
    }

    private NamingFindings namingFindings(List<ParsedFile> parsed, boolean multiFile, boolean namingEnabled) {
        NamingFindings all = new NamingFindings(0, List.of());
        for (ParsedFile file : parsed) {
            all = all.plus(methodNaming(file, multiFile, namingEnabled))
                    .plus(variableNaming(file, multiFile, namingEnabled))
                    .plus(classNaming(file, multiFile, namingEnabled));
        }
        return all;
    }

    private NamingFindings methodNaming(ParsedFile file, boolean multiFile, boolean namingEnabled) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (MethodDeclaration method : file.unit().findAll(MethodDeclaration.class)) {
            if (namingEnabled && !CAMEL_CASE.matcher(method.getNameAsString()).matches()) {
                issues.add(namingIssue(file, method, method.getNameAsString(), lineOf(method), "static.naming.subject.method",
                        multiFile));
            }
        }
        return new NamingFindings(issues.size(), issues);
    }

    private NamingFindings variableNaming(ParsedFile file, boolean multiFile, boolean namingEnabled) {
        List<FeedbackItem> issues = new ArrayList<>();
        int violations = 0;
        for (VariableDeclarator variable : file.unit().findAll(VariableDeclarator.class)) {
            String name = variable.getNameAsString();
            if (!CAMEL_CASE.matcher(name).matches()) {
                if (namingEnabled) {
                    violations++;
                    issues.add(namingIssue(file, enclosingMethod(variable), name, lineOf(variable),
                            "static.naming.subject.variable", multiFile));
                }
            } else if (isNotDescriptive(variable)) {
                issues.add(notDescriptiveIssue(file, enclosingMethod(variable), name, lineOf(variable), multiFile));
            }
        }
        return new NamingFindings(violations, issues);
    }

    private NamingFindings classNaming(ParsedFile file, boolean multiFile, boolean namingEnabled) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ClassOrInterfaceDeclaration type : file.unit().findAll(ClassOrInterfaceDeclaration.class)) {
            if (namingEnabled && !PASCAL_CASE.matcher(type.getNameAsString()).matches()) {
                issues.add(namingIssue(file, null, type.getNameAsString(), lineOf(type), "static.naming.subject.class", multiFile));
            }
        }
        return new NamingFindings(issues.size(), issues);
    }

    private FeedbackItem namingIssue(ParsedFile file, MethodDeclaration method, String name, int line, String subjectKey,
            boolean multiFile) {
        String expectedKey = CLASS_SUBJECT_KEY.equals(subjectKey) ? "static.naming.pascalCase"
                : "static.naming.camelCase";
        String message = where(method, line, file, multiFile)
                + messages.get("static.naming", messages.get(subjectKey), name, messages.get(expectedKey));
        return issue(DimensionType.STYLE, CATEGORY_NAMING, FeedbackSeverity.WARNING, file, method, line, message)
                .withMessage(subjectKey.replace("static.naming.subject.", "static.naming."), name);
    }

    private FeedbackItem notDescriptiveIssue(ParsedFile file, MethodDeclaration method, String name, int line,
            boolean multiFile) {
        String message = where(method, line, file, multiFile) + messages.get("static.nameNotDescriptive", name);
        return issue(DimensionType.STYLE, CATEGORY_NAME_NOT_DESCRIPTIVE, FeedbackSeverity.INFO, file, method, line,
                message).withMessage("static.nameNotDescriptive", name);
    }

    private boolean isNotDescriptive(VariableDeclarator variable) {
        String name = variable.getNameAsString();
        return GENERIC_NAME.matcher(name).matches()
                || name.length() == 1 && !COUNTER_NAMES.contains(name) && !isLoopOrCatchVariable(variable);
    }

    private boolean isLoopOrCatchVariable(VariableDeclarator variable) {
        return variable.getParentNode()
                .filter(VariableDeclarationExpr.class::isInstance)
                .flatMap(Node::getParentNode)
                .map(owner -> owner instanceof ForStmt || owner instanceof ForEachStmt)
                .orElse(false);
    }

    private List<FeedbackItem> longMethodIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (MethodDeclaration method : file.unit().findAll(MethodDeclaration.class)) {
                int lines = lengthOf(method);
                if (lines > LONG_METHOD_LINE_THRESHOLD) {
                    int line = lineOf(method);
                    String message = where(method, line, file, multiFile)
                            + messages.get("static.longMethod", lines, LONG_METHOD_LINE_THRESHOLD);
                    issues.add(issue(DimensionType.STYLE, CATEGORY_LONG_METHOD, FeedbackSeverity.WARNING, file,
                            method, line, message).withMessage("static.longMethod", lines, LONG_METHOD_LINE_THRESHOLD));
                }
            }
        }
        return issues;
    }

    private int lengthOf(Node method) {
        int beginLine = method.getBegin().map(position -> position.line).orElse(0);
        int endLine = method.getEnd().map(position -> position.line).orElse(0);
        return endLine - beginLine + 1;
    }

    private List<FeedbackItem> duplicateLiteralIssues(List<ParsedFile> parsed, boolean multiFile) {
        Map<String, List<Occurrence>> occurrencesByLiteral = new LinkedHashMap<>();
        for (ParsedFile file : parsed) {
            for (StringLiteralExpr literal : file.unit().findAll(StringLiteralExpr.class)) {
                if (literal.getValue().length() >= MIN_DUPLICATE_LITERAL_LENGTH) {
                    occurrencesByLiteral.computeIfAbsent(literal.getValue(), key -> new ArrayList<>())
                            .add(new Occurrence(file, literal));
                }
            }
        }
        return occurrencesByLiteral.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> duplicateIssue(entry.getKey(), entry.getValue(), multiFile))
                .toList();
    }

    private FeedbackItem duplicateIssue(String literal, List<Occurrence> occurrences, boolean multiFile) {
        Occurrence first = occurrences.get(0);
        MethodDeclaration method = enclosingMethod(first.literal());
        int line = lineOf(first.literal());
        String message = where(method, line, first.file(), multiFile)
                + messages.get("static.duplicateLiteral", literal, occurrences.size());
        return issue(DimensionType.STYLE, CATEGORY_DUPLICATE_LITERAL, FeedbackSeverity.WARNING, first.file(), method,
                line, message).withMessage("static.duplicateLiteral", literal, occurrences.size());
    }

    private List<FeedbackItem> optionalStyleIssues(List<ParsedFile> parsed, boolean multiFile,
            Set<StyleCheck> styleChecks) {
        List<FeedbackItem> issues = new ArrayList<>();
        if (styleChecks.contains(StyleCheck.UNUSED_CODE)) {
            issues.addAll(unusedCodeIssues(parsed, multiFile));
        }
        if (styleChecks.contains(StyleCheck.EMPTY_OR_BROAD_CATCH)) {
            issues.addAll(badCatchIssues(parsed, multiFile));
        }
        if (styleChecks.contains(StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN)) {
            issues.addAll(systemOutIssues(parsed, multiFile));
        }
        if (styleChecks.contains(StyleCheck.LARGE_CLASS)) {
            issues.addAll(largeClassIssues(parsed, multiFile));
        }
        return issues;
    }

    private BigDecimal optionalPenalty(List<FeedbackItem> optionalIssues) {
        BigDecimal total = BigDecimal.ZERO;
        for (FeedbackItem item : optionalIssues) {
            total = total.add(penaltyOf(item.category()));
        }
        return total;
    }

    private BigDecimal penaltyOf(String category) {
        return switch (category) {
            case CATEGORY_UNUSED_CODE -> UNUSED_CODE_PENALTY;
            case CATEGORY_BAD_CATCH -> BAD_CATCH_PENALTY;
            case CATEGORY_SYSTEM_OUT -> SYSTEM_OUT_PENALTY;
            case CATEGORY_LARGE_CLASS -> LARGE_CLASS_PENALTY;
            default -> BigDecimal.ZERO;
        };
    }

    private List<FeedbackItem> unusedCodeIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (ImportDeclaration declaration : file.unit().getImports()) {
                if (isUnusedImport(file.unit(), declaration)) {
                    issues.add(unusedIssue(file, null, declaration.getName().getIdentifier(), lineOf(declaration),
                            "static.unusedImport", multiFile));
                }
            }
            for (VariableDeclarator variable : file.unit().findAll(VariableDeclarator.class)) {
                if (isUnusedLocal(variable)) {
                    issues.add(unusedIssue(file, enclosingMethod(variable), variable.getNameAsString(),
                            lineOf(variable), "static.unusedVariable", multiFile));
                }
            }
        }
        return issues;
    }

    private boolean isUnusedImport(CompilationUnit unit, ImportDeclaration declaration) {
        if (declaration.isAsterisk() || declaration.isStatic()) {
            return false;
        }
        String simpleName = declaration.getName().getIdentifier();
        boolean usedAsType = unit.findAll(SimpleName.class).stream()
                .anyMatch(name -> name.getIdentifier().equals(simpleName));
        boolean usedAsAnnotation = unit.findAll(Name.class).stream()
                .anyMatch(name -> name.getIdentifier().equals(simpleName)
                        && name.findAncestor(ImportDeclaration.class).isEmpty());
        return !usedAsType && !usedAsAnnotation;
    }

    private boolean isUnusedLocal(VariableDeclarator variable) {
        if (variable.getParentNode().filter(VariableDeclarationExpr.class::isInstance).isEmpty()) {
            return false;
        }
        Optional<CallableDeclaration> owner = variable.findAncestor(CallableDeclaration.class);
        String name = variable.getNameAsString();
        return owner.isPresent() && owner.get().findAll(NameExpr.class).stream()
                .noneMatch(reference -> reference.getNameAsString().equals(name));
    }

    private FeedbackItem unusedIssue(ParsedFile file, MethodDeclaration method, String name, int line,
            String messageKey, boolean multiFile) {
        String message = where(method, line, file, multiFile) + messages.get(messageKey, name);
        return issue(DimensionType.STYLE, CATEGORY_UNUSED_CODE, FeedbackSeverity.WARNING, file, method, line,
                message).withMessage(messageKey, name);
    }

    private List<FeedbackItem> badCatchIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (CatchClause clause : file.unit().findAll(CatchClause.class)) {
                badCatchIssue(file, clause, multiFile).ifPresent(issues::add);
            }
        }
        return issues;
    }

    private Optional<FeedbackItem> badCatchIssue(ParsedFile file, CatchClause clause, boolean multiFile) {
        MethodDeclaration method = enclosingMethod(clause);
        int line = lineOf(clause);
        if (clause.getBody().getStatements().isEmpty()) {
            return Optional.of(badCatchItem(file, method, line, "static.emptyCatch", multiFile));
        }
        return caughtBroadType(clause)
                .map(type -> badCatchItem(file, method, line, "static.broadCatch", multiFile, type));
    }

    private Optional<String> caughtBroadType(CatchClause clause) {
        Type caught = clause.getParameter().getType();
        List<Type> types = caught.isUnionType() ? List.copyOf(caught.asUnionType().getElements()) : List.of(caught);
        return types.stream().map(Type::asString).filter(BROAD_EXCEPTIONS::contains).findFirst();
    }

    private FeedbackItem badCatchItem(ParsedFile file, MethodDeclaration method, int line, String messageKey,
            boolean multiFile, Object... arguments) {
        String message = where(method, line, file, multiFile) + messages.get(messageKey, arguments);
        return issue(DimensionType.STYLE, CATEGORY_BAD_CATCH, FeedbackSeverity.WARNING, file, method, line, message)
                .withMessage(messageKey, arguments);
    }

    private List<FeedbackItem> systemOutIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            Map<Node, List<MethodCallExpr>> callsByOwner = new LinkedHashMap<>();
            for (MethodCallExpr call : file.unit().findAll(MethodCallExpr.class, this::isConsoleOutput)) {
                Node owner = call.findAncestor(CallableDeclaration.class).map(Node.class::cast).orElse(file.unit());
                if (!isMain(owner)) {
                    callsByOwner.computeIfAbsent(owner, key -> new ArrayList<>()).add(call);
                }
            }
            callsByOwner.values().forEach(calls -> issues.add(systemOutIssue(file, calls, multiFile)));
        }
        return issues;
    }

    private boolean isConsoleOutput(MethodCallExpr call) {
        return call.getScope()
                .filter(FieldAccessExpr.class::isInstance)
                .map(FieldAccessExpr.class::cast)
                .filter(access -> "System".equals(access.getScope().toString())
                        && ("out".equals(access.getNameAsString()) || "err".equals(access.getNameAsString())))
                .isPresent();
    }

    private boolean isMain(Node owner) {
        return owner instanceof MethodDeclaration method && MAIN_METHOD.equals(method.getNameAsString());
    }

    private FeedbackItem systemOutIssue(ParsedFile file, List<MethodCallExpr> calls, boolean multiFile) {
        MethodCallExpr first = calls.get(0);
        MethodDeclaration method = enclosingMethod(first);
        int line = lineOf(first);
        String message = where(method, line, file, multiFile) + messages.get("static.systemOut", calls.size());
        return issue(DimensionType.STYLE, CATEGORY_SYSTEM_OUT, FeedbackSeverity.WARNING, file, method, line, message)
                .withMessage("static.systemOut", calls.size());
    }

    private List<FeedbackItem> largeClassIssues(List<ParsedFile> parsed, boolean multiFile) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (ClassOrInterfaceDeclaration type : file.unit().findAll(ClassOrInterfaceDeclaration.class)) {
                int methodCount = type.getMethods().size();
                int lines = lengthOf(type);
                if (!type.isInterface()
                        && (methodCount > LARGE_CLASS_METHOD_THRESHOLD || lines > LARGE_CLASS_LINE_THRESHOLD)) {
                    issues.add(largeClassIssue(file, type, methodCount, lines, multiFile));
                }
            }
        }
        return issues;
    }

    private FeedbackItem largeClassIssue(ParsedFile file, ClassOrInterfaceDeclaration type, int methodCount, int lines,
            boolean multiFile) {
        int line = lineOf(type);
        Object[] arguments = {type.getNameAsString(), methodCount, lines, LARGE_CLASS_METHOD_THRESHOLD,
            LARGE_CLASS_LINE_THRESHOLD};
        String message = where(null, line, file, multiFile) + messages.get("static.largeClass", arguments);
        return issue(DimensionType.STYLE, CATEGORY_LARGE_CLASS, FeedbackSeverity.WARNING, file, null, line, message)
                .withMessage("static.largeClass", arguments);
    }

    private MethodDeclaration enclosingMethod(Node node) {
        return node.findAncestor(MethodDeclaration.class).orElse(null);
    }

    private int lineOf(Node node) {
        return node.getBegin().map(position -> position.line).orElse(0);
    }

    private FeedbackItem issue(DimensionType dimension, String category, FeedbackSeverity severity, ParsedFile file,
            MethodDeclaration method, int line, String message) {
        CodeLocation location = new CodeLocation(file.name(), method == null ? null : method.getNameAsString(),
                line == 0 ? null : line, null);
        return FeedbackItem.at(FeedbackSource.STATIC, category, severity, dimension, location, message);
    }

    private String where(MethodDeclaration method, int line, ParsedFile file, boolean multiFile) {
        String prefix = multiFile && file.name() != null ? messages.get("static.where.file", file.name()) + " " : "";
        if (method == null) {
            return prefix + (line == 0 ? "" : messages.get("static.where.lineOnly", line) + " ");
        }
        String methodText = messages.get("static.where.method", method.getNameAsString());
        return prefix + methodText + (line == 0 ? ": " : ", " + messages.get("static.where.line", line) + ": ");
    }

    private BigDecimal clamp(BigDecimal score) {
        if (score.compareTo(MAX_SCORE) > 0) {
            return MAX_SCORE.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        if (score.compareTo(MIN_SCORE) < 0) {
            return MIN_SCORE.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        return score.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * A parsed file with the name the student knows it by.
     *
     * @param name base name of the file
     * @param unit the parsed source
     */
    private record ParsedFile(String name, CompilationUnit unit) {
    }

    /**
     * Deepest nesting of a method and the line where it is reached.
     *
     * @param depth levels of nesting
     * @param line line where the deepest level is reached
     */
    private record Nesting(int depth, int line) {
    }

    /**
     * A string literal and the file it is in.
     *
     * @param file the file the literal is in
     * @param literal the literal
     */
    private record Occurrence(ParsedFile file, StringLiteralExpr literal) {
    }

    /**
     * Naming violations that cost points, plus every naming issue found.
     *
     * @param violations how many violations cost points
     * @param issues every naming issue, including the ones that cost nothing
     */
    private record NamingFindings(int violations, List<FeedbackItem> issues) {

        NamingFindings plus(NamingFindings other) {
            List<FeedbackItem> merged = new ArrayList<>(issues);
            merged.addAll(other.issues());
            return new NamingFindings(violations + other.violations(), merged);
        }
    }
}
