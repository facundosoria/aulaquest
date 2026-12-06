# generic-stat

KPI de dashboard: etiqueta, valor grande, hint e ícono opcional.

## Cuándo usarlo

- Un número destacado (KPI).

## Alternativas

- [`generic-chart`](../chart/chart.md): una serie de datos.
- [`generic-progress`](../progress/progress.md): un avance.

## API

| Nombre        | Tipo                                                           | Default     |
| ------------- | -------------------------------------------------------------- | ----------- |
| `label`       | `string`                                                       | `''`        |
| `value`       | `string \| number`                                             | `''`        |
| `hint`        | `string`                                                       | `''`        |
| `tone`        | `primary \| secondary \| gold \| success \| danger \| neutral` | `'neutral'` |
| `icon`        | `GenericIconName \| undefined`                                 | `undefined` |
| `of`          | `string`                                                       | `''`        |
| `bar`         | `number \| undefined` (0–100)                                  | `undefined` |
| `pressable`   | `boolean`                                                      | `false`     |
| `pressed`     | `boolean` (model)                                              | `false`     |
| `filterLabel` | `string`                                                       | `''`        |
| `appearance`  | `'boxed' \| 'plain'` (`plain`: sin borde, fondo ni padding)    | `'boxed'`   |
| `size`        | `'md' \| 'display'` (`display`: valor en `--fs-display`)       | `'md'`      |
| `barTone`     | `'reward' \| 'accent'` (relleno de la barra: dorado o acento)  | `'reward'`  |

`of` y `bar` muestran el sufijo ("/ 500") y la barra de progreso de la franja `wallet-strip`. Con `pressable` la métrica pasa a ser un botón con `aria-pressed` (útil para filtrar); `filterLabel` agrega el texto "Filtrar …" arriba a la derecha.

`appearance="plain"` deja solo las cifras, para una fila de métricas dentro de una tarjeta o un encabezado en lugar de una fila de cajas. `size="display"` agranda el valor al tamaño display. `barTone="accent"` pinta la barra con el acento primario: el dorado (`reward`) es para XP y recompensas, no para una proporción como el porcentaje de alumnos.

## Uso

```html
<generic-stat label="Alumnos" [value]="128" hint="+12 esta semana" icon="user" tone="primary" />
```

```html
<generic-stat label="XP" [value]="320" of="/ 500" [bar]="64" />
<generic-stat
  label="Monedas"
  [value]="1240"
  tone="gold"
  hint="Métrica que además filtra"
  [pressable]="true"
  [(pressed)]="onlyCoins"
  filterLabel="Filtrar movimientos"
/>
```

## Additional presentation APIs (0.10.0)

`itemKind?: ItemKind` renders decorative item artwork instead of `icon`; `itemTier` defaults to 1. `layout`: stacked (default) or inline for resource summaries. Label, value, suffix, hint and pressable behavior remain available.
