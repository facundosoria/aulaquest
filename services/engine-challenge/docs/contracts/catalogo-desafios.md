# Consulta de catálogo de desafíos — contrato para otros servicios

**Estado: IMPLEMENTADO** (tareas #3306 a #3309). Lo expone el Motor de
Desafíos; el consumidor inicial es Roadmap (T10), que necesita verificar que un
desafío existe y sigue siendo usable antes de ubicarlo en un nodo.

A diferencia del resto de los archivos de esta carpeta, esto no es una propuesta
a negociar: es la descripción de algo que ya está en el código.

**Nombres (2026-10-04):** el cuerpo viaja en snake_case, según la convención
de la plataforma (`snake-case-wire-java`, etapa 2 de `MIGRACION.md`). El único
campo que cambia es `currentVersion`, que pasa a `current_version`.

## Por qué existe

Roadmap venía implementando contra un doble (`PendingMotorCatalogClient`)
apuntando a `GET /api/challenge/catalog/exists`, que nunca existió de nuestro
lado y además usaba un segmento equivocado. Este es el endpoint definitivo.

Se resolvió como una consulta por id en lugar de un `exists` booleano porque con
la misma llamada el consumidor se entera de si el desafío está publicado o
archivado, que es lo que en la práctica necesita decidir.

**Autor en la respuesta (2026-10-20).** Roadmap decide si quien asigna el
desafío es su dueño, y para eso necesita el autor. Sin él caía al listado, y el
listado de servicios solo devuelve `PUBLISHED`: asignar un borrador propio
nunca funcionaba. Los borradores también son válidos para el validador de
Roadmap, así que `author_id` viaja en la consulta por id, igual que ya viaja en
`ChallengeResponse`. No se expone nada que el listado no muestre ya.

## Operación

```
GET /api/engine-challenge/challenges/{challengeId}
```

### Autenticación

El micro no valida JWT (DEC-08 del spec de integración): la identidad llega en
los headers que ya validó el Gateway. Esta operación acepta dos identidades:

- **Servicio**: `X-Principal-Type: service`, con `X-Service-Id` y el scope
  `challenges.catalog.read` en `X-Service-Scopes`.
- **Persona**: rol `PROFESSOR` o `ADMIN`.

Un alumno recibe 403. Sin headers de identidad, 401.

> El alta del scope `challenges.catalog.read` en el Gateway queda pendiente de
> confirmación con el equipo Gateway/Identity (tarea #3307). El nombre está
> declarado en la constante `ChallengeController.CATALOG_READ_SCOPE`.

### Respuesta 200

```json
{
  "id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
  "author_id": "187be988-ad24-43b7-851e-d3a95bd75e22",
  "status": "PUBLISHED",
  "current_version": 3,
  "type": "PRACTICAL"
}
```

| Campo | Tipo | Detalle |
|---|---|---|
| `id` | UUID | Identificador estable del desafío |
| `author_id` | UUID | Autor del desafío, en cualquier estado, borradores incluidos |
| `status` | enum | `DRAFT`, `PUBLISHED` o `ARCHIVED` |
| `current_version` | entero, nullable | Número de la versión vigente; `null` mientras el desafío no tiene ninguna |
| `type` | enum | `THEORETICAL` o `PRACTICAL` |

**No devuelve** título, consigna ni referencia de material: quien ubica un
desafío en un nodo no tiene por qué leer su contenido académico. El autor sí
viaja porque es lo que permite decidir si el llamante puede ubicarlo.

### Un desafío archivado responde 200, no 404

Es deliberado. El consumidor tiene que poder distinguir **"no existe"** de
**"existe pero ya no se puede usar"**; si los dos casos respondieran 404, no
podría decidir qué hacer con el nodo que lo referencia.

### Respuesta 404

Formato RFC 9457 (`application/problem+json`), como todos los errores del
micro. Ver `docs/RFC-9457-ERROR-HANDLING.md`.

```json
{
  "type": "https://tpi.utn.frc/errors/challenge-not-found",
  "title": "Not Found",
  "status": 404,
  "detail": "...",
  "instance": "/api/engine-challenge/challenges/6f70dc0d-..."
}
```

## Qué NO resuelve este endpoint

- **No avisa cuando un desafío se archiva o se edita.** Hoy el micro no emite
  ningún evento de ciclo de vida del desafío, solo de cierre de intento. Si un
  consumidor necesita enterarse, hay que acordar un evento nuevo.
- **No conoce nodos ni roadmaps.** La relación desafío ↔ nodo vive en Roadmap.

## Dónde está en el código

| Pieza | Archivo |
|---|---|
| Endpoint | `challenges/controller/ChallengeController` |
| Lógica | `challenges/service/ChallengeReads` |
| Respuesta | `shared/api/challenges/ChallengeCatalogResponse` |
| Tests | `ChallengeCatalogControllerTest`, `ChallengeCatalogServiceTest` |
| OpenAPI | `docs/api_doc/swagger.json` |
