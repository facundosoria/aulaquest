package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature de material por unidad (HU-46, T-46.4).
 * Selección a nivel de archivo, como el resto de las suites BDD.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/unit_materials.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class UnitMaterialsBddSuiteTest {
}
