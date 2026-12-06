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

### 7. Validar estilo Checkstyle en consola
```bash
mvn checkstyle:check
```
- Ejecuta la verificación estricta de reglas de estilo Checkstyle configuradas en `maven-checkstyle-plugin`.
- Falla la compilación/ejecución directamente en consola ante cualquier violación de estilo.

---

### 8. Validar reglas PMD en consola
```bash
mvn pmd:check
```
- Ejecuta la verificación de reglas estáticas de código mediante `maven-pmd-plugin`.
- Falla directamente en consola si se detectan violaciones de las reglas configuradas.

---

## Flujos de Integración Continua (CI)

El repositorio cuenta con dos workflows de GitHub Actions definidos en `.github/workflows/`:

### 1. `verify.yml` (Code checks CI)
- **Disparador**: Pull Requests hacia las ramas `main` y `release/**`.
- **Ambiente**: Ubuntu Latest, JDK 21 (Eclipse Temurin) con caché de Maven.
- **Acciones principales**:
  - Ejecuta validaciones completas: `mvn -B verify --file pom.xml` (compilación, pruebas unitarias, Checkstyle y PMD).
  - Verifica que el contrato OpenAPI/Swagger (`docs/api_doc/swagger.json`) esté actualizado y sin diferencias respecto a la ejecución local.
  - Publica los reportes de pruebas de Surefire (`target/surefire-reports/`) como artefactos del workflow (retención de 7 días).

### 2. `build-and-push.yml` (Docker Image CI)
- **Disparador**: Pushes directos a la rama `main` (típicamente tras mergear una release).
- **Ambiente**: Ubuntu Latest, JDK 21 (Eclipse Temurin) con caché de Maven.
- **Acciones principales**:
  - Obtiene la versión del proyecto Maven y el commit SHA corto.
  - Exige estrictamente que la versión del `pom.xml` en `main` sea una versión de release con formato semántico `X.Y.Z` (sin sufijos `-SNAPSHOT`).
  - Autentica contra GitHub Container Registry (`ghcr.io`).
  - Verifica que la imagen con el tag `:X.Y.Z` no exista previamente en el registry (inmutabilidad de versiones publicadas).
  - Construye y publica la imagen Docker con múltiples tags: `:X.Y.Z`, `:<short_sha>` y `:latest`.
  - Notifica la publicación a un canal de Discord vía webhook, solo si el secret `DISCORD_WEBHOOK` está configurado.
  - Permisos del job: `contents: read` y `packages: write`.
- **Nota de despliegue**: la plataforma (`tpi-system-compose`, Flow B) construye Market desde el checkout del equipo y no descarga esta imagen; la imagen de GHCR solo se publica cuando Actions corre sobre `main`.

---

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `mvn javadoc:javadoc`
2. Revisar PMD → `mvn pmd:pmd` o `mvn pmd:check`
3. Revisar duplicaciones → `mvn pmd:cpd`
4. Ejecutar tests → `mvn test`
5. Reporte de estilo → `mvn checkstyle:checkstyle` o `mvn checkstyle:check`
6. Validaciones completas locales → `mvn verify`

Corre todos estos comandos antes de hacer push.
