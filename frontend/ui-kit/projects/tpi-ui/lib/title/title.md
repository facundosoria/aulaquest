# generic-title

Título con la fuente display: Press Start 2P en arcade e IBM Plex en Fabio, con la escala de tamaños del rediseño.

## Cuándo usarlo

- Título de página o sección.

## Alternativas

- [`generic-subtitle`](../subtitle/subtitle.md): la línea de abajo.
- [`generic-lesson-header`](../lesson-header/lesson-header.md): cabecera de lección.

## API

| Nombre  | Tipo                                                           | Default     |
| ------- | -------------------------------------------------------------- | ----------- |
| `level` | `1 \| 2 \| 3`                                                  | `1`         |
| `tone`  | `primary \| secondary \| gold \| success \| danger \| neutral` | `'neutral'` |
| `size`  | `'auto' \| 'display'`                                          | `'auto'`    |

Con `size="display"`, el título adopta el paso de escala `--fs-display` (36px en escritorio, 26px en móviles) para encabezados principales destacados de pantallas o desafíos.

## Uso

```html
<generic-title>Panel principal</generic-title>
<generic-title [level]="1" size="display">Título de desafío</generic-title>
<generic-title [level]="2" tone="secondary">Sección</generic-title>
```
