package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature de varios roadmaps por curso (HU-57).
 * Selección a nivel de archivo para Surefire.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/roadmap_management.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class RoadmapManagementBddSuiteTest {
}
