package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.services.CriteriaRubricSupport;

/** Builds the criteria collaborators of the rubric service for tests that do not start Spring. */
public final class CriteriaSupportFixture {

    private CriteriaSupportFixture() {
    }

    /** The criteria of the application, as the catalog lists them. */
    public static CriteriaCatalog catalog() {
        return new CriteriaConfiguration().criteriaCatalog();
    }

    /** The support the rubric service needs. */
    public static CriteriaRubricSupport support(StaticAnalyzerRegistry analyzers, ToolchainRegistry toolchains) {
        CriteriaCatalog catalog = catalog();
        return new CriteriaRubricSupport(new RubricValidator(catalog, analyzers, toolchains), new RubricCodec(),
                catalog);
    }

}
