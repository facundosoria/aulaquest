# Prueba de carga del Gate (T-15.6)

> **Estado (2026-11-13):** Vigente — Prueba de carga del Gate con k6 y fixture con perfil `load` (`GateLoadFixtureSeeder`); mock de Accounting en `performance/k6/accounting-mock.js`.
> **Código relacionado:** `performance/k6/gate-eligibility.js`, `performance/k6/accounting-mock.js`, `src/test/java/com/utn/tpi/roadmap/fixtures/GateLoadFixtureSeeder.java`.

La prueba `k6/gate-eligibility.js` ejecuta HTTP real contra Roadmap con 120 usuarios virtuales
constantes y falla si el P95 es mayor o igual a 200 ms o si existe alguna request HTTP fallida.

## Fixture local

La aplicación se inicia con classpath de test y perfil `load`. Eso permite usar H2 sin agregar
dependencias ni endpoints productivos. Al arrancar, `GateLoadFixtureSeeder` siembra el roadmap de 150
nodos de T-20.4 (`GateRoadmapFixture`) en el curso `10000000-0000-4000-8000-000000000001` y sus seis
alumnos; si el curso ya lo tiene, no hace nada. El perfil `load` activa el
`HttpInventoryClient` real contra un mock HTTP local de Gateway/Accounting. La llamada de warm-up
obtiene `currentLives=2`, `reservedLives=1` y llena la caché antes de medir.

El mock debe responder este JSON para la ruta `lives-availability` del alumno del fixture:

```json
{"currentLives": 2, "reservedLives": 1}
```

El mock mínimo versionado se inicia en una terminal separada:

```powershell
node performance/k6/accounting-mock.js
```

Arranque de Roadmap con el classpath de test (la caché de reglas está siempre activa):

```powershell
mvn test-compile `
  "-Dspring.profiles.active=load" `
  "-Dexec.mainClass=com.utn.tpi.roadmap.Application" `
  "-Dexec.classpathScope=test" `
  org.codehaus.mojo:exec-maven-plugin:3.6.3:java
```

Ejecución de k6:

```powershell
k6 run --summary-export target/k6-gate-summary.json performance/k6/gate-eligibility.js
```

Un tramo de calentamiento a 120 usuarios (`K6_WARMUP`, 20 s) corre antes y el umbral `p(95)<200` se
evalúa solo en el tramo medido, que empieza a los `K6_MEASURE_AFTER` (30 s). `BASE_URL` permite cambiar
Roadmap y `K6_DURATION` la duración medida; ni la concurrencia de 120 ni el
threshold `p(95)<200` son configurables para evitar reducir accidentalmente el criterio de T-15.6.

## Alcance de la evidencia

La medición local verifica Tomcat, filtros de seguridad, controller, servicios, JPA/H2 y el Gate
con una entrada vigente de la caché de Accounting. No certifica la latencia del circuito desplegado
Gateway → Roadmap → Gateway → Accounting, de PostgreSQL ni de la red. Esa certificación requiere
el entorno integrado y las credenciales técnicas de Gateway/Users.

## Latencia en proceso (T-20.4)

Sin servidor ni k6, con H2 y el mismo roadmap: `./mvnw -B test -Pperf` corre las mediciones
`@Tag("perf")` (no están en `verify`) y las imprime con el prefijo `[T-20.4]`.
