package com.utn.tpi.roadmap.bddgraph;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite JUnit de los escenarios BDD de las relaciones con tipo (HU-65, T-65.1),
 * con el glue y el contexto Spring de la estructura en Neo4j. Sin Docker, los
 * escenarios se saltan.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/typed_relations.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddgraph")
public class TypedRelationsBddSuiteTest {
}
