package com.utn.tpi.roadmap.bddsync;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios de la reconstrucción y la reconciliación
 * de Neo4j (HT-18, T-18.2), con el contexto de la copia. Sin Docker, se salta.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/graph_rebuild.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddsync")
public class GraphRebuildBddSuiteTest {
}
