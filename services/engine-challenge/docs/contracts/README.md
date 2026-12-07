# Contratos de integración — el equipo del módulo-HU03

Estado de cada punto del acuerdo. Lo marcado como **RESUELTO** sale del
propio documento de planificación del sprint (el equipo del módulo-sprint1-hu-y-tareas.md)
y no necesita negociación. Lo marcado como **PROPUESTA** es un borrador
nuestro: todavía no lo confirmó el equipo dueño de la dependencia.

## Especificaciones

These files are proposals or working references unless their status says
otherwise. They do not replace the running filters, `@PreAuthorize`
expressions, or generated API documentation; exact security behavior is
maintained in `docs/reference/security-and-roles.md`.

| Archivo | Integración | Estado |
|---|---|---|
| `attempt-opening.yaml` | Frontend / Roadmap — apertura o reanudación de intento | VIGENTE |
| `roadmap-eligibility.yaml` | Roadmap — consulta de elegibilidad antes de abrir un intento | VIGENTE |
| `roadmap-authorization.yaml` | Roadmap — autorización de apertura y aviso de cierre | PROPUESTA |
| `correccion-callback.yaml` | Práctico / Teórico — envío a corregir y callback | PROPUESTA |
| `ai-evaluation.yaml` | Práctico — resultado IA diferido de T07 vía T05 | PROPUESTA |
| [grade-rectification.md](grade-rectification.md) | Practical / Theoretical — inbound `CHALLENGE_GRADE_RECTIFIED` v1 event contract (additive criteria and dimensions) | IMPLEMENTED locally, cross-team rollout pending |
| `eventos-bus.md` | Notifications — evento de intento finalizado y de cierre excepcional | PROPUESTA (esquema) |
| `eventos-cierre-schema.json` | Esquema JSON de `CHALLENGE_COMPLETED` y `CHALLENGE_ABORTED`, validado en cada build | VIGENTE |
| `challenge-archived-schema.json` | Esquema JSON de `CHALLENGE_ARCHIVED`, validado en cada build | VIGENTE |
| `catalogo-desafios.md` | Roadmap — consulta de catálogo de desafíos por id | IMPLEMENTADO |
| [course-archive-readiness.md](course-archive-readiness.md) | Cursos: cohort archive readiness | IMPLEMENTED, platform scope registration required |
| `course-parameters.yaml` | Cursos: parámetros globales y efectivos por cohorte | VIGENTE |
| `administration-parameters.yaml` | Backoffice: catálogo global anterior | HISTÓRICO, reemplazado por `course-parameters.yaml` |

## Puntos de acuerdo

La integración vigente de parámetros de recompensas y autoría es Courses:
`course-parameters.yaml` documenta `GET /api/course/parameters` y
`GET /api/course/course-cohorts/{courseCohortId}/configuration`, con audience
`course-service`, rol `MS` y scope `course.parameters.read`. El motor ya no
consulta el catálogo HTTP de Backoffice para esos valores. `administration-parameters.yaml`
conserva como histórico esa ruta, y documenta el evento de Backoffice que sigue
actualizando los parámetros dinámicos propios `t03.*`; estos eventos no
actualizan los valores de Courses.

**Enum compartido de tipos de desafío — RESUELTO.**
`THEORETICAL`, `PRACTICAL`. Es lo que ya usa `ChallengeType` en el código;
lo tomamos como la versión canónica a proponerle al resto.

**Quién aplica el umbral de aprobación — RESUELTO.**
Challenge. Los correctores (Práctico/Teórico) devuelven una nota; el
veredicto APROBADO/REPROBADO lo calcula Challenge contra el umbral de la
versión del desafío. Ningún otro servicio debe declarar un veredicto propio.

**Plazo máximo de corrección y umbral de vencimiento — PENDIENTE.**
No hay un número definido en la planificación. Propuesta de arranque:
**72 horas hábiles** desde el envío a corregir; superado ese plazo,
Challenge marca el intento como vencido y emite el cierre excepcional.
Es un valor de referencia para la primera reunión con Práctico/Teórico y
Roadmap, no un compromiso.

**Autenticación del callback de corrección y validación de la
autorización de Roadmap — PENDIENTE.**
Propuesta de arranque: header `X-Correction-Signature` con HMAC-SHA256
sobre el body, clave compartida por variable de entorno (simétrico,
simple de implementar en ambos lados para un sprint 1). Se documenta como
punto a confirmar; si el otro equipo ya tiene un esquema propio (mTLS,
JWT firmado, etc.), se adapta.

## Checkpoint del día 5

Si para el día 5 del sprint estos dos puntos pendientes no están
confirmados por los equipos de Roadmap y Práctico/Teórico, se congelan
como supuesto propio (los valores de esta propuesta), documentado como
tal, y se escala en la daily — tal como lo define el CA de el equipo del módulo-HU03.
