package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks an assessment route whose session token is verified before body decoding. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface AssessmentSessionScope {
    /** Required scope stored with the opaque session token.
     * @return required assessment scope
     */
    String value();
}
