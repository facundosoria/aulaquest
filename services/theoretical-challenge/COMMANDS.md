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

## Resumen rápido del flujo
1. (Solo releases) Generar documentación → `mvn javadoc:javadoc`
2. Revisar PMD → `mvn pmd:pmd`
3. Revisar duplicaciones → `mvn pmd:cpd`
4. Ejecutar tests → `mvn test`
5. Validaciones completas → `mvn verify`
6. Reporte de estilo → `mvn checkstyle:checkstyle`

Corre todos estos comandos antes de hacer push.

---

## Troubleshooting: Lombok errors when compiling locally

If `mvn test` or `./mvnw test` fails with dozens of `cannot find symbol` errors on
generated members (`getId()`, `getStatus()`, the `log` field of `@Slf4j`...), the build is
running on a JDK newer than the one the project targets (`java.version` is 21 in `pom.xml`).
Lombok 1.18.x does not support annotation processing on JDK 25, so no getters, builders or
loggers are generated and every class that uses them stops compiling.

Check the JDK that Maven picks up and point it to a 21 installation for the session:

```bash
./mvnw -v                                   # look at the "Java version" line
export JAVA_HOME="/path/to/jdk-21"          # on Windows Git Bash: "/c/Program Files/Java/jdk-21"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw -o -q test -Dtest=OptionListTest     # run a single test class
```

The Docker build is not affected: the `Dockerfile` pins its own JDK.
