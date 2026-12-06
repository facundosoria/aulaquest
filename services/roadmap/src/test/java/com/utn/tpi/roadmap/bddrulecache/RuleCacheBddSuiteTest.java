package com.utn.tpi.roadmap.bddrulecache;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta los escenarios de la caché de reglas del gate (HT-18,
 * T-18.4) con su propio contexto Spring.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/rule_cache.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bddrulecache")
public class RuleCacheBddSuiteTest {
}
