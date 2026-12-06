package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite que ejecuta el .feature de progreso con motivos de bloqueo (HU-14).
 * Selección a nivel de archivo, igual que el resto de las suites BDD.
 * El sufijo Test la incluye en Surefire, por lo que corre en CI.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/progress_block_reason.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class ProgressBlockReasonBddSuiteTest {
}
