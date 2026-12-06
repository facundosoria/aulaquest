package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los escenarios BDD del ranking ordenado por XP o por notas (HU-45, T-45.11). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/ranking_order.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class RankingOrderBddSuiteTest {
}
