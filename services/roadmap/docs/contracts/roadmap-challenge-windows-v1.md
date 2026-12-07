# Contrato — calendario de desafíos del alumno (#447)

| Dato | Valor |
|---|---|
| Consumidor | Frontend (`2026-PIV-TPI-FE`): vista y widget de calendario del alumno |
| Versión | 1.0 |
| Equipos | Roadmap (Hoja de ruta), Frontend |
| Estado | Implementado en `roadmap-service` |
| Issue | [#447](https://github.com/2026-P4-BE/tpi-roadmap/issues/447) |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/controllers/ChallengeCalendarController.java`, `src/main/java/com/utn/tpi/roadmap/services/ChallengeCalendarService.java`, `src/main/java/com/utn/tpi/roadmap/dtos/ChallengeCalendarDtos.java` |

## 1. Objetivo

Permitir que el frontend visualice en un calendario las ventanas temporales efectivas de **todos** los desafíos de un curso para un alumno particular, calculando fechas de apertura y cierre con la misma lógica que el Gate y admitiendo filtrado por identificadores de desafíos y solapamiento de rangos de fechas.

Comparte el algoritmo de resolución de ventanas con [`roadmap-upcoming-challenges-v1.md`](roadmap-upcoming-challenges-v1.md). A diferencia de este último (que devuelve un recorte acotado para el Home), este endpoint devuelve la totalidad de los desafíos que posean al menos una fecha límite, sin límite de cantidad.

## 2. Endpoint

```http
GET /api/roadmap/courses/{courseId}/students/me/challenge-windows?from=2026-11-01T00:00:00Z&to=2026-12-01T00:00:00Z&include_closed=false
```

- `courseId` representa el curso-cohorte (`courseCohortId` de Courses).
- El alumno se infiere del token JWT (`@AuthenticationPrincipal UUID studentId`). No se permite consultar calendarios de terceros.
- Es una consulta por curso.

| Parámetro | Obligatorio | Por defecto | Tipo | Descripción |
|---|---|---|---|---|
| `challenge_id` | no (repetible) | — | List<UUID> | Filtrar solo por estos desafíos. Si se omite, evalúa todos los de la cohorte. |
| `from` | no | — | ISO-8601 UTC | Inicio del rango del calendario (inclusivo). |
| `to` | no | — | ISO-8601 UTC | Fin del rango del calendario (exclusivo). Si se envían `from` y `to`, `from` debe ser estrictamente anterior a `to`. |
| `include_closed` | no | `false` | boolean | Si se incluyen desafíos ya cerrados (`window_status: "closed"`). |
| `group_id` | no | — | UUID | Comisión asignada; requerido si el alumno posee múltiples comisiones en el curso. |

Con `from`/`to`, se retornan los desafíos cuyas ventanas se **solapen** con el intervalo semiabierto `[from, to)`. Una ventana sin apertura o sin cierre se considera abierta en dicho extremo.

## 3. Autorización y Seguridad

- **Filtro de Organización:** Requiere header `X-Organization-Id` válido.
- **Autenticación:** JWT con rol de persona (`@PreAuthorize(Roles.PERSONS_ONLY)`).
- **Permisos:** `@RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})`.
- **Validaciones:**
  - La cohorte debe ser visible en Courses (`CourseOrganizationGuard.requireVisible`).
  - El alumno debe estar matriculado activamente en la cohorte (`EnrollmentResolver.requireEnrolled`).
- **Errores:**
  - Sin token o expirado: `401`.
  - Alumno no matriculado o sin roadmap visible: `403`.
  - Rango inválido (`from >= to`): `400 calendar.range-invalid`.

## 4. Estructura de Respuesta

Envelope estándar de plataforma (`data`, `message`, `success`, `timestamp`):

```json
{
  "data": [
    {
      "node_id": "8f1c2c5e-7d0a-4a43-9d1e-1b2f3c4d5e6f",
      "challenge_id": "2b7a9e10-3c4d-4e5f-8a9b-0c1d2e3f4a5b",
      "course_cohort_id": "4a5b6c7d-8e9f-4a0b-9c1d-2e3f4a5b6c7d",
      "roadmap_id": "5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d0e",
      "name": "Parcial 1 – Colecciones",
      "type": "PRACTICAL_CHALLENGE",
      "mandatory": true,
      "section_id": "c41d0e1f-2a3b-4c5d-9e6f-7a8b9c0d1e2f",
      "section_name": "Unidad 2",
      "available_from": "2026-11-15T08:00:00Z",
      "available_until": "2026-11-22T23:59:59Z",
      "window_status": "upcoming"
    }
  ],
  "message": null,
  "success": true,
  "timestamp": "2026-11-09T12:00:00Z"
}
```

- `available_from` / `available_until`: Ventana temporal **efectiva** (unidad ∩ nodo ∩ condiciones `DATE` de Courses para la comisión del alumno en UTC ISO-8601). `null` indica ausencia de restricción en ese extremo.
- `window_status` (calculado dinámicamente para el estudiante):
  - `upcoming`: aún no abrió (`ahora < available_from`).
  - `open`: ya abrió y aún no cerró (`ahora >= available_from` y `ahora < available_until`).
  - `closed`: ya cerró (`ahora >= available_until`). Solo se incluye si `include_closed=true`.
  - `completed`: el alumno ya completó el desafío (`completed_node`). Prevalece sobre las fechas y se devuelve siempre.
- `name`: Nombre del nodo en el roadmap (no consulta a Motor).
- `challenge_id`: Desafío vinculado al nodo.
- **Multi-nodo:** Si un desafío se reutiliza en varios nodos, se emite un elemento por cada nodo (`node_id` distinto) preservando sus respectivas fechas.
- **Orden:** Ordenado por `available_from` ascendente (los que no tienen apertura al inicio), luego por `challenge_id` y `node_id`.

## 5. Filtros de Inclusión y Exclusión

Entran los desafíos con fechas asignadas del roadmap visible para el alumno.

**Quedan excluidos:**
- Nodos de contenido (`type: CONTENT`).
- Nodos no disponibles (`available: false`) o dados de baja en el Motor.
- Unidades no resueltas en Courses.
- Desafíos sin ninguna fecha fijada (abiertos permanentemente sin límites temporales).
- Ventanas temporales incoherentes o vacías (`available_from >= available_until`).
- Desafíos cerrados cuando `include_closed` es `false`.
- Desafíos fuera del rango solicitado `[from, to)`.

## 6. Errores (Problem Details RFC 7807)

| Código HTTP | Motivo / Causa |
|---|---|
| 400 | `calendar.range-invalid`: `from` no es anterior a `to`, o formato de fecha inválido. |
| 400 | `group.selection-required`: Falta parámetro `group_id` cuando el alumno tiene múltiples comisiones. |
| 401 | Falta identidad autenticada. |
| 403 | Alumno no matriculado o sin roadmap asignado. |
| 503 | Courses no responde para validar comisiones, restricciones o fechas. |
