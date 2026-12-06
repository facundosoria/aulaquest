# generic-widget-row

Fila de las listas de los widgets del home de alumnos: título y subtítulo a la izquierda, un valor a la derecha (nota, fecha, estado).

Usa dos columnas fijas, así todas las filas se ven iguales: el valor no se parte ni baja debajo del título, y los textos largos terminan en «…» (el texto completo queda en el tooltip nativo). El título ocupa una línea, o las que indique `--widget-row-title-lines`, que `generic-widget` define por tamaño (1 en `mini`, 2 en `medium` y `large`).

## Cuándo usarlo

- Dentro de `generic-widget`: calificaciones, últimas entregas, desafíos pendientes y encuestas.

## Alternativas

- `generic-list-item`: para listas de página completa con acciones.

## API

| Input           | Tipo                                              | Default     | Descripción                                                                                                               |
| --------------- | ------------------------------------------------- | ----------- | ------------------------------------------------------------------------------------------------------------------------- |
| `title`         | `string` (requerido)                              | —           | Texto principal.                                                                                                          |
| `subtitle`      | `string`                                          | `''`        | Línea secundaria (materia y fecha).                                                                                       |
| `value`         | `string`                                          | `''`        | Texto de la derecha. Vacío oculta la columna.                                                                             |
| `marker`        | `string`                                          | `''`        | Color CSS de un punto decorativo antes del texto (p. ej. `var(--category-1)`). Nombrá la materia también en el subtítulo. |
| `valuePosition` | `'end' \| 'below'`                                | `'end'`     | Dónde va el valor: a la derecha o debajo del subtítulo (deja todo el ancho a los textos).                                 |
| `tone`          | `'neutral' \| 'success' \| 'warning' \| 'danger'` | `'neutral'` | Color del valor; el texto del valor debe decir lo mismo.                                                                  |

## Uso

```html
<generic-widget title="Calificaciones" size="mini">
  <generic-widget-row
    title="Parcial de normalización"
    subtitle="BASE DE DATOS I · 5 nov"
    value="95 / 100"
    tone="success"
  />
</generic-widget>
```
