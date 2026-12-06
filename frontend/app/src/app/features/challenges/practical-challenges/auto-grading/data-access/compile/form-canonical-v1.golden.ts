/**
 * Golden `grading.yml` for the three mockup cards (HU-8.3-T8, proposal v3.3 section 6), byte for byte.
 * HU-8.3-T11 copies this text to `tpi-sandbox` as `api/src/test/resources/grading/form-canonical-v1.yml`:
 * both copies must stay identical.
 */
export const FORM_CANONICAL_V1_YAML = `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 20
  memoryMb: 512
suites:
  - id: base-tests
    name: "Casos Base y Conectividad Directa"
    points: 30
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.dijkstra.BasicDijkstraTest
      methods:
        - testCaminoDirectoDosNodos
        - testGrafoLineaSimple

  - id: complex-graphs
    name: "Grafos Complejos y Ciclos"
    points: 40
    scoring: all_or_nothing
    visibility: score
    select:
      classes:
        - ar.edu.utn.dijkstra.ComplexGraphTest
      methods:
        - testGrafoConCiclosPonderados
        - testGrafoDesconexoInfinito

  - id: stress-suite
    name: "Batería de Pruebas de Estrés y Rendimiento"
    points: 30
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.dijkstra.StressPerformanceTest
`;
