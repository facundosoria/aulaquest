package ar.edu.utn.frc.tup.p4.engine.feedback;

import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the message of a {@code javac} diagnostic into a sentence a student
 * can act on. The most common mistakes get their own wording, read from the
 * {@link FeedbackMessages} bundle; anything else keeps the compiler's text
 * behind a fixed prefix, so nothing is lost.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
final class CompileMessageTranslator {

    /**
     * Group with the kind of symbol (variable, method, class).
     */
    private static final int SYMBOL_KIND_GROUP = 1;

    /**
     * Group with the name of the symbol.
     */
    private static final int SYMBOL_NAME_GROUP = 2;

    /**
     * Where the wording of each message comes from.
     */
    private final FeedbackMessages messages;

    /**
     * The wording of each known mistake, tried in order.
     */
    private final List<Rule> rules;

    /**
     * Creates the translator.
     * @param feedbackMessages the bundle with the wording of each mistake
     */
    CompileMessageTranslator(FeedbackMessages feedbackMessages) {
        this.messages = feedbackMessages;
        this.rules = List.of(
                fixed("^';' expected.*", "compile.semicolonExpected"),
                fixed("^'\\)' expected.*", "compile.closeParenExpected"),
                fixed("^'\\(' expected.*", "compile.openParenExpected"),
                fixed("^'\\]' expected.*", "compile.closeBracketExpected"),
                fixed("^'\\{' expected.*", "compile.openBraceExpected"),
                fixed("^'\\}' expected.*", "compile.closeBraceExpected"),
                fixed("^<identifier> expected.*", "compile.identifierExpected"),
                fixed("^reached end of file while parsing.*", "compile.reachedEndOfFile"),
                fixed("^class, interface, enum, or record expected.*", "compile.codeOutsideClass"),
                fixed("^illegal start of expression.*", "compile.illegalStartOfExpression"),
                fixed("^illegal start of type.*", "compile.illegalStartOfType"),
                fixed("^not a statement.*", "compile.notAStatement"),
                fixed("^unclosed string literal.*", "compile.unclosedString"),
                fixed("^missing return statement.*", "compile.missingReturn"),
                fixed("^unreachable statement.*", "compile.unreachableStatement"),
                rule("^cannot find symbol.*symbol:\\s*(variable|method|class)\\s+([\\w$]+).*",
                        match -> messages.get("compile.cannotFindSymbol.named",
                                kindOf(match.group(SYMBOL_KIND_GROUP)), match.group(SYMBOL_NAME_GROUP)),
                        "compile.cannotFindSymbol.named", match -> List.of(match.group(1), match.group(2))),
                fixed("^cannot find symbol.*", "compile.cannotFindSymbol.unnamed"),
                rule("^incompatible types: possible lossy conversion from (\\S+) to (\\S+).*",
                        match -> messages.get("compile.lossyConversion", match.group(1), match.group(2)),
                        "compile.lossyConversion", match -> List.of(match.group(1), match.group(2))),
                rule("^incompatible types: (.+) cannot be converted to (.+?)\\)?$",
                        match -> messages.get("compile.incompatibleTypes.detailed", match.group(1),
                                match.group(2)), "compile.incompatibleTypes.detailed",
                        match -> List.of(match.group(1), match.group(2))),
                fixed("^incompatible types.*", "compile.incompatibleTypes.generic"),
                rule("^variable (\\S+) might not have been initialized.*",
                        match -> messages.get("compile.variableNotInitialized", match.group(1)),
                        "compile.variableNotInitialized", match -> List.of(match.group(1))),
                rule("^variable (\\S+) is already defined.*",
                        match -> messages.get("compile.variableAlreadyDefined", match.group(1)),
                        "compile.variableAlreadyDefined", match -> List.of(match.group(1))),
                rule("^method (\\S+) is already defined.*",
                        match -> messages.get("compile.methodAlreadyDefined", match.group(1)),
                        "compile.methodAlreadyDefined", match -> List.of(match.group(1))),
                rule("^non-static (variable|method) (\\S+) cannot be referenced from a static context.*",
                        match -> messages.get("compile.nonStaticReference",
                                kindOf(match.group(SYMBOL_KIND_GROUP)), match.group(SYMBOL_NAME_GROUP)),
                        "compile.nonStaticReference", match -> List.of(match.group(1), match.group(2))),
                fixed("^(?:method .* cannot be applied to given types|no suitable method found).*",
                        "compile.argumentsMismatch"),
                fixed("^bad operand types for binary operator.*", "compile.badOperandTypes"),
                // --- C# (csc) ---
                fixed("^; expected.*", "compile.semicolonExpected"),
                fixed("^\\) expected.*", "compile.closeParenExpected"),
                fixed("^\\} expected.*", "compile.closeBraceExpected"),
                fixed("^\\{ expected.*", "compile.openBraceExpected"),
                fixed("^Identifier expected.*", "compile.identifierExpected"),
                named("^Syntax error, '(.+?)' expected.*", "compile.syntaxExpected"),
                named("^The name '(.+?)' does not exist in the current context.*", "compile.nameNotFound"),
                named("^The type or namespace name '(.+?)' could not be found.*", "compile.typeNotFound"),
                named("^'(.+?)' does not contain a definition for '(.+?)'.*", "compile.noDefinition"),
                named("^Cannot implicitly convert type '(.+?)' to '(.+?)'.*", "compile.incompatibleTypes.detailed"),
                fixed("^'.+?': not all code paths return a value.*", "compile.missingReturn"),
                named("^A local variable or function named '(.+?)' is already defined in this scope.*",
                        "compile.variableAlreadyDefined"),
                named("^Use of unassigned local variable '(.+?)'.*", "compile.variableNotInitialized"),
                // --- TypeScript (tsc) ---
                named("^'(.+?)' expected\\.?$", "compile.syntaxExpected"),
                named("^Cannot find name '(.+?)'\\..*", "compile.nameNotFound"),
                named("^Type '(.+?)' is not assignable to type '(.+?)'\\..*", "compile.incompatibleTypes.detailed"),
                named("^Property '(.+?)' does not exist on type '(.+?)'\\..*", "compile.propertyNotFound"),
                named("^Cannot find module '(.+?)'.*", "compile.moduleNotFound"),
                named("^Parameter '(.+?)' implicitly has an 'any' type\\..*", "compile.implicitAny"),
                named("^Argument of type '(.+?)' is not assignable to parameter of type '(.+?)'\\..*",
                        "compile.argumentTypeMismatch"),
                fixed("^Function lacks ending return statement.*", "compile.missingReturn"));
    }

