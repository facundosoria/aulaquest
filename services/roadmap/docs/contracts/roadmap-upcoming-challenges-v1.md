# Contrato — próximos desafíos del alumno (widget del Home)

| Dato | Valor |
|---|---|
| Consumidor | Frontend (`2026-PIV-TPI-FE`): widgets configurables del Home |
| Versión | 1.0 |
| Equipos | Roadmap (Hoja de ruta), Frontend |
| Estado | Implementado en `roadmap-service` |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/controllers/UpcomingChallengesController.java`, `src/main/java/com/utn/tpi/roadmap/services/UpcomingChallengesService.java`, `src/main/java/com/utn/tpi/roadmap/dtos/UpcomingChallengesDtos.java` |

## 1. Objetivo

Mostrar en el Home los desafíos que el alumno tiene por delante en un curso, con su fecha de apertura y
de cierre ya resueltas, sin descargar el roadmap completo ni combinar fechas en el frontend.

## 2. Endpoint

```http
GET /api/roadmap/courses/{courseId}/students/me/upcoming-challenges?limit=5&within_days=30
```

- `courseId` es el **curso-cohorte** (`courseCohortId` de Courses), igual que en el resto de las rutas
  `/courses/{courseId}/...` de Roadmap.
- El alumno sale del token JWT autenticado (`@AuthenticationPrincipal UUID studentId`), no de la URL.
- Es **por curso**. Para un Home que reúne varios cursos se llama una vez por curso.

| Parámetro | Obligatorio | Por defecto | Rango | Qué hace |
|---|---|---|---|---|
| `limit` | no | 5 | 1 a 50 | Cantidad máxima de desafíos a devolver |
| `within_days` | no | 30 | 1 a 180 | Horizonte en días para los desafíos que todavía no abrieron |
| `group_id` | no | — | UUID | Comisión; solo hace falta si el alumno pertenece a más de una en la cohorte (si no se envía con múltiples comisiones, responde `400 group.selection-required`) |

## 3. Autorización y Seguridad

- **Filtro de Organización:** Requiere header `X-Organization-Id` válido (validado por `OrganizationContextFilter`).
- **Autenticación:** JWT a través de API Gateway. Requiere identidad de persona (`@PreAuthorize(Roles.PERSONS_ONLY)`).
- **Permisos:** `@RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})`.
- **Validaciones:**
  - La cohorte debe ser visible para la organización (`CourseOrganizationGuard.requireVisible`).
  - El alumno debe estar matriculado activamente en la cohorte (`EnrollmentResolver.requireEnrolled`).
- **Errores de acceso:**
  - Sin identidad autenticada: `401`.
  - Alumno no matriculado o sin roadmap visible: `403`.
  - Identidad de servicio M2M: `403`.

## 4. Respuesta

Envelope estándar de plataforma (`data`, `message`, `success`, `timestamp`); `data` es un arreglo sin paginar:

```json
{
  "data": [
    {
      "node_id": "8f1c2c5e-7d0a-4a43-9d1e-1b2f3c4d5e6f",
      "challenge_id": "2b7a9e10-3c4d-4e5f-8a9b-0c1d2e3f4a5b",
      "roadmap_id": "5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d0e",
      "name": "Parcial 1 – Colecciones",
      "type": "PRACTICAL_CHALLENGE",
      "difficulty": "MEDIUM",
      "description": "Ejercicios de listas y mapas",
      "mandatory": true,
      "lives_policy": "STANDARD",
      "time_limit_minutes": 60,
      "allowed_retries": 2,
      "section_id": "c41d0e1f-2a3b-4c5d-9e6f-7a8b9c0d1e2f",
      "section_name": "Unidad 2",
      "available_from": "2026-11-12T13:00:00Z",
      "available_until": "2026-11-19T03:00:00Z",
      "window_status": "upcoming"
    }
  ],
  "message": null,
  "success": true,
  "timestamp": "2026-11-09T12:00:00Z"
}
```

- `available_from` / `available_until`: ventana **efectiva**, con la misma regla que el Gate: la ventana de la
  unidad intersecada con la del nodo y con las condiciones `DATE` de Courses de la unidad para la comisión del
  alumno (`ALL` interseca las fechas; con `ANY`, estar en una comisión habilitada deja sin efecto la fecha).
  `available_from` es inclusivo y `available_until` exclusivo, en UTC ISO-8601. `null` indica sin límite temporal en ese extremo.
- `challenge_id`: desafío vinculado al nodo. En nodos de recuperación (`lives_policy: RECOVERY`) el Gate
  puede abrir **otro** desafío del mismo pool y modalidad: no utilizar este id para deep-link a un intento.
- `window_status`:
  - `upcoming`: todavía no abrió (`ahora < available_from`).
  - `open`: ya abrió (`ahora >= available_from`) y tiene fecha de cierre futura (`ahora < available_until`).
- `name`, `description` y `difficulty`: datos persistidos en el nodo del roadmap local (no consulta a Motor).
- **Orden de resultados:** primero los `open` por `available_until` ascendente; luego los `upcoming` por `available_from` ascendente.
- Si no hay desafíos próximos: `data: []`.

## 5. Criterios de Inclusión y Exclusión

Entran los desafíos (nodos con `challenge_id`) del roadmap visible para el alumno en el curso (unidades visibles de su comisión y subsecciones).

**Quedan excluidos:**
- Nodos de contenido formativo (`type: CONTENT`).
- Nodos no disponibles (`available: false`) o desafíos dados de baja en el Motor (`challenge_unavailable: true`).
- Unidades de Courses no reconocidas o no resueltas.
- Nodos ya completados por el alumno (`completed_node`).
- Ventanas temporales vacías (ej. la unidad cierra antes de la apertura del nodo).
- Desafíos ya vencidos/cerrados (`available_until <= ahora`).
- Desafíos que abren después del horizonte temporal configurado (`available_from > ahora + within_days`).
- Desafíos sin ninguna fecha asignada o abiertos sin fecha de cierre.

## 6. Delimitación funcional

- **No reemplaza al Gate:** No evalúa saldo de vidas ni prerrequisitos de nodo/unidad. Un desafío `open` puede estar bloqueado funcionalmente. Al momento de iniciar, el Gate decide la habilitación real.
- **Sin restricciones por actividad de Courses:** No evalúa `course_activity_id`.

## 7. Errores (Problem Details RFC 7807)

| Código HTTP | Motivo / Problem Detail | Causa |
|---|---|---|
| 400 | `upcoming.param-invalid` | `limit` (< 1 o > 50) o `within_days` (< 1 o > 180) fuera de rango. |
| 400 | `group.selection-required` | El alumno tiene múltiples comisiones y no envió el parámetro `group_id`. |
| 401 | `401 Unauthorized` | Falta header de autorización o token JWT inválido. |
| 403 | `403 Forbidden` | Alumno no matriculado o sin roadmap visible en la cohorte. |
| 503 | `503 Service Unavailable` | Courses no responde para verificar matrícula, comisiones o fechas de unidad. |
