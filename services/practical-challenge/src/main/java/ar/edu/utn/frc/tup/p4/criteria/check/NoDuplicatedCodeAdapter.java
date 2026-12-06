package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CSharpDuplication;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CpdDuplication;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CpdEngine;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.DuplicationFinder;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * No duplicated code, measured on the tokens of the language, so it works for Java, JavaScript,
 * TypeScript and C# alike. CPD does the tokenizing of the first three; C# brings its own tokenizer,
 * because PMD does not ship one here.
 *
 * <p>The duplicated percentage is the share of non-blank lines that belong to a block of at least the
 * configured number of tokens that appears somewhere else (every copy counts). The score is 100 while the
 * percentage does not pass the limit, and then falls in a straight line to 0 when the whole project is
 * duplicated.
 */
@SuppressWarnings({
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.CommentSize"})
public final class NoDuplicatedCodeAdapter implements LanguageAdapter {

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** Places named in the message of a duplicate. */
    private static final int PLACES_SHOWN = 3;

    /** Language this instance serves. */
    private final ProgrammingLanguage language;

    /** Extensions of the files of the language, with the dot. */
    private final Set<String> extensions;

    /** How the repeated blocks are found for this language. */
    private final DuplicationFinder finder;

    /**
     * Creates the adapter for a language CPD tokenizes.
     * @param served the language
     * @param cpdLanguageId id of the language in CPD
     * @param fileExtensions extensions of its files, with the dot
     * @param cpd the engine that runs CPD
     */
    public NoDuplicatedCodeAdapter(ProgrammingLanguage served, String cpdLanguageId, Set<String> fileExtensions,
            CpdEngine cpd) {
        this(served, fileExtensions, new CpdDuplication(cpd, cpdLanguageId));
    }

    private NoDuplicatedCodeAdapter(ProgrammingLanguage served, Set<String> fileExtensions,
            DuplicationFinder duplicationFinder) {
        this.language = served;
        this.extensions = fileExtensions;
        this.finder = duplicationFinder;
    }

    /**
     * Creates the adapter for C#, whose tokens CPD does not read in this application.
     * @param fileExtensions extensions of its files, with the dot
     * @return the adapter
     */
    public static NoDuplicatedCodeAdapter forCSharp(Set<String> fileExtensions) {
        return new NoDuplicatedCodeAdapter(ProgrammingLanguage.CSHARP, fileExtensions, new CSharpDuplication());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return language;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return Applicability.APPLICABLE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return "";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        List<SourceFile> sources = input.files().stream().filter(this::isSource)
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        Map<String, boolean[]> codeLines = new LinkedHashMap<>();
        int total = 0;
        for (SourceFile source : sources) {
            boolean[] lines = nonBlank(source.getContent());
            codeLines.put(source.getPath(), lines);
            for (boolean line : lines) {
                total += line ? 1 : 0;
            }
        }
        if (total == 0) {
            return CriterionOutcome.notApplicable("No hay código de " + language.displayName() + " para comparar");
        }
        int minTokens = input.integer("min_tokens");
        int limit = input.integer("max_duplicated_percent");
        List<CpdEngine.Duplicate> duplicates;
        try {
            duplicates = finder.find(sources, minTokens);
        } catch (PmdUnavailableException unavailable) {
            return CriterionOutcome.pending(unavailable.getMessage(), finder.tool(), finder.version());
        }
        int duplicated = duplicatedLines(duplicates, codeLines);
        BigDecimal percent = HUNDRED.multiply(BigDecimal.valueOf(duplicated))
                .divide(BigDecimal.valueOf(total), SCALE, RoundingMode.HALF_UP);
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("code_lines", String.valueOf(total));
        measures.put("duplicated_lines", String.valueOf(duplicated));
        measures.put("duplicated_percent", percent.toPlainString());
        measures.put("duplicated_blocks", String.valueOf(duplicates.size()));
        List<String> interpretation = List.of(
                "Se compararon " + sources.size() + " archivos de " + language.displayName() + " con "
                        + finder.label() + " " + finder.version()
                        + " (por tokens: los comentarios y el formato no cuentan)",
                "Se busca código repetido de al menos " + minTokens + " tokens; cada copia cuenta como duplicada",
                "Porcentaje permitido: " + limit + "%. Puntaje: 100 hasta ese porcentaje y luego baja hasta 0 "
                        + "cuando todo el código está duplicado");
        return CriterionOutcome.completed(score(percent, limit), Applicability.APPLICABLE, evidence(duplicates),
                interpretation, measures, finder.tool(), finder.version());
    }

    private BigDecimal score(BigDecimal percent, int limit) {
        if (percent.compareTo(BigDecimal.valueOf(limit)) <= 0 || limit >= HUNDRED.intValue()) {
            return HUNDRED.setScale(SCALE, RoundingMode.HALF_UP);
        }
        return HUNDRED.multiply(HUNDRED.subtract(percent))
                .divide(HUNDRED.subtract(BigDecimal.valueOf(limit)), SCALE, RoundingMode.HALF_UP);
    }

    private boolean isSource(SourceFile file) {
        String path = file.getPath() == null ? "" : file.getPath().toLowerCase(Locale.ROOT);
        return file.getContent() != null && extensions.stream().anyMatch(path::endsWith);
    }

    private boolean[] nonBlank(String content) {
        String[] lines = content.split("\r\n|\r|\n", -1);
        boolean[] marks = new boolean[lines.length + 1];
        for (int index = 0; index < lines.length; index++) {
            marks[index + 1] = !lines[index].isBlank();
        }
        return marks;
    }

    private int duplicatedLines(List<CpdEngine.Duplicate> duplicates, Map<String, boolean[]> codeLines) {
        Map<String, BitSet> marked = new HashMap<>();
        for (CpdEngine.Duplicate duplicate : duplicates) {
            for (CpdEngine.Occurrence place : duplicate.occurrences()) {
                boolean[] code = codeLines.get(place.file());
                if (code == null) {
                    continue;
                }
                BitSet lines = marked.computeIfAbsent(place.file(), key -> new BitSet(code.length));
                for (int line = place.beginLine(); line <= place.endLine() && line < code.length; line++) {
                    if (code[line]) {
                        lines.set(line);
                    }
                }
            }
        }
        return marked.values().stream().mapToInt(BitSet::cardinality).sum();
    }

    private List<Evidence> evidence(List<CpdEngine.Duplicate> duplicates) {
        List<Evidence> findings = new ArrayList<>();
        for (CpdEngine.Duplicate duplicate : duplicates) {
            CpdEngine.Occurrence first = duplicate.occurrences().get(0);
            String places = duplicate.occurrences().stream().limit(PLACES_SHOWN)
                    .map(place -> place.file() + ":" + place.beginLine() + "-" + place.endLine())
                    .collect(Collectors.joining(", "));
            int more = duplicate.occurrences().size() - PLACES_SHOWN;
            findings.add(new Evidence(first.file(), first.beginLine(), "duplicated_block",
                    "Bloque de " + (first.endLine() - first.beginLine() + 1) + " líneas (" + duplicate.tokens()
                            + " tokens) repetido en " + places + (more > 0 ? " y " + more + " lugares más" : "")));
        }
        return findings;
    }
}
