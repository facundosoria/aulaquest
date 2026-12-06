package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los escenarios BDD del ranking de la cohorte frente a las comisiones (HU-45, T-45.5). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/ranking_cohort_groups.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class RankingCohortBddSuiteTest {
}
