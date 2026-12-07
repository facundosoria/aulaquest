# Contrato — ventanas de los desafíos de una cohorte (#452)

| Dato | Valor |
|---|---|
| Consumidor | Frontend (`2026-PIV-TPI-FE`): vista y calendario docente |
| Versión | 1.0 |
| Equipos | Roadmap (Hoja de ruta), Frontend |
| Estado | Implementado en `roadmap-service` |
| Issue | [#452](https://github.com/2026-P4-BE/tpi-roadmap/issues/452) |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/controllers/CohortChallengeWindowsController.java`, `src/main/java/com/utn/tpi/roadmap/services/CohortChallengeWindowsService.java`, `src/main/java/com/utn/tpi/roadmap/dtos/CohortChallengeWindowDtos.java` |

## 1. Objetivo

Optimizar la carga del calendario docente permitiendo consultar en una única llamada HTTP las ventanas temporales efectivas de **todos** los desafíos configurados en una cohorte, evitando llamadas individuales iterativas por cada desafío.

La ventana calculada para cada nodo coincide exactamente con la que devuelve el endpoint individual `GET /challenges/{challengeId}/window?node_id=...`.

## 2. Endpoint

```http
GET /api/roadmap/courses/{courseCohortId}/challenges/windows?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z
```

- `courseCohortId` es el identificador de la cohorte en Courses.
- Devuelve la lista de desafíos con fechas resueltas para toda la cohorte dentro del envelope estándar.

| Parámetro | Obligatorio | Tipo | Descripción |
|---|---|---|---|
| `from` | no | ISO-8601 UTC | Inicio del rango del calendario (inclusivo). |
| `to` | no | ISO-8601 UTC | Fin del rango del calendario (exclusivo). Si se envían `from` y `to`, `from` debe ser anterior a `to`. |

Con `from`/`to`, se retornan los desafíos cuyas ventanas se solapan con el intervalo semiabierto `[from, to)`.

## 3. Autorización y Seguridad

- **Filtro de Organización:** Requiere header `X-Organization-Id` correspondiente a la cohorte.
- **Autenticación:** JWT vía API Gateway.
- **Permisos:** `@RequirePermission(value = "roadmap.challenge-window.read", legacyRoles = {"ADMIN", "PROFESSOR"})`.
- **Validaciones:**
  - Si el consultante es `PROFESSOR`, debe ser docente titular/propietario de la cohorte (`cohortOwnership.requireProfessorOwner`).
  - La cohorte debe pertenecer a la organización de la solicitud (`CourseOrganizationGuard.requireVisible`). En caso contrario responde `404 roadmap.not-found`.
- **Tokens técnicos:** No admite llamadas de servicio M2M; responde `403`.

## 4. Estructura de Respuesta

Envelope estándar de plataforma (`data`, `message`, `success`, `timestamp`):

```json
{
  "data": [
    {
      "challenge_id": "2b7a9e10-3c4d-4e5f-8a9b-0c1d2e3f4a5b",
      "node_id": "8f1c2c5e-7d0a-4a43-9d1e-1b2f3c4d5e6f",
      "course_cohort_id": "4a5b6c7d-8e9f-4a0b-9c1d-2e3f4a5b6c7d",
      "title": "Bucles anidados",
      "from": "2026-10-15T08:00:00Z",
      "until": "2026-10-22T23:59:59Z"
    }
  ],
  "message": null,
  "success": true,
  "timestamp": "2026-11-09T12:00:00Z"
}
```

- `from` / `until`: Ventana temporal resuelta para **toda la cohorte** (unidad ∩ nodo ∩ condiciones `DATE` de Courses en UTC ISO-8601). `from` es inclusivo y `until` exclusivo. Si no existe fecha límite superior global, `until` es `null`.
- `title`: Título provisto por el Motor de Desafíos; `null` si el Motor no respondió (la respuesta no falla si el Motor está caído; degrada entregando `title: null`).
- **Multi-nodo:** Si un desafío se vincula a varios nodos, aparece una vez por cada nodo (`node_id`).
- **Orden:** Ordenado por fecha `until` ascendente (los desafíos sin fecha de cierre al final), luego por `from`, `challenge_id` y `node_id`.

## 5. Filtros de Exclusión

**Quedan excluidos:**
- Desafíos sin ninguna fecha asignada.
- Ventanas temporales incoherentes o vacías (`from >= until`).
- Nodos no disponibles (`available: false`), desafíos dados de baja o no publicados en el Motor.
- Roadmaps archivados.

## 6. Errores (Problem Details RFC 7807)

| Código HTTP | Motivo Problem Detail | Causa |
|---|---|---|
| 400 | `calendar.range-invalid` | `from` no es anterior a `to` o formato inválido de fecha. |
| 401 | `401 Unauthorized` | Falta identidad autenticada. |
| 403 | `403 Forbidden` | Rol insuficiente o docente ajeno a la cohorte. |
| 404 | `roadmap.not-found` | La cohorte no existe o no pertenece a la organización solicitante. |
| 503 | `503 Service Unavailable` | Courses no responde para validar titularidad de la cohorte o fechas de unidades. |
