package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los escenarios BDD del ranking por rol (HU-24, T-24.5) y de los perfiles de Users (T-24.3). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/ranking.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class RankingBddSuiteTest {
}
