# generic-activity-kind-badge

Badge que mapea el tipo de actividad (`ActivityKind`) a un `tone` y una etiqueta en español, delegando el renderizado en `generic-badge`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Mostrar el tipo de una actividad del TPI con su etiqueta en español.

## Alternativas

- [`generic-badge`](../badge/badge.md): cualquier otra etiqueta.

## API

| Nombre | Tipo                       | Default |
| ------ | -------------------------- | ------- |
| `kind` | `ActivityKind` (requerido) | —       |
| `size` | `'sm' \| 'md'`             | `'md'`  |

## Mapeo

| Tipo         | Tone        | Etiqueta  |
| ------------ | ----------- | --------- |
| `reading`    | `neutral`   | Lectura   |
| `video`      | `primary`   | Video     |
| `quiz`       | `gold`      | Quiz      |
| `assignment` | `secondary` | Tarea     |
| `discussion` | `success`   | Discusión |

## Uso

```html
<generic-activity-kind-badge kind="video" /> <generic-activity-kind-badge kind="quiz" size="sm" />
```
