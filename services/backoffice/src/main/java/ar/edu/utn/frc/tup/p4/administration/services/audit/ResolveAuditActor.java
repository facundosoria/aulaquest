package ar.edu.utn.frc.tup.p4.administration.services.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller endpoint whose operation writes to {@code audit_entry}.
 * Resolves actor names before transactions, after validation and authz pass.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ResolveAuditActor {
}
