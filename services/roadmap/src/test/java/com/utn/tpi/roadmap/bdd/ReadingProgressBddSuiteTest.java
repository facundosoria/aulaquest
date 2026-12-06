package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los tres escenarios BDD de avance de lectura de la unidad (HU-19, T-19.4). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/reading_progress.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class ReadingProgressBddSuiteTest {
}
