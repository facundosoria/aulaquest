# generic-lesson-header

Banner de cabecera para una página de lección o curso. Reutiliza `generic-badge` (etiqueta opcional) y `generic-progress` (barra de avance) internamente.

Cuando `badgeLabel` no está vacío se muestra un `generic-badge` arriba del título (p. ej. "Módulo 3"). El fondo y el borde del banner usan `color-mix()` sobre el color de `tone`, siguiendo el mismo patrón que `badge.css`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Cabecera de una lección o curso con progreso.

## Alternativas

- [`generic-title`](../title/title.md): un título genérico.

## API

| Nombre       | Tipo                                                           | Default     |
| ------------ | -------------------------------------------------------------- | ----------- |
| `title`      | `string` (requerido)                                           | —           |
| `subtitle`   | `string`                                                       | `''`        |
| `progress`   | `number`                                                       | `0`         |
| `tone`       | `primary \| secondary \| gold \| success \| danger \| neutral` | `'primary'` |
| `badgeLabel` | `string`                                                       | `''`        |

## Uso

```html
<generic-lesson-header
  title="Introducción a Angular"
  subtitle="Señales y componentes standalone"
  badgeLabel="Módulo 3"
  tone="primary"
  [progress]="65"
/>
```
