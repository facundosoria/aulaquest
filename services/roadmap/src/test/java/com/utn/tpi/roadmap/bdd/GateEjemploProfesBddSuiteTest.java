package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite del ejemplo de los profes (HT-20, T-20.3): reglas entre secciones y la
 * regla de nodo {@code A y (B o C)}, verificadas en el gate y en el avance, y lo que
 * le falta al alumno según el avance (T-59.5).
 * El sufijo Test la incluye en Surefire, por lo que corre en CI.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/gate_ejemplo_profes.feature")
@SelectClasspathResource("features/gate_regla_combinada_nodo.feature")
@SelectClasspathResource("features/progress_faltante.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class GateEjemploProfesBddSuiteTest {
}
