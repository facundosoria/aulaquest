package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replaces the grading profile as text, keeping every other byte unchanged. */
public final class GradingProfileLine {

    /** Matches a top-level profile line and its trailing comment. */
    private static final Pattern PROFILE_LINE = Pattern.compile(
            "^(([\"']?)profile\\2\\s*:\\s*)(\"[^\"]*\"|'[^']*'|\\S+)(\\s*(?:#.*)?)$");
    /** Matcher group containing the profile scalar. */
    private static final int SCALAR_GROUP = 3;
    /** Matcher group containing the whitespace and trailing comment. */
    private static final int SUFFIX_GROUP = 4;

    private GradingProfileLine() {
    }

    /**
     * Replaces the top-level profile; an unchanged target returns unchanged text.
     * @param yaml descriptor text
     * @param profile target profile id
     * @return rewritten text, or empty if unsafe
     */
    public static Optional<String> replace(String yaml, String profile) {
        if (yaml == null || profile == null || profile.isBlank()) {
            return Optional.empty();
        }
        GradingDescriptor.Readout origRead = GradingDescriptor.read(yaml);
        if (origRead.descriptor().isEmpty()) {
            return Optional.empty();
        }
        GradingDescriptor orig = origRead.descriptor().get();

        List<String> lines = new ArrayList<>();
        List<String> endings = new ArrayList<>();
        split(yaml, lines, endings);

        int matchIndex = profileLineOf(lines);
        if (matchIndex < 0) {
            return Optional.empty();
        }
        Matcher matcher = PROFILE_LINE.matcher(lines.get(matchIndex));
        matcher.matches();
        String scalar = matcher.group(SCALAR_GROUP);

        if (scalar.startsWith("&") || scalar.startsWith("*")
                || scalar.startsWith("|") || scalar.startsWith(">")) {
            return Optional.empty();
        }

        lines.set(matchIndex, matcher.group(1) + scalarFor(scalar, profile) + matcher.group(SUFFIX_GROUP));
        String rewritten = joined(lines, endings);

        GradingDescriptor.Readout newRead = GradingDescriptor.read(rewritten);
        if (newRead.descriptor().isEmpty()) {
            return Optional.empty();
        }
        GradingDescriptor updated = newRead.descriptor().get();
        if (!Objects.equals(updated.profile(), profile)
                || !Objects.equals(updated.suiteIds(), orig.suiteIds())
                || !Objects.equals(updated.suiteToComponent(), orig.suiteToComponent())) {
            return Optional.empty();
        }

        return Optional.of(rewritten);
    }

    private static int profileLineOf(List<String> lines) {
        boolean hasContentBefore = false;
        int matchIndex = -1;
        for (int index = 0; index < lines.size(); index++) {
            String trimmed = lines.get(index).trim();
            if (trimmed.startsWith("---")) {
                if (hasContentBefore) {
                    return -1;
                }
                continue;
            }
            if (!trimmed.isEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("%")) {
                hasContentBefore = true;
            }
            if (PROFILE_LINE.matcher(lines.get(index)).matches()) {
                if (matchIndex >= 0) {
                    return -1;
                }
                matchIndex = index;
            }
        }
        return matchIndex;
    }

    private static String scalarFor(String scalar, String profile) {
        if (scalar.startsWith("\"") && scalar.endsWith("\"")) {
            return "\"" + profile + "\"";
        }
        if (scalar.startsWith("'") && scalar.endsWith("'")) {
            return "'" + profile + "'";
        }
        return profile;
    }

    private static void split(String text, List<String> lines, List<String> endings) {
        int start = 0;
        while (start < text.length()) {
            int newline = text.indexOf('\n', start);
            if (newline < 0) {
                lines.add(text.substring(start));
                endings.add("");
                return;
            }
            int content = newline > start && text.charAt(newline - 1) == '\r' ? newline - 1 : newline;
            lines.add(text.substring(start, content));
            endings.add(text.substring(content, newline + 1));
            start = newline + 1;
        }
    }

    private static String joined(List<String> lines, List<String> endings) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < lines.size(); index++) {
            text.append(lines.get(index)).append(endings.get(index));
        }
        return text.toString();
    }
}
