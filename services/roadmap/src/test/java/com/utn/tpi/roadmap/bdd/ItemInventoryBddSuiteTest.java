package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/** Suite de los seis escenarios BDD del inventario (HU-40, T-40.2). */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/item_inventory.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class ItemInventoryBddSuiteTest {
}
