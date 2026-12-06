Sí. Leyendo el [HANDOFF.md](/home/kron/orca/workspaces/2026-PIV-TPI-FE/develop-2/src/app/features/help/HANDOFF.md) y las pantallas actuales, **organizaría la ayuda por tareas del docente**, usando «Crear un desafío» como referencia de presentación y nivel de detalle.

Hoy ya hay seis artículos con contenido inicial pendientes de completar: explorar el curso, invitar estudiantes, revisar calificaciones, invitar usuarios, cambiar roles y exportar reportes. Además, hay funcionalidades reales que permiten ampliar la ayuda.

**Para la experiencia docente, propongo estas categorías y pantallas de ayuda:**

| Categoría                        | Pantallas o artículos                                            | Qué explicarían                                                                                                  |
| -------------------------------- | ---------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| **Cursos y contenidos**          | **Conocer tu curso** — ampliar `explore-course`                  | Para qué sirve cada sección y dónde encontrar contenido, participantes, notas y configuración.                   |
|                                  | **Organizar secciones y subsecciones**                           | Crear la estructura del curso, ordenar el contenido y configurar sus condiciones de acceso.                      |
|                                  | **Agregar materiales al curso**                                  | Incorporar recursos, páginas HTML y contenido de repositorios de GitHub, explicando las diferencias.             |
|                                  | **Configurar el curso**                                          | Distinguir los ajustes generales de los parámetros que afectan su funcionamiento.                                |
| **Estudiantes y grupos**         | **Incorporar e invitar estudiantes** — ampliar `invite-students` | Agregar estudiantes, importar un listado y entender la diferencia entre figurar en el listado y estar inscripto. |
|                                  | **Revisar el estado de las invitaciones**                        | Consultar estados, reenviar invitaciones y detectar problemas de entrega.                                        |
|                                  | **Gestionar participantes y grupos**                             | Consultar participantes y trabajar con los grupos del curso.                                                     |
| **Desafíos y evaluaciones**      | **Crear un desafío** — conservar la actual                       | La guía de referencia, con las instrucciones de teóricos y prácticos.                                            |
|                                  | **Preparar y reutilizar preguntas**                              | Usar el banco de preguntas del curso para crear, editar e incorporar preguntas en cuestionarios.                 |
|                                  | **Publicar actividades desde el roadmap**                        | Explicar el recorrido desde el contenido guardado hasta la publicación y cómo influyen los prerrequisitos.       |
| **Calificaciones y seguimiento** | **Consultar calificaciones** — ampliar `review-grades`           | Leer la planilla, filtrar resultados, consultar el detalle de un estudiante y exportar notas.                    |
|                                  | **Corregir entregas**                                            | Encontrar las correcciones pendientes, revisar una entrega y completar la evaluación.                            |
|                                  | **Gestionar apelaciones**                                        | Revisar los pedidos de revisión de calificaciones y las acciones disponibles.                                    |
|                                  | **Consultar el progreso de un estudiante**                       | Interpretar el avance individual y relacionarlo con las actividades del curso.                                   |
| **Asistencia**                   | **Tomar asistencia manualmente**                                 | Registrar la asistencia y guardar los cambios.                                                                   |
|                                  | **Tomar asistencia con QR**                                      | Preparar la sesión, mostrar el código y seguir el registro de estudiantes.                                       |
|                                  | **Consultar el historial y configurar la asistencia**            | Revisar registros anteriores y entender las opciones de configuración.                                           |
| **Inteligencia artificial**      | **Configurar la IA del curso**                                   | Explicar proveedores y modelos, sus diferencias y los requisitos para utilizarlos.                               |
|                                  | **Consultar consumo y créditos**                                 | Interpretar el consumo del curso y los créditos de los estudiantes.                                              |
|                                  | **Calibrar la evaluación con IA**                                | Guiar la preparación y revisión de una calibración. La dejaría para una etapa posterior por su complejidad.      |

Estas propuestas tienen respaldo en pantallas y rutas existentes. Al redactar cada guía habría que revisar sus acciones y etiquetas concretas, como se hizo con desafío.

**Administración iría en una categoría propia**, visible según los permisos de cada persona. Ahí agruparía las tres guías ya registradas:

- **Invitar usuarios a la organización**.
- **Cambiar los roles de un usuario**.
- **Crear y exportar un reporte**.

Así evitamos que el centro de ayuda tenga categorías demasiado pequeñas como «Usuarios», «Roles» y «Reportes», cada una con un único artículo. Podemos conservar los identificadores y enlaces actuales aunque cambiemos cómo se agrupan.

**Empezaría por este orden**, porque cubre el recorrido más habitual de preparar y dar un curso:

1. **Conocer tu curso**.
2. **Organizar secciones y subsecciones**.
3. **Agregar materiales al curso**.
4. **Incorporar e invitar estudiantes**.
5. **Publicar actividades desde el roadmap**.
6. **Consultar calificaciones**.
7. **Corregir entregas**.

Para que todas queden al nivel de desafío, mantendría el mismo patrón: objetivo claro, recorrido de entrada, pasos numerados, definiciones breves de las opciones y una vista de ejemplo debajo. **La cantidad de pasos dependería de la tarea**; no forzaría todas las guías a los tres pasos del contenido inicial. Los selectores, como Teórico/Práctico, los usaría únicamente cuando haya dos variantes de una misma tarea.

Mi recomendación concreta es continuar con **«Conocer tu curso»**: da contexto para las demás guías y permite que después cada artículo se concentre en una tarea puntual.
