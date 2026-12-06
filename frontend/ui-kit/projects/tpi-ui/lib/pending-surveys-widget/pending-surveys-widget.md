# generic-pending-surveys-widget

Widget del home de alumnos con las encuestas que faltan responder. Cada fila muestra el nombre de la encuesta, una línea de detalle («Anónima · cierra el 14 nov») y el estado «Pendiente» a la derecha, en color de advertencia. La palabra siempre está: el color nunca es lo único que informa.

Arma `generic-widget` con filas `generic-widget-row`. No tiene datos propios ni calcula fechas: quien lo usa pasa la línea de detalle ya redactada.

En `mini` el estado va debajo del detalle, para que el título largo use todo el ancho. En `large` se agrega el subtítulo «Encuestas por responder». Si la lista es larga, el cuerpo hace scroll.

## Cuándo usarlo

- En la grilla «Mi resumen» del home de alumnos.

## Alternativas

- `generic-widget` + `generic-widget-row`: si el contenido no son encuestas.

## API

| Input          | Tipo                                         | Default                  | Descripción                                                                                |
| -------------- | -------------------------------------------- | ------------------------ | ------------------------------------------------------------------------------------------ |
| `items`        | `GenericPendingSurvey[]`                     | `[]`                     | Encuestas a responder, la que cierra antes primero.                                        |
| `size`         | `'mini' \| 'medium' \| 'large'`              | `'mini'`                 | Tamaño del widget.                                                                         |
| `title`        | `string`                                     | `'Encuestas pendientes'` | Título del widget.                                                                         |
| `actionLabel`  | `string`                                     | `'Ver encuestas'`        | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                                    | `true`                   | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                                    | `true`                   | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                                    | `false`                  | Muestra un esqueleto en lugar de la lista.                                                 |
| `labels`       | `Partial<GenericPendingSurveysWidgetLabels>` | `{}`                     | Textos (estado, subtítulo, vacío, cargando).                                               |
| `widgetLabels` | `Partial<GenericWidgetLabels>`               | `{}`                     | Textos del menú del widget.                                                                |

`GenericPendingSurvey`: `id`, `title` y `detail?`.

| Output            | Tipo                | Descripción                                            |
| ----------------- | ------------------- | ------------------------------------------------------ |
| `actionClicked`   | `void`              | Se activó la acción «ver todo».                        |
| `sizeChange`      | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño».               |
| `resizeRequested` | `void`              | **Obsoleto**: usá `sizeChange`. Se emite junto con él. |
| `removed`         | `void`              | Se eligió «Quitar widget».                             |

## Uso

```html
<generic-pending-surveys-widget [items]="surveys()" size="large" (actionClicked)="openSurveys()" />
```
