# generic-course-status-badge

Badge que mapea el estado de publicación de un curso (`CourseStatus`) a un `tone` y una etiqueta en español, delegando el renderizado en `generic-badge`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Estado de publicación de un curso.

## Alternativas

- [`generic-badge`](../badge/badge.md): cualquier otro estado.

## API

| Nombre        | Tipo                       | Default |
| ------------- | -------------------------- | ------- |
| `status`      | `CourseStatus` (requerido) | —       |
| `size`        | `'sm' \| 'md'`             | `'md'`  |
| `customLabel` | `string`                   | `''`    |

`customLabel` reemplaza el texto en español (por ejemplo con la traducción de la app) sin cambiar el tono. Vacío usa la etiqueta del mapeo.

## Mapeo

| Estado      | Tone      | Etiqueta  |
| ----------- | --------- | --------- |
| `draft`     | `neutral` | Borrador  |
| `published` | `success` | Publicado |
| `archived`  | `danger`  | Archivado |

## Uso

```html
<generic-course-status-badge status="published" />
<generic-course-status-badge status="draft" size="sm" />
```
