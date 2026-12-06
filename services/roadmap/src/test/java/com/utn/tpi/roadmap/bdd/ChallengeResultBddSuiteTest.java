package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature de resultado de desafío (HU3-T03.5).
 * Selección a nivel de archivo para Surefire.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/challenge_result.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class ChallengeResultBddSuiteTest {
}
