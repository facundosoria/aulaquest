package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the student reads about the catalog criteria. The technical summary of each criterion (tool, version,
 * block weight) is for the professor and stays as it is in the stored evidence; the student gets another one with
 * their score and a reinforcement when they meet it. Findings are sorted by the criterion weight, the first ones
 * of each criterion show what was found, why it matters and how to improve it, and the rest are grouped by file.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals", "PMD.AvoidInstantiatingObjectsInLoops"})
final class StudentCriteriaFeedback {

    /** Findings shown in full per criterion; the rest are grouped by file. */
    static final int MAX_PER_CRITERION = 5;

    /** Separator between the criterion and the component in a component criterion id. */
    private static final String COMPONENT_SEPARATOR = "__";

    /**
     * A line of the technical summary: {@code Name [id]: detail}. The id may carry the component, and component
     * ids allow hyphens ({@code clear_naming__web-api}).
     */
    private static final Pattern SUMMARY = Pattern.compile("^(.+?) \\[([a-z0-9_-]+)]: (.*)$", Pattern.DOTALL);

    /** The score and finding count of the detail of a scored criterion. */
    private static final Pattern SCORED = Pattern.compile("^puntaje (\\d+(?:\\.\\d+)?) \\(peso (\\d+(?:\\.\\d+)?)%"
            + " del bloque, (\\d+) hallazgos?\\).*$", Pattern.DOTALL);

    /** Score that meets a criterion. */
    private static final BigDecimal FULL = BigDecimal.valueOf(100);

    /** The student texts. */
    private static final FeedbackMessages MESSAGES = FeedbackMessages.forStudent();

    /** Group of the detail inside a summary line. */
    private static final int DETAIL_GROUP = 3;

    /** Group of the finding count inside the detail of a scored criterion. */
    private static final int FINDINGS_GROUP = 3;

    private StudentCriteriaFeedback() {
    }

    /**
     * A criterion of the technical summary.
     *
     * @param id criterion id, with the component when it has one
     * @param name criterion name
     * @param status {@code COMPLETED} or the status it ended in
     * @param score score, or null when it was not scored
     * @param weight weight in the block, 0 when it was not scored
     * @param findings finding count
     */
    private record Summary(String id, String name, String status, BigDecimal score, BigDecimal weight, int findings) {
    }

    /**
     * The summary of each criterion as the student reads it.
     * @param technical the technical lines stored in the evidence
     * @return one line per criterion: met, with its score, not measured or pending
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    static List<String> summaries(List<String> technical) {
        if (technical == null) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        for (String line : technical) {
            Summary summary = parse(line);
            lines.add(summary == null ? line : studentLine(summary));
        }
        return lines;
    }

    private static String studentLine(Summary summary) {
        if (summary.score() == null) {
            return "COMPLETED".equals(summary.status()) ? summary.name()
                    : MESSAGES.get(summary.status().startsWith("NOT_APPLICABLE") ? "criteria.summary.notApplicable"
                    : "criteria.summary.pending", summary.name());
        }
        String shown = summary.score().stripTrailingZeros().toPlainString();
        if (summary.score().compareTo(FULL) >= 0) {
            return MESSAGES.get("criteria.summary.met", summary.name(), shown);
        }
        String count = summary.findings() == 1 ? MESSAGES.get("criteria.summary.finding.one")
                : MESSAGES.get("criteria.summary.finding.other", summary.findings());
        return MESSAGES.get("criteria.summary.partial", summary.name(), shown, count);
    }

    private static Summary parse(String line) {
        Matcher summary = line == null ? null : SUMMARY.matcher(line);
        if (summary == null || !summary.matches()) {
            return null;
        }
        String detail = summary.group(DETAIL_GROUP);
        Matcher scored = SCORED.matcher(detail);
        if (scored.matches()) {
            return new Summary(summary.group(2), summary.group(1), "COMPLETED", new BigDecimal(scored.group(1)),
                    new BigDecimal(scored.group(2)), Integer.parseInt(scored.group(FINDINGS_GROUP)));
        }
        String status = detail.contains(":") ? detail.substring(0, detail.indexOf(':')) : detail.split("\\s")[0];
        return new Summary(summary.group(2), summary.group(1), status.strip(), null, BigDecimal.ZERO, 0);
    }

    /**
     * The findings as the student reads them: those of the heaviest criterion first, the first ones of each
     * criterion with their explanation, and the rest grouped by file.
     * @param technical the technical lines, from which the name and weight of each criterion come
     * @param issues the stored findings, one per evidence item
     * @return the findings to show
     */
    static List<FeedbackItem> issues(List<String> technical, List<FeedbackItem> issues) {
        if (issues == null || issues.isEmpty()) {
            return issues;
        }
        Map<String, Summary> byId = new HashMap<>();
        if (technical != null) {
            technical.stream().map(StudentCriteriaFeedback::parse).filter(java.util.Objects::nonNull)
                    .forEach(summary -> byId.putIfAbsent(summary.id(), summary));
        }
        Map<String, List<FeedbackItem>> groups = new LinkedHashMap<>();
        for (FeedbackItem issue : issues) {
            groups.computeIfAbsent(issue.category() == null ? "" : issue.category(), key -> new ArrayList<>())
                    .add(issue);
        }
        List<Map.Entry<String, List<FeedbackItem>>> ordered = new ArrayList<>(groups.entrySet());
        ordered.sort(Comparator.comparing((Map.Entry<String, List<FeedbackItem>> entry) -> weightOf(byId, entry.getKey()))
                .reversed());
        List<FeedbackItem> shown = new ArrayList<>();
        for (Map.Entry<String, List<FeedbackItem>> entry : ordered) {
            shown.addAll(present(entry.getKey(), entry.getValue(), byId.get(entry.getKey())));
        }
        return shown;
    }

