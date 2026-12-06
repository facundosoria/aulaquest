package ar.edu.utn.frc.tup.p4.criteria.tool.cpd;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.List;

/**
 * Duplication finder backed by CPD, the copy-paste detector that comes with PMD. It serves the
 * languages CPD tokenizes, which are Java, JavaScript and TypeScript.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class CpdDuplication implements DuplicationFinder {

    /** Readable name of the tool. */
    private static final String LABEL = "CPD";

    /** Runs CPD. */
    private final CpdEngine engine;

    /** Id of the language in CPD. */
    private final String languageId;

    /**
     * Creates the finder.
     * @param cpd the engine that runs CPD
     * @param cpdLanguageId id of the language in CPD, such as {@code java} or {@code ecmascript}
     */
    public CpdDuplication(CpdEngine cpd, String cpdLanguageId) {
        this.engine = cpd;
        this.languageId = cpdLanguageId;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String tool() {
        return CpdEngine.TOOL;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String version() {
        return CpdEngine.version();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String label() {
        return LABEL;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CpdEngine.Duplicate> find(List<SourceFile> files, int minimumTokens) {
        return engine.analyze(files, languageId, minimumTokens);
    }
}
