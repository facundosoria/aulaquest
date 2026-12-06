package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature del editor del roadmap (HU-01, T-01.6).
 * Selección a nivel de archivo para Surefire.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/editor.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class EditorBddSuiteTest {
}
