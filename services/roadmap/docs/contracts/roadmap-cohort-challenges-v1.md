# Contrato — desafíos publicados de la cohorte con título (#362)

| Dato | Valor |
|---|---|
| Issue | tpi-roadmap#362 — Listar los desafíos publicados de una cohorte con su título |
| Consumidor | Community (`tpi-community#204`) |
| Versión | 1.0 |
| Equipos | Roadmap (Hoja de ruta), Community, Motor de Desafíos (Motor de desafíos / el equipo del módulo) |
| Estado | Implementado en `roadmap-service` |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/controllers/CohortChallengesController.java`, `src/main/java/com/utn/tpi/roadmap/services/CohortChallengesService.java`, `src/main/java/com/utn/tpi/roadmap/dtos/CohortChallengesDtos.java`, `src/main/java/com/utn/tpi/roadmap/clients/motor/MotorCatalogClient.java` |

## 1. Objetivo

Permitir que el microservicio Community y el frontend puedan obtener la nómina de desafíos asignados a una cohorte con sus respectivos títulos resueltos desde el Motor de Desafíos (por ejemplo, para etiquetar publicaciones o hilos de discusión), sin requerir que el cliente conozca la estructura interna de nodos ni realice consultas directas al Motor.

## 2. Endpoint

```http
GET /api/roadmap/courses/{courseId}/challenges
```

- `courseId` representa el identificador de la cohorte (`courseCohortId` de Courses).
- Sin parámetros de consulta. Devuelve una lista consolidada sin paginar dentro del envelope estándar.

## 3. Autorización y Seguridad

- **Filtro de Organización:** Requiere header `X-Organization-Id` válido (validado por `OrganizationContextFilter`).
- **Permiso:** `@RequirePermission(value = "roadmap.graph.read", legacyRoles = {"STUDENT", "ADMIN", "PROFESSOR", "GESTOR"})`.
- **Reglas de Acceso por Rol:**
  - `STUDENT`: Requiere matrícula activa en la cohorte (`EnrollmentResolver.requireEnrolled`). En caso contrario responde `403`.
  - `PROFESSOR`: Requiere ser docente titular/propietario de la cohorte (`CohortOwnershipGuard.requireProfessorOwner`). En caso contrario responde `403 course.not-owner`.
  - `ADMIN`, `GESTOR`: Acceso libre sin restricción de propiedad.
- **Validación de Organización:** La cohorte debe ser visible en Courses para la organización (`CourseOrganizationGuard.requireVisible`).

## 4. Estructura de Respuesta

Envelope de plataforma (`data`, `message`, `success`, `timestamp`):

```json
{
  "data": [
    { "challenge_id": "7b0c1d52-0f4e-4f4e-9d36-2f5f0f6f0c11", "title": "Bucles y Recursión" },
    { "challenge_id": "c1a8e0aa-3d3b-4b80-8f0b-5d0f4f3f2a22", "title": null }
  ],
  "message": null,
  "success": true,
  "timestamp": "2026-10-28T12:00:00Z"
}
```

- `challenge_id`: Identificador UUID del desafío en el Motor.
- `title`: Título provisto por el Motor (`String`), o `null` si no pudo ser resuelto (ver sección 5).
- **Deduplicación:** Si un desafío se encuentra vinculado a más de un nodo en la cohorte, aparece una sola vez.
- **Orden:** Ordenado por `title` ascendente sin distinguir mayúsculas/minúsculas (los `null` al final) y, a igual título, por `challenge_id` ascendente.
- **Alcance:** Incluye desafíos de nodos vigentes de cualquier roadmap de la cohorte. Nodos eliminados (`deleted_at IS NOT NULL`) quedan excluidos.
- Si la cohorte no posee desafíos asignados: `data: []`.

## 5. Resiliencia y Comportamiento ante Caída del Motor

Los títulos se resuelven consultando por lote al Motor (`POST /api/engine-challenge/challenges/catalog/lookup`).

- **Motor responde correctamente:** Se devuelven únicamente los desafíos efectivamente presentes en el catálogo y en estado `PUBLISHED` con su título.
- **Motor no responde o genera excepción (`MotorCatalogUnavailableException`):**
  - **Consultante es `STUDENT`:** Responde `503 Service Unavailable` (`motor.catalog-unavailable`). No se exponen identificadores a los alumnos sin certificar su publicación.
  - **Consultante es staff (`PROFESSOR`, `ADMIN`, `GESTOR`):** Modo degradado: responde `200 OK` con los identificadores conocidos de la cohorte y `title: null`.
    > [!IMPORTANT]
    > Un valor `title: null` no confirma que el desafío esté publicado; representa degradación por indisponibilidad del catálogo. El consumidor (ej. Community) debe tolerar títulos nulos y revalidar el estado antes de publicar acciones dependientes.

## 6. Consulta por Lote al Motor (Lookup M2M)

Roadmap consulta el catálogo del Motor mediante comunicación M2M:

```http
POST /api/engine-challenge/challenges/catalog/lookup?organization_id=<organización de la request>
Authorization: Bearer <token técnico de servicio>
Content-Type: application/json

{
  "ids": ["7b0c1d52-0f4e-4f4e-9d36-2f5f0f6f0c11", "c1a8e0aa-3d3b-4b80-8f0b-5d0f4f3f2a22"]
}
```

- **Scope requerido:** `challenges.catalog.read` provisto mediante `TechnicalTokenProvider`.
- **Organización:** cada lote lleva `organization_id` como query. Se obtiene del contexto de Roadmap y no se agrega al body `ids`; el Gateway no conserva el header de organización de un token de servicio.
- **Paginación interna:** Si la cohorte contiene más de 100 desafíos asignados, `MotorCatalogClient` particiona las solicitudes en lotes de hasta 100 identificadores y ensambla los resultados sin límite superior de catálogo (resuelto en `tpi-engine-challenge#421` y PR #453).

## 7. Errores (Problem Details RFC 7807)

| Código HTTP | Causa |
|---|---|
| 401 | Falta header de autorización o token inválido. |
| 403 | Alumno no matriculado (`student.not-enrolled`), docente no propietario (`course.not-owner`), o falta de permisos. |
| 404 | Cohorte no encontrada o no visible para la organización de la solicitud. |
| 503 | Courses no responde para validar matrícula/titularidad, o el Motor no responde ante una consulta de un alumno. |
