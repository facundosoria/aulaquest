package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature del XP de cofre de Mercado (#476).
 * Selección a nivel de archivo para Surefire.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/market_chest_xp.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class MarketChestXpBddSuiteTest {
}
