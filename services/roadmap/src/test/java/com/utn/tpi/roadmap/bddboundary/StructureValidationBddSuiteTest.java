package com.utn.tpi.roadmap.bddboundary;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios de la validación del roadmap (HU-64,
 * T-64.2) con el mismo contexto que los del inicio y el fin.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/structure_validation.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddboundary")
public class StructureValidationBddSuiteTest {
}
