package ar.edu.utn.frc.tup.p4.criteria.tool.pmd;

import java.util.List;

/**
 * What a run of PMD found.
 *
 * @param violations every violation, sorted by file, line and rule so the result is deterministic
 * @param unparsedFiles files PMD could not parse, which no rule could look at
 * @param filesAnalyzed how many files were analyzed
 */
@SuppressWarnings("PMD.CommentSize")
public record PmdResult(List<PmdViolation> violations, List<String> unparsedFiles, int filesAnalyzed) {
}
