package com.utn.tpi.roadmap.bddgroups;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite JUnit que ejecuta los escenarios BDD por comisión (HU-44, T-44.6) en
 * el ciclo normal de {@code verify}, con su propio glue y contexto Spring.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/group_access.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddgroups")
public class GroupAccessBddSuiteTest {
}
