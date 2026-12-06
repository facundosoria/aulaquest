package com.utn.tpi.roadmap.bddboundary;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios del inicio y el fin de cada unidad (HU-64,
 * T-64.1) con su propio contexto Spring.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/boundary_nodes.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddboundary")
public class BoundaryNodesBddSuiteTest {
}
