package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los escenarios de las ventanas de la cohorte para el calendario docente (#452). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/cohort_challenge_windows.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class CohortChallengeWindowsBddSuiteTest {
}
