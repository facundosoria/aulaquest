# Recuperación automática de vida — contrato v1

**Estado:** implementación backend inicial (V110). **PR:** `#469`.
**Fuente de verdad:** el código de `services/recovery/` y `RecoveryController`.

## 1. Disparador

El backend evalúa un nodo al crearse o editarse, y al habilitarse:

- tipo `THEORETICAL_CHALLENGE` o `PRACTICAL_CHALLENGE`;
- `lives_policy = STANDARD`;
- `challenge_id` presente, `available = true`, `challenge_unavailable = false`;
- sección visible, roadmap no archivado ni oculto;
- la sección no tiene nodo `RECOVERY` y no tiene un job activo.

Con IA habilitada en Courses (`ai_enabled`) crea un `recovery_generation_job` en `QUEUED`.
Sin IA reutiliza el desafío del nodo que disparó y crea el nodo `RECUPERACIÓN DE VIDA` en la
sección, sin job. Si la política de IA no responde, deja el job pendiente: nunca inventa el
camino sin IA.

## 2. Estados

```
QUEUED -> GENERATING -> READY_FOR_REVIEW -> PUBLISHING -> DONE
   |          |                |                |
   |          |                +-> DRAFT_SAVED   +-> PUBLISHING (reintento)
   |          +-> FAILED / EXHAUSTED
   +-> DEFERRED -> QUEUED
CANCELLED
```

- `DRAFT_SAVED`: el docente guardó la propuesta y se genera otra.
- `DEFERRED`: omitido por ahora; la fila ofrece **Reanudar**.
- `PUBLISHING`: la publicación o la creación del nodo se reintenta con 30 s / 2 min / 5 min.
- `EXHAUSTED`: se agotaron los 3 reintentos; emite `recovery_retry_exhausted`.
- `DONE` y `CANCELLED` liberan el lugar activo de la sección.

Un job activo por sección (`active_slot`). El nodo de recuperación conserva su `challenge_id`
ancla: publicar otro desafío solo suma un `recovery_challenge_candidate` al pool.

## 3. Endpoints

Todos cuelgan de `${app.api.private-path}` (`/api/roadmap`), exigen
`roadmap.graph.write` y staff del curso (`requireOwner`).

| Método | Ruta | Uso |
|---|---|---|
| GET | `/courses/{courseId}/recovery-jobs` | Jobs de la cohorte |
| GET | `/sections/{sectionId}/recovery-pool` | Drawer: nodo, jobs, candidatos y rotación |
| POST | `/sections/{sectionId}/recovery-jobs` | **Nuevo desafío**: job manual, modalidad al azar |
| POST | `/recovery-jobs/{jobId}/generation-started` | El front empezó a generar |
| POST | `/recovery-jobs/{jobId}/candidate` | Propuesta generada lista para revisar |
| POST | `/recovery-jobs/{jobId}/save-draft` | Guardar como borrador y generar otra |
| POST | `/recovery-jobs/{jobId}/regenerate` | `SAME`/`OTHER` + `keep_current` |
| POST | `/recovery-jobs/{jobId}/defer` | Omitir por ahora |
| POST | `/recovery-jobs/{jobId}/resume` | Reanudar |
| POST | `/recovery-jobs/{jobId}/failure` | El front agotó sus reintentos de generación |
| POST | `/recovery-jobs/{jobId}/publish` | Publicar y crear/ampliar el pool |
| POST | `/recovery-jobs/{jobId}/cancel` | Cancelar |
| GET | `/courses/{courseId}/events` | SSE (`text/event-stream`) |

### Cuerpos

```json
// candidato
{ "challenge_id": "uuid", "title": "..." }

// guardar borrador
{ "challenge_id": "uuid", "title": "..." }

// regenerar
{ "mode": "SAME", "keep_current": true }

// publicar
{ "challenge_id": "uuid", "title": "..." }
```

## 4. Pool y rotación

El pool de una sección se compone de:

1. los desafíos de sus nodos teóricos/prácticos con `challenge_id`;
2. los `recovery_challenge_candidate` con `status = PUBLISHED`.

`RecoveryChallengeResolver` sigue la rotación existente: elección estable por alumno y nodo,
excluye el desafío ancla cuando hay más de uno y avanza tras cada intento `LIVES` cerrado.
Activar un candidato **no reemplaza** el ancla.

## 5. SSE

Eventos:

