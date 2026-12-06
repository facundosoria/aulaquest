### 1. Generar Javadoc (solo en ramas releases)
```bash
./mvnw javadoc:javadoc
```
- Genera documentación automática (JavaDoc).
- Archivos generados en `docs/java_doc`.
- Es salida generada: no la edites ni la comitees salvo que el cambio de documentaci�n generada est� expl�citamente solicitado.

---

### 2. Revisar violaciones de reglas PMD
```bash
./mvnw pmd:pmd
```
- Analiza el código buscando malas prácticas y errores potenciales.
- Reporte detallado en `target/site/pmd.html`. Si hay errores se veran en este archivo.

---

### 3. Detectar código duplicado (CPD)
```bash
./mvnw pmd:cpd
```

- Busca fragmentos de código duplicado.
- Reporte en `target/site/cpd.html`. Si hay errores se veran en este archivo.

---

### 4. Ejecutar los tests unitarios
```bash
./mvnw test
```

- Ejecuta todas las pruebas unitarias.
- Resultado en consola y reportes en `target/surefire-reports/`.
- Corrige el código o tests hasta que todas las pruebas pasen correctamente.

---

### 5. Validaciones completas de estilo y reglas (verify)
```bash
./mvnw -B verify --file pom.xml
```

- Corre todas las validaciones de PMD y otras configuradas.
- Resultados en consola y reportes en `target/site/`. La verificación completa
  requiere Docker para las pruebas PostgreSQL de Testcontainers.

---

### 6. Generar reporte de estilo (Checkstyle)
```bash
./mvnw checkstyle:checkstyle
```
- Genera un reporte HTML con los errores de estilo.
- Archivo generado: `target/site/checkstyle.html`.
- Abrir en el navegador y corregir los archivos listados hasta que no haya errores.

---

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `./mvnw javadoc:javadoc`
2. Revisar PMD → `./mvnw pmd:pmd`
3. Revisar duplicaciones → `./mvnw pmd:cpd`
4. Ejecutar tests → `./mvnw test`
5. Validaciones completas → `./mvnw -B verify --file pom.xml`
6. Reporte de estilo → `./mvnw checkstyle:checkstyle`

Corre todos estos comandos antes de hacer push.
