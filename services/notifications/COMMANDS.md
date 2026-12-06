### Maven

All Maven commands use the Spring app POM:

```bash
mvn -B clean verify
mvn -B clean verify --file notificaciones/pom.xml
```

> Always keep `clean`: without it, renamed resources under `target/classes`
> (e.g. Flyway migrations) linger as orphans and fail the build
> (`Found more than one migration with version X`).

---

### 1. Generar Javadoc (solo en ramas releases)
```bash
mvn javadoc:javadoc --file notificaciones/pom.xml
```
- Genera documentación automática (JavaDoc).
- Archivos generados en `docs/java_doc`.
- Maven modifica o crea archivos, haz un nuevo commit con esos cambios.

---

### 2. Revisar violaciones de reglas PMD
```bash
mvn pmd:pmd --file notificaciones/pom.xml
```
- Analiza el código buscando malas prácticas y errores potenciales.
- Reporte detallado en `notificaciones/target/site/pmd.html`. Si hay errores se veran en este archivo.

---

### 3. Detectar código duplicado (CPD)
```bash
mvn pmd:cpd --file notificaciones/pom.xml
```

- Busca fragmentos de código duplicado.
- Reporte en `notificaciones/target/site/cpd.html`. Si hay errores se veran en este archivo.

---

### 4. Ejecutar los tests unitarios
```bash
mvn test --file notificaciones/pom.xml
```

- Ejecuta todas las pruebas unitarias.
- Resultado en consola y reportes en `notificaciones/target/surefire-reports/`.
- Corrige el código o tests hasta que todas las pruebas pasen correctamente.

---

### 5. Validaciones completas de estilo y reglas (verify)
```bash
mvn verify --file notificaciones/pom.xml
```

- Corre todas las validaciones de PMD y otras configuradas.
- Resultados en consola y reportes en `notificaciones/target/site/`.

---

### 6. Generar reporte de estilo (Checkstyle)
```bash
mvn checkstyle:checkstyle --file notificaciones/pom.xml
```
- Genera un reporte HTML con los errores de estilo.
- Archivo generado: `notificaciones/target/site/checkstyle.html`.
- Abrir en el navegador y corregir los archivos listados hasta que no haya errores.

---

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `mvn javadoc:javadoc --file notificaciones/pom.xml`
2. Revisar PMD → `mvn pmd:pmd --file notificaciones/pom.xml`
3. Revisar duplicaciones → `mvn pmd:cpd --file notificaciones/pom.xml`
4. Ejecutar tests → `mvn test --file notificaciones/pom.xml`
5. Validaciones completas → `mvn verify --file notificaciones/pom.xml`
6. Reporte de estilo → `mvn checkstyle:checkstyle --file notificaciones/pom.xml`

Corre todos estos comandos antes de hacer push.
