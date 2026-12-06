# TPI

Este proyecto es parte del Trabajo Práctico Integrador (TPI) realizado durante el año 2026, 
de la asignatura Programación IV y Metodología de Sistemas II de la carrera 
"Tecnicatura Universitaria en Programación" de la 
"Universidad Tecnológica Nacional - Facultad Regional Córdoba".

## Build local de la imagen Docker

El `Dockerfile` **no compila**: copia `target/*.jar` (`ARG JAR_FILE=target/*.jar`). El pipeline `build-and-push` ejecuta `mvn package` antes de construir la imagen. Para construirla en local hay que hacer lo mismo, cada vez que cambie el código:

```bash
./mvnw -DskipTests package                  # genera target/tpi-practical-challenge-<version>.jar
docker build -t tpi-practical-challenge .   # o docker compose build, si lo usás desde un compose
```

Si `target/` tiene un JAR viejo, la imagen se construye **sin avisar** con el código viejo (por ejemplo, rutas que existen en la rama devuelven 404). Si no hay ningún JAR, el build falla con `failed to solve: lstat /target: no such file or directory`.
