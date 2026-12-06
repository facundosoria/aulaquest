# generic-activity-status-badge

Badge que mapea el estado de una actividad (`ActivityStatus`) a un `tone` y una etiqueta en español, delegando el renderizado en `generic-badge`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Mostrar el estado de una actividad del TPI.

## Alternativas

- [`generic-badge`](../badge/badge.md): cualquier otro estado.

## API

| Nombre   | Tipo                         | Default |
| -------- | ---------------------------- | ------- |
| `status` | `ActivityStatus` (requerido) | —       |
| `size`   | `'sm' \| 'md'`               | `'md'`  |

## Mapeo

| Estado        | Tone      | Etiqueta    |
| ------------- | --------- | ----------- |
| `not-started` | `neutral` | No iniciado |
| `in-progress` | `primary` | En progreso |
| `completed`   | `success` | Completado  |
| `overdue`     | `danger`  | Atrasado    |

## Uso

```html
<generic-activity-status-badge status="in-progress" />
<generic-activity-status-badge status="overdue" size="sm" />
```
