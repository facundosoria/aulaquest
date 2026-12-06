package ar.edu.utn.frc.tup.p4.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a request DTO whose unknown JSON properties are rejected with a 400
 * naming the property, instead of being silently ignored like in the rest of
 * the application. Enforced by {@code configs.StrictJsonModule}.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RejectUnknownProperties {
}
