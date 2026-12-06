package ar.edu.utn.frc.tup.p4.criteria.tool.cpd;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.List;

/**
 * How the duplication criterion finds repeated blocks in one language. CPD
 * covers Java, JavaScript and TypeScript; a language CPD does not tokenize
 * brings its own reader, so the criterion keeps one scoring rule for every
 * language.
 */
public interface DuplicationFinder {

    /**
     * Name of the tool in the evidence.
     * @return the tool id
     */
    String tool();

    /**
     * Exact version of the tool in the evidence.
     * @return the version
     */
    String version();

    /**
     * Name of the tool as a person reads it, for the interpretation of the criterion.
     * @return the readable name
     */
    String label();

    /**
     * Finds the duplicated blocks.
     * @param files the files of one language
     * @param minimumTokens smallest duplicated block that is reported
     * @return the duplicates, in a stable order
     * @throws ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException
     *         if the solution is over the limits
     */
    List<CpdEngine.Duplicate> find(List<SourceFile> files, int minimumTokens);
}
