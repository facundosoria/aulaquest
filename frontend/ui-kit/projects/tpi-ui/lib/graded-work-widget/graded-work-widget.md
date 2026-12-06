# generic-graded-work-widget

Widget del home de alumnos que lista calificaciones o las últimas entregas. Es el mismo componente con dos títulos: «Calificaciones» (por defecto) y «Últimas entregas» (con `title`).

Arma `generic-widget` con filas `generic-widget-row`. No tiene datos propios ni llama a ningún servicio: recibe los ítems y avisa lo que pidió la persona usuaria.

El puntaje se colorea según su porcentaje del máximo: 80 % o más es `success`, 60 % o más es `warning` y menos es `danger`. Un trabajo sin puntaje muestra «Entregado» sin color. El color nunca es lo único que informa: el texto del puntaje siempre está.

## Cuándo usarlo

- En la grilla «Mi resumen» del home de alumnos.

## Alternativas

- `generic-widget` + `generic-widget-row`: si el contenido no son notas.

## API

| Input          | Tipo                                     | Default                | Descripción                                                                                |
| -------------- | ---------------------------------------- | ---------------------- | ------------------------------------------------------------------------------------------ |
| `items`        | `GenericGradedWorkItem[]`                | `[]`                   | Trabajos a listar, el más reciente primero.                                                |
| `size`         | `'mini' \| 'medium' \| 'large'`          | `'mini'`               | Tamaño del widget.                                                                         |
| `title`        | `string`                                 | `'Calificaciones'`     | Título del widget.                                                                         |
| `actionLabel`  | `string`                                 | `'Ver calificaciones'` | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                                | `true`                 | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                                | `true`                 | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                                | `false`                | Muestra un esqueleto en lugar de la lista.                                                 |
| `labels`       | `Partial<GenericGradedWorkWidgetLabels>` | `{}`                   | Textos de los estados (entregado, vacío, cargando).                                        |
| `widgetLabels` | `Partial<GenericWidgetLabels>`           | `{}`                   | Textos del menú del widget.                                                                |

`GenericGradedWorkItem`: `id`, `title`, `subtitle?`, `score?` (`null` si aún no tiene nota) y `maxScore?` (100 por defecto).

| Output            | Tipo                | Descripción                                            |
| ----------------- | ------------------- | ------------------------------------------------------ |
| `actionClicked`   | `void`              | Se activó la acción «ver todo».                        |
| `sizeChange`      | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño».               |
| `resizeRequested` | `void`              | **Obsoleto**: usá `sizeChange`. Se emite junto con él. |
| `removed`         | `void`              | Se eligió «Quitar widget».                             |

## Uso

```html
<generic-graded-work-widget [items]="grades()" size="medium" (actionClicked)="openGrades()" />

<generic-graded-work-widget
  title="Últimas entregas"
  actionLabel="Ver entregas"
  [items]="deliveries()"
  size="large"
/>
```