- `recovery_job_updated`
- `recovery_review_required`
- `recovery_candidate_added`
- `recovery_node_created`
- `recovery_retry_exhausted`
- `roadmap_section_changed`
- `progress_changed` (XP y vidas: se emite al cerrar un intento y al aplicar un movimiento de Accounting)
- `roadmaps_changed` (#508): cambiaron los roadmaps del curso. Cuerpo `{"change": "...", "roadmap_id": "..."}`, con
  `change` = `created`, `updated`, `archived`, `visibility` o `settings`; `roadmap_id` falta si el cambio es del curso entero.
- `badges_changed` (#508): cambió el catálogo de insignias del curso o se otorgó una. Cuerpo
  `{"change": "...", "badge_id": "...", "student_id": "..."}`, con `change` = `catalog` o `awarded`; `badge_id` y
  `student_id` solo viajan cuando se conocen (`student_id` solo con `awarded`).

`roadmaps_changed` y `badges_changed` solo invalidan: no llevan los datos del recurso y el front vuelve a pedirlo por REST.
Este stream es solo para el profesor dueño y el staff (`roadmap.graph.write`). El alumno tiene el suyo, `GET /courses/{courseId}/students/me/events`; el contrato de los dos está en [roadmap-course-events-v1.md](roadmap-course-events-v1.md).

El front abre el stream con `EventSource` y `withCredentials` (cookie `fu_at`), refresca jobs y
sección con los eventos y usa `progress_changed` para vidas/XP/monedas. La reconstrucción del 3D
compara la firma estructural de la sección (ids, tipos y `lives_policy`) y preserva el avatar y el
modo de cámara; un cambio de progreso no reconstruye el mundo.

La implementación actual empuja a las conexiones locales de la instancia; el snapshot REST
(`recovery-pool` / `recovery-jobs`) cubre la reconexión y un cambio atendido por otra instancia. El
fan-out por Kafka queda como siguiente paso.

## 5.1 Reintentos de generación

El front reintenta la generación teórica con 30 s / 2 min / 5 min mientras la revisión está abierta.
Al agotarse llama a `POST /recovery-jobs/{id}/failure`, que deja el job en `FAILED`/`EXHAUSTED` y
emite `recovery_retry_exhausted`. El aviso llega como toast; la campana global requiere que
Notifications acepte un aviso originado por Roadmap (pendiente cross-service).

## 5.2 Identidad de la generación

La generación teórica y la autoría práctica corren en el front con la sesión del docente
(`HttpGenericService` + cookie `fu_at`). No usan el token técnico `client_credentials` de Roadmap:
el cupo, la autoría y los permisos son los del profesor que revisa.

## 6. Nodo gestionado por el sistema

Con `app.recovery.system-managed=true` (default), la API docente rechaza crear un nodo con
`lives_policy=RECOVERY` o convertir uno existente. Un nodo que ya era de recuperación conserva su
política al editar otros campos. El camino interno del provisionador crea el nodo directamente.

## 7. Pendiente cross-service

- `origin = RECOVERY` a nivel desafío en Motor / theoretical-challenge / practical-challenge,
  para excluir los generados de la biblioteca genérica sin tocar su UI.
  Contrato propuesto: el alta y el detalle aceptan `origin` (`NORMAL` | `RECOVERY`), el listado
  `GET /challenges` lo devuelve y aplica `origin != RECOVERY` por defecto cuando el cliente es la
  biblioteca del docente. El front ya ignora `origin === 'RECOVERY'` en la lista como defensa.
- Publicación desde biblioteca: el job queda vinculado al `challenge_id`; el poller de
  publicación puede detectar el estado `PUBLISHED` con `MotorCatalogClient.findChallenge`.
  En esta versión publicar/activar se hace desde la revisión o desde el drawer.
- Notificaciones: la campana global necesita que Notifications acepte un aviso originado por
  Roadmap (`RECOVERY_RETRY_EXHAUSTED`). Hoy llega como toast y el evento SSE.

## 8. Limitaciones conocidas

- El stream SSE (`GET /courses/{courseId}/events`) guarda las conexiones en memoria de cada
  instancia (`RecoveryStreamService`). Con más de una instancia de Roadmap, un evento solo llega a
  los clientes conectados a la instancia que lo emite. Se asume una única instancia de Roadmap (el
  compose de la plataforma no define réplicas); para escalar a varias hace falta repartir los eventos entre ellas (por ejemplo con
  un canal compartido) o fijar la afinidad de sesión en el gateway.
