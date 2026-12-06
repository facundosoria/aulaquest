# generic-heatmap

Matriz de celdas coloreadas por valor, con escala de un solo tono basada en tokens. Es una `<table>` real: cada valor también es texto, así que el color nunca es la única señal y la tabla es su propia alternativa textual.

## Cuándo usarlo

- Intensidad de una medida sobre dos dimensiones (día × hora, alumno × tema).

## Alternativas

- [`generic-chart`](../chart/chart.md): barras, línea y dona.
- [`generic-stacked-bar`](../stacked-bar/stacked-bar.md): una sola barra segmentada.

## API

| Nombre        | Tipo                                   | Default                     |
| ------------- | -------------------------------------- | --------------------------- |
| `rows`        | `string[]`                             | `[]`                        |
| `columns`     | `string[]`                             | `[]`                        |
| `values`      | `(number \| null)[][]` (`[fila][col]`) | `[]`                        |
| `caption`     | `string`                               | `''`                        |
| `min`         | `number \| undefined`                  | menor valor (como máximo 0) |
| `max`         | `number \| undefined`                  | mayor valor                 |
| `valueFormat` | `((value: number) => string) \| null`  | `null`                      |
| `showValues`  | `boolean`                              | `true`                      |
| `interactive` | `boolean`                              | `false`                     |
| `emptyText`   | `string`                               | `'–'`                       |
| `cellLabel`   | `(row, column, value) => string`       | `'fila, columna: valor'`    |
| `cellSelect`  | output `GenericHeatmapCellSelection`   | —                           |

## Accesibilidad

- `<table>` con `<caption>`, `th scope="col"` y `th scope="row"`: cada celda es alcanzable con la navegación de tablas de los lectores de pantalla.
- Con `showValues` en `false` el valor sigue en el DOM como texto solo para lectores de pantalla.
- Con `interactive`, cada celda es un botón (mínimo 24 px, foco visible) con nombre accesible `cellLabel`.
- Las celdas sin dato muestran `emptyText`.
- El texto cambia a `--on-accent-primary` cuando el fondo supera el 50 % de intensidad.

## Uso

```html
<generic-heatmap
  caption="Entregas por día y hora"
  [rows]="['Lun', 'Mar']"
  [columns]="['09h', '10h', '11h']"
  [values]="[[1, 4, 2], [0, 7, null]]"
  (cellSelect)="open($event)"
  interactive
/>
```

## Límites conocidos

El color del texto de cada celda cambia cuando la intensidad cruza `0.5`. Ese umbral no garantiza el contraste AA (4.5:1) con todas las paletas ni en todos los temas: si personalizás la paleta, verificá el contraste de las celdas cercanas a ese valor y no dependas solo del color (usá `title` o el valor visible).
