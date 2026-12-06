### 1. Generar Javadoc (solo en ramas releases)
```bash
mvn javadoc:javadoc
```
- Genera documentación automática (JavaDoc).
- Archivos generados en `docs/java_doc`.
- Maven modifica o crea archivos, haz un nuevo commit con esos cambios.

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

---

### 5. Validaciones completas de estilo y reglas (verify)
```bash
mvn verify
```

- Corre todas las validaciones de PMD y otras configuradas.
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

### 7. Mutation testing with PIT (optional, not part of `verify`)
```bash
mvn -B -Pmutation -Djacoco.skip=true test-compile org.pitest:pitest-maven:mutationCoverage
```

- Deliberately mutates the code and checks that the tests fail; it measures whether the tests really protect the logic.
- By default it analyses `ar.edu.utn.frc.tup.p4.assessment.contract.*` (~2 min). For another package: `-Dpitest.targetClasses=<package>.* -Dpitest.targetTests=<package>.*`.
- Report in `target/pit-reports/index.html`. The build fails when the score is below `pitest.mutationThreshold`.
- Details, baseline and scope in `docs/app_doc/testing-mutation.md`.

---

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `mvn javadoc:javadoc`
2. Revisar PMD → `mvn pmd:pmd`
3. Revisar duplicaciones → `mvn pmd:cpd`
4. Ejecutar tests → `mvn test`
5. Validaciones completas → `mvn verify`
6. Reporte de estilo → `mvn checkstyle:checkstyle`
7. (Optional) Mutation testing → `mvn -Pmutation ... pitest:mutationCoverage` (see section 7)

Corre todos estos comandos antes de hacer push.

---

## Docker

### First time: create your `.env`
```bash
cp .env.example .env   # then set POSTGRES_PASSWORD (replace the "change-me" placeholder)
```
- `POSTGRES_PASSWORD` is **required**: `docker compose` fails with `set POSTGRES_PASSWORD in .env (copy .env.example)` if it is missing. There is no default password.
- **Existing volume warning:** Postgres reads the password only when it initializes an *empty* data directory. If you already have a `postgres_data` volume, it keeps its old password and the new value in `.env` will not apply (the app would fail to authenticate). Either keep the old value in `.env`, or run `docker compose down -v` to recreate the volume (this deletes its data).

### Start only the database
```bash
docker compose up postgres
```
- Starts only the PostgreSQL container (`DB_Practical_Challenges`).
- It is published on `127.0.0.1:5432` only: reachable from this machine (e.g. an app running on the host with `mvn spring-boot:run`), not from other hosts on the network.

### Start database + application
```bash
docker compose up
```
- Builds the image from the `Dockerfile` (requires the jar to be built beforehand with `mvn package`) and starts both the database and the application (`App_Practical_Challenges`).
- The application waits for the database to be healthy (`healthcheck`) before starting.
- The application publishes no host port on purpose (`expose: 8094` only): it trusts the identity headers injected by the API gateway.
- The application has its own `healthcheck` (readiness on the management port `8087`, inside the container): `docker compose ps` shows `healthy` once it is ready. The `prod` profile also needs the platform services (Kafka, Eureka, gateway), so on a stand-alone compose it may stay `starting`/`unhealthy`.

### Rebuild the app image after code changes
```bash
mvn package -DskipTests
docker compose up --build app
```

### Stop and clean up containers
```bash
docker compose down
```
- Add `-v` to also remove the PostgreSQL data volume (`docker compose down -v`).
