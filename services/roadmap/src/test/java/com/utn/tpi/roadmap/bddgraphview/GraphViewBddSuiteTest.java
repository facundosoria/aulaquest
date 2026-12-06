package com.utn.tpi.roadmap.bddgraphview;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios del grafo entero del roadmap (HT-18,
 * T-18.5) con su propio contexto Spring.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/graph_view.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddgraphview")
public class GraphViewBddSuiteTest {
}
