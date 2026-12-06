package com.utn.tpi.roadmap.bddgraph;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite JUnit de los escenarios BDD de la estructura en Neo4j (HT-16, T-16.3),
 * con su propio glue y contexto Spring. Sin Docker, los escenarios se saltan.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/graph_structure.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddgraph")
public class GraphStructureBddSuiteTest {
}