    /**
     * Translates one compiler message.
     * @param message the message as {@code javac} prints it, in English
     * @return the sentence for the student, without a trailing period
     */
    String translate(String message) {
        String clean = message == null ? "" : message.strip();
        for (Rule rule : rules) {
            Matcher matcher = rule.pattern().matcher(clean);
            if (matcher.matches()) {
                return rule.describe().apply(matcher);
            }
        }
        return clean.isEmpty() ? messages.get("compile.unknown.empty")
                : messages.get("compile.unknown.prefixed", clean);
    }

    private String kindOf(String kind) {
        return switch (kind) {
            case "variable" -> messages.get("compile.kind.variable");
            case "method" -> messages.get("compile.kind.method");
            default -> messages.get("compile.kind.class");
        };
    }

    // A rule whose sentence takes the quoted names of the original message as its arguments.
    private Rule named(String regex, String messageKey) {
        return rule(regex, match -> messages.get(messageKey, groups(match).toArray()), messageKey,
                CompileMessageTranslator::groups);
    }

    private static List<Object> groups(Matcher match) {
        List<Object> found = new java.util.ArrayList<>();
        for (int index = 1; index <= match.groupCount(); index++) {
            found.add(match.group(index));
        }
        return found;
    }

    private Rule fixed(String regex, String messageKey) {
        return rule(regex, match -> messages.get(messageKey), messageKey, match -> List.of());
    }

    private static Rule rule(String regex, Function<Matcher, String> describe, String key,
            Function<Matcher, List<Object>> arguments) {
        return new Rule(Pattern.compile(regex, Pattern.DOTALL), describe, key, arguments);
    }

    java.util.Optional<Diagnostic> semanticMessage(String message) {
        String clean = message == null ? "" : message.strip();
        for (Rule rule : rules) {
            Matcher match = rule.pattern().matcher(clean);
            if (match.matches()) {
                return matchedDiagnostic(rule, match);
            }
        }
        return java.util.Optional.empty();
    }

    private static java.util.Optional<Diagnostic> matchedDiagnostic(Rule rule, Matcher match) {
        return java.util.Optional.of(new Diagnostic(rule.messageKey(), rule.arguments().apply(match)));
    }

    record Diagnostic(String key, List<Object> arguments) {
    }

    /**
     * One known mistake: how to recognize it and how to word it.
     *
     * @param pattern matches the compiler message
     * @param describe builds the sentence for the student
     * @param messageKey stable message identity
     * @param arguments extracts safe symbol and type data, never the raw diagnostic
     */
    private record Rule(Pattern pattern, Function<Matcher, String> describe, String messageKey,
            Function<Matcher, List<Object>> arguments) {
    }
}
