package com.utn.tpi.roadmap.graph.schema;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Cuerpo con esquema cerrado (HT-18, T-18.7, DEC-018): un campo que no es
 * del modelo responde 400 en lugar de ignorarse. Nodos y unidades sólo
 * personalizan nombre, ícono, descripción y reglas; no hay campos libres.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ClosedSchema {
}