    private static BigDecimal weightOf(Map<String, Summary> byId, String id) {
        Summary summary = byId.get(id);
        return summary == null ? BigDecimal.ZERO : summary.weight();
    }

    private static List<FeedbackItem> present(String id, List<FeedbackItem> group, Summary summary) {
        List<FeedbackItem> shown = new ArrayList<>();
        Set<String> explained = new HashSet<>();
        for (FeedbackItem issue : group.subList(0, Math.min(MAX_PER_CRITERION, group.size()))) {
            shown.add(explain(id, issue, explained));
        }
        Map<String, Integer> rest = new LinkedHashMap<>();
        for (FeedbackItem issue : group.subList(Math.min(MAX_PER_CRITERION, group.size()), group.size())) {
            rest.merge(issue.file() == null ? "" : issue.file(), 1, Integer::sum);
        }
        String name = summary == null ? id : summary.name();
        rest.forEach((file, count) -> {
            FeedbackItem grouped = FeedbackItem.at(FeedbackSource.STATIC, id, FeedbackSeverity.INFO,
                    DimensionType.CUSTOM_CRITERIA, new FeedbackItem.CodeLocation(file.isEmpty() ? null : file, null,
                            null, null), MESSAGES.get("criteria.grouped", count, name,
                            file.isEmpty() ? "la entrega" : file));
            shown.add(grouped.withMessage("criteria.grouped", count, name, file.isEmpty() ? "la entrega" : file));
        });
        return shown;
    }

    // Adds why it matters and how to improve it to the first finding of each rule.
    private static FeedbackItem explain(String id, FeedbackItem issue, Set<String> explained) {
        String key = issue.messageKey();
        if (key == null || !key.startsWith("criteria.") || !explained.add(key)) {
            return issue;
        }
        String base = baseId(id);
        String rule = key.substring(("criteria." + base + ".").length());
        String why = MESSAGES.find("criteria." + base + "." + rule + ".why")
                .or(() -> MESSAGES.find("criteria." + base + ".why")).orElse(null);
        String how = MESSAGES.find("criteria." + base + "." + rule + ".how")
                .or(() -> MESSAGES.find("criteria." + base + ".how")).orElse(null);
        StringBuilder text = new StringBuilder(issue.message());
        if (why != null) {
            text.append(". ").append(MESSAGES.get("criteria.why", why));
        }
        if (how != null) {
            text.append(' ').append(MESSAGES.get("criteria.how", how));
        }
        return issue.localized(text.toString());
    }

    /**
     * The criterion id without the component.
     * @param id criterion id, for example {@code clear_naming__web}
     * @return the catalog id, for example {@code clear_naming}
     */
    static String baseId(String id) {
        int separator = id.indexOf(COMPONENT_SEPARATOR);
        return separator < 0 ? id : id.substring(0, separator);
    }
}
