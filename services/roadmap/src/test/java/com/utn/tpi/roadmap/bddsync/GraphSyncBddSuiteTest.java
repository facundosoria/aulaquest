package com.utn.tpi.roadmap.bddsync;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios de la copia de la estructura a Neo4j
 * (HT-18, T-18.3) con su propio contexto Spring. Sin Docker, se salta.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/graph_sync.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddsync")
public class GraphSyncBddSuiteTest {
}
