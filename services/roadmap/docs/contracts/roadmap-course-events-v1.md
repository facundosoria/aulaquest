# Eventos SSE del curso (v1)

> **Estado (2026-11-22):** Vigente. Implementa los issues #508 (back) y 2026-P4-FE/2026-PIV-TPI-FE#2986 (front).
> **Código relacionado:** `services/recovery/CourseEventSink.java`, `CourseEventRouter.java`, `RecoveryStreamService.java`,
> `StudentStreamService.java`, `controllers/RecoveryController.java` (`events`), `controllers/StudentEventsController.java`.

Roadmap avisa por SSE (`text/event-stream`) los cambios que otro usuario hace en un curso, para que las pantallas se
actualicen sin recargar. **Los avisos solo invalidan**: dicen qué cambió y en qué curso, y el front vuelve a pedir el
recurso por REST. No llevan los datos del recurso.

## 1. Los dos streams

| Stream | Ruta | Quién | Permiso |
|---|---|---|---|
| Staff | `GET /api/roadmap/courses/{courseId}/events` | Profesor dueño del curso, ADMIN y GESTOR | `roadmap.graph.write` |
| Alumno | `GET /api/roadmap/courses/{courseId}/students/me/events` | Alumno con matrícula activa | `roadmap.student-progress.read` (STUDENT, solo personas) |

El stream de alumno exige matrícula activa (403 `student.not-enrolled`) y no lo puede abrir el staff. Los dos usan la
cookie de sesión (`withCredentials`), y `EventSource` se reconecta solo. Al abrir mandan `connected` con el
`course_cohort_id`; cada 25 s mandan un comentario `keepalive`, y cada conexión dura 30 minutos como máximo.

## 2. Qué recibe cada uno

| Evento | Staff | Alumno | Cuerpo |
|---|---|---|---|
| `progress_changed` | sí | no | `{"student_id": "…"}` |
| `ranking_changed` | no | sí, todo el curso, agrupado (ver §4) | `{}` |
| `evicted` | no | solo la conexión que se cerró por el tope | `{"course_cohort_id": "…"}` |
| `roadmaps_changed` | sí | no | `{"change": "…", "roadmap_id": "…"}` |
| `badges_changed`, `change=awarded` | sí, con `student_id` | solo el alumno que la ganó | staff `{"change":"awarded","student_id":"…"}`; alumno `{"change":"awarded"}` |
| `badges_changed`, `change=catalog` | sí, con `badge_id` si se conoce | sí, todo el curso | staff `{"change":"catalog","badge_id":"…"}`; alumno `{"change":"catalog"}` |
| Eventos de recuperación (`recovery_*`, `roadmap_section_changed`) | sí | no | ver [recovery-automatic-v1.md](recovery-automatic-v1.md) §5 |

- `roadmaps_changed.change`: `created`, `updated`, `archived`, `visibility` o `settings` (`roadmap_id` falta si el
  cambio es del curso entero).
- Los campos que no se conocen se omiten del cuerpo.
- **Privacidad.** Los avisos a alumnos no llevan ids ni datos: `ranking_changed` solo dice que el ranking cambió (un
  alumno puede notar *cuándo* alguien del curso avanzó, no *quién*), y una insignia ganada se avisa solo a quien la
  ganó. `roadmaps_changed` no se manda a alumnos: llevaría el id de roadmaps que quizás no ven.

## 3. Qué dispara cada aviso

- `progress_changed` y por lo tanto `ranking_changed`: al cerrar un desafío y al aplicar un movimiento de vidas de
  Accounting.
- `roadmaps_changed`: ajustes del curso, alta (incluido el clonado), edición, archivo y visibilidad de un roadmap.
- `badges_changed`: cambios del catálogo (crear, editar, borrar, mostrar u ocultar una insignia, y archivar un roadmap
  que retira insignias de nodo) y cada evaluación que otorga insignias.

## 4. Limitaciones conocidas

- **Una instancia.** Las conexiones viven en memoria de cada instancia de Roadmap. Con más de una, un aviso solo llega
  a quienes están conectados a la que lo emite. Después de reconectar, el front tiene que volver a pedir el recurso.
- **XP que no avisa todavía.** El XP por cofre de Mercado (`ChestXpCreditService`), la reversión de intentos
  (`AttemptReversalService`) y las rectificaciones (`ProgressService`) no publican `progress_changed`.
- **Roadmaps de sincronización.** Los roadmaps que nacen de la sincronización con Courses
  (`CourseSectionsReconciliationService`, `GraphService`, `CourseCohortSyncService`) no publican `roadmaps_changed`.
- **Tope por alumno.** Un alumno puede tener hasta 5 conexiones abiertas por curso; al abrir otra se cierra la más
  vieja. Antes de cerrarla se le manda `evicted`: el front tiene que llamar a `close()` del `EventSource` al
  recibirlo. Sin eso, el navegador la reconecta a los ~3 s y expulsa a la siguiente pestaña en bucle.
- **`ranking_changed` agrupado.** Por cohorte sale como mucho uno cada 3 s: el primero se manda en el acto y los que
  caen en esa ventana se juntan en uno que sale al terminarla. El front puede sumar su propio debounce, pero ya no
  recibe una ráfaga por cada desafío cerrado.
- **Matrícula solo al abrir.** Se verifica al abrir el stream. Si el alumno se desmatricula o el curso deja de ser
  visible, su conexión sigue recibiendo `ranking_changed` y `badges_changed` (sin datos, solo "algo cambió") hasta que
  vence a los 30 minutos; el REST ya responde 403 `student.not-enrolled`, así que el front no obtiene datos por esa
  vía. Cortarla antes requiere un evento de baja de matrícula que hoy Roadmap no recibe.
