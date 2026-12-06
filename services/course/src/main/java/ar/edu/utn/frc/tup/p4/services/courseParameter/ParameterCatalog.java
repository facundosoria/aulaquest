package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.events.DeclaredParameter;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Single source of truth for Courses-owned dynamic parameter declarations.
 *
 * <p>The catalog deliberately starts empty. A parameter must not be declared
 * READY until production code reads it with the same factory default declared
 * here. Existing PAR-* keys belong to the platform catalog and are excluded.</p>
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class ParameterCatalog {

    /** Increment this manually whenever the complete declaration changes. */
    public static final int CATALOG_VERSION = 1;

    /** Returns the complete, not incremental, parameter declaration snapshot. */
    public List<DeclaredParameter> toDeclaredParameters() {
        return List.of();
    }
}
