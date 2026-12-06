package com.utn.tpi.roadmap.gate;

import org.springframework.boot.test.context.SpringBootTest;

/** Latencia del gate con la caché de reglas encendida. */
@SpringBootTest(properties = {GateRoadmapTest.RECORD_SQL})
class GateLatencyWithCacheTest extends GateLatencyMeasurement {
}
