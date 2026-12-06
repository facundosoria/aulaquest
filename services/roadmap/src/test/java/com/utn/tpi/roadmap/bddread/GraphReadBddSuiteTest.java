package com.utn.tpi.roadmap.bddread;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios de la lectura de la estructura desde Neo4j
 * (HT-18, T-18.6) con su propio contexto Spring. Sin Docker, se salta.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/graph_read.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddread")
public class GraphReadBddSuiteTest {
}
