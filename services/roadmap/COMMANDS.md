### 0. Instalar el gate local (una vez por clon)
```bash
git config core.hooksPath .githooks
```
- Activa el hook `pre-push`: corre `mvn verify` antes de cada push y lo bloquea si falla.
- Es el reemplazo local del gate de CI en `develop` (no consume minutos de GitHub Actions).
- Solo emergencias: `git push --no-verify` (queda registrado en tu remota como evadido, avisa al equipo).

---

### 1. Generar Javadoc (solo en ramas releases)
```bash
mvn javadoc:javadoc
```
- Genera documentación automática (JavaDoc).
- Archivos generados en `docs/java_doc` (`reportOutputDirectory` del `maven-javadoc-plugin` en `pom.xml`).
- Esa carpeta **no existe en el repo** hasta que corrés este comando: la crea `mvn javadoc:javadoc`. Si la querés versionar, hacé un commit con esos cambios.

---

### 2. Revisar violaciones de reglas PMD
```bash
mvn pmd:pmd
```
- Analiza el código buscando malas prácticas y errores potenciales.
- Reporte detallado en `target/site/pmd.html`. Si hay errores se veran en este archivo.

---

### 3. Detectar código duplicado (CPD)
```bash
mvn pmd:cpd
```

- Busca fragmentos de código duplicado.
- Reporte en `target/site/cpd.html`. Si hay errores se veran en este archivo.

---

### 4. Ejecutar los tests unitarios
```bash
mvn test
```

- Ejecuta todas las pruebas unitarias.
- Resultado en consola y reportes en `target/surefire-reports/`.
- Corrige el código o tests hasta que todas las pruebas pasen correctamente.
- Mientras iterás una historia, corré solo las clases tocadas:
  `mvn test -Dtest='StructureValidationIntegrationTest*,UnlockRuleTreeTest'`.

---

### 5. Validaciones completas de estilo y reglas (verify)
```bash
# Recomendado: reparte las clases de test en dos JVM (más RAM, ~mitad de tiempo)
mvn -B verify -DforkCount=2 -DreuseForks=true

# Si la máquina va justa de memoria
mvn verify
```

- Corre todas las validaciones de PMD y otras configuradas.
- `-DforkCount=2 -DreuseForks=true` no cambia qué se valida: mismos tests y mismas reglas.
- Resultados en consola y reportes en `target/site/`.

---

### 6. Generar reporte de estilo (Checkstyle)
```bash
mvn checkstyle:checkstyle
```
- Genera un reporte HTML con los errores de estilo.
- Archivo generado: `target/site/checkstyle.html`.
- Abrir en el navegador y corregir los archivos listados hasta que no haya errores.

---

### 7. Levantar y verificar el microservicio con la plataforma
```bash
# Modo Mesh (servidor compartido a través de Tailscale)
cd .tpi/platform && ./up.sh mesh
cd .tpi/platform && ./verify.sh mesh

# Modo Local (Flow A completo en esta PC)
cd .tpi/platform && ./up.sh local
cd .tpi/platform && ./verify.sh local
```
- Inicia el contenedor del micro (`roadmap-service`), la base de datos PostgreSQL (`roadmap-db`), Neo4j (`demo-fxevCBrq9W`) y la integración con Eureka y el API Gateway.
- `verify.sh` valida la salud, resolución DNS, registro en Eureka y ruteo por Gateway.

---

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `mvn javadoc:javadoc`
2. Revisar PMD → `mvn pmd:pmd`
3. Revisar duplicaciones → `mvn pmd:cpd`
4. Ejecutar tests → `mvn test`
5. Validaciones completas → `mvn verify`
6. Reporte de estilo → `mvn checkstyle:checkstyle`
7. Levantar en la plataforma → `cd .tpi/platform && ./up.sh mesh`

Corre todos estos comandos antes de hacer push.

---

### 8. Qué corre el gate (hook y CI)
- `.githooks/pre-push` ejecuta `./mvnw -B verify --file pom.xml` (o `mvn` si no hay wrapper) y bloquea el push si falla. Se instala con `git config core.hooksPath .githooks`.
- CI (`.github/workflows/verify.yml`) corre `verify` en cada `pull_request` hacia `main` y `release/**`. Otros workflows: `branching-name-check.yml` (convención de ramas) y `build-and-push.yml` (imagen).
- Flujo de ramas: `feature/*` y `fix/*` parten de `develop` y vuelven por PR con merge commit; `release/*` y `hotfix/*` van a `main`. No hay push directo a `develop` ni a `main`.

---

### 9. Neo4j local: verificación
```bash
docker compose -f docker/docker-compose.yml up -d neo4j
sh docker/neo4j/verificar-neo4j.sh                 # salud y modelo de ejemplo
sh docker/neo4j/verificar-neo4j.sh --persistencia  # además comprueba que los datos sobreviven a un reinicio
```
- Browser en `http://localhost:7474`, Bolt en `bolt://localhost:7687`. Detalle en `docs/T-16-1-NEO4J-COMPOSE.md`.

---

### 10. Grafo de conocimiento del código (graphify)
```bash
graphify update .                       # refresco incremental (no acepta --code-only)
graphify query "quién llama a GateService" --budget 3000
graphify explain "RankingRules"
```
- Para una extracción completa (`graphify extract`) no uses `--code-only`: el índice incluye Markdown y SQL.
- La salida queda en `graphify-out/` (no se borra a mano).

---

### 11. Referencias
- Catálogo de endpoints: `docs/API-ENDPOINTS.md`. Configuración y variables de entorno: `docs/CONFIGURACION.md`. Migraciones: `docs/MIGRACIONES.md`.
- OpenAPI en vivo: `http://localhost:8010/swagger-ui.html`; salud: `http://localhost:8011/actuator/health/readiness`.
