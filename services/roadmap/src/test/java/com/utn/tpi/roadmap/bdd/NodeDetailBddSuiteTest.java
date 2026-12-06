package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature de detalle de nodo (HU-05, T-05.3).
 * Selección a nivel de archivo: el descubrimiento por directorio es
 * inestable en este build. El sufijo Test la incluye en Surefire.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/node_detail.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class NodeDetailBddSuiteTest {
}
