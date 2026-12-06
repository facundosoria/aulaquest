# generic-progress

Barra de carga continua, segmentada (20 bloques) o de vidas con corazones.

## Cuándo usarlo

- Avance medible de 0 a 100 %.

## Alternativas

- [`generic-xp-bar`](../xp-bar/xp-bar.md): experiencia del TPI.
- [`generic-spinner`](../spinner/spinner.md): carga sin avance conocido.

## API

| Nombre           | Tipo                                                | Default  |
| ---------------- | --------------------------------------------------- | -------- |
| `value`          | `number`                                            | `0`      |
| `max`            | `number`                                            | `100`    |
| `tone`           | `primary \| secondary \| gold \| success \| danger` | `'gold'` |
| `size`           | `sm \| md \| lg`                                    | `'md'`   |
| `label`          | `string`                                            | `''`     |
| `ariaLabel`      | `string`                                            | `''`     |
| `valueText`      | `string \| null`                                    | `null`   |
| `showValue`      | `boolean`                                           | `false`  |
| `showPercent`    | `boolean`                                           | `false`  |
| `segmented`      | `boolean`                                           | `false`  |
| `stack`          | `{ value, tone, label }[]`                          | `[]`     |
| `hearts`         | `boolean`                                           | `false`  |
| `maxDrawnHearts` | `number`                                            | `10`     |

`stack` dibuja una sola barra partida en un tramo por nivel (por ejemplo, preguntas por dificultad): el ancho de cada tramo es proporcional a su `value` sobre la suma de todos. La barra se anuncia como imagen (`role="img"`) con la lista `Fácil: 4, Media: 3, Difícil: 1`, así que el color nunca es la única señal. Reemplaza a `value` y `tone`.

## Uso

```html
<generic-progress [value]="xp" [max]="12000" label="XP" [showValue]="true" tone="gold" />
<generic-progress [value]="72" label="Avance" [showPercent]="true" />
<generic-progress [value]="3" [max]="5" label="Vidas" [hearts]="true" />
```

## Valores que pasan el máximo

La barra dibuja `value` recortado a `[0, max]`, así que un uso de 135 % se ve igual que uno de 100 %. `aria-valuenow` recibe el `value` tal cual, y un lector de pantalla puede ignorar o recortar un número fuera de rango.

Para que se entienda que se pasó del tope, pasá `valueText` con la medida real: se expone como `aria-valuetext` y los lectores lo anuncian en lugar del número. Con `null` (el valor por defecto) el atributo no se renderiza.

```html
<generic-progress
  [value]="100"
  tone="danger"
  label="Tope mensual · 135,4 %"
  valueText="135,4 % del tope mensual"
/>
```

Sin `showPercent`: ese texto muestra el porcentaje de la barra (100 %), no la medida real. Mostrá la medida real en el `label` o en un texto aparte.

## Additional presentation APIs (0.10.0)

`valueSize`: normal (default) or large. Large emphasizes the value beside the continuous bar when `showPercent` or `showValue` is enabled. It does not change heart or segmented variants.

## Modo vidas / corazones (`hearts`) y formato compacto

Cuando `hearts` está activo (`true`), el componente representa las vidas mediante corazones en lugar de una barra de progreso continua.

Para evitar que una cantidad grande de vidas desborde el contenedor visual, `maxDrawnHearts` (por defecto `10`) define el límite máximo de corazones a dibujar:

- **Modo normal (`round(max) <= maxDrawnHearts`)**: se dibuja un corazón por cada unidad de `max`. Cada corazón se muestra lleno si su posición es menor que `value`, o vacío (`.tpi-lost`) en caso contrario. El texto `value/max` se muestra únicamente si `showValue` es `true`.
- **Modo compacto (`round(max) > maxDrawnHearts`)**: se colapsa a **un único corazón** (lleno si `round(value) > 0`, vacío con la clase `.tpi-lost` si no: el corazón se redondea igual que en el modo normal, mientras que el texto muestra `value` y `max` tal cual), seguido **siempre** del texto `value/max` numérico, independientemente del valor de `showValue`.

> **Cambio visible al actualizar:** el tope por defecto es 10, así que una vista que hoy dibuja más de 10 corazones pasa a mostrar el texto `value/max` sin pedirlo. Si la vista ya pone su propio contador al lado del componente, hay que sacarlo para que no se vea duplicado.

En modo compacto, el texto numérico refleja el valor real de `value` sin recortarlo a `max` (por ejemplo, si el usuario conserva 150 vidas con un máximo reducido a 120, se muestra `150/120`). Como `aria-valuenow` puede quedar fuera de rango, en modo compacto `aria-valuetext` toma ese mismo texto `value/max` cuando `valueText` es `null` o vacío, así lo que se escucha coincide con lo que se ve.

### Coerción de `maxDrawnHearts`

El valor de `maxDrawnHearts` se coerciona internamente a un número entero mayor o igual a 1 (`Math.max(1, Math.floor(raw))`). Si se proporciona `0`, números negativos o `NaN`, se utiliza `1`. `Infinity` significa sin tope: siempre se dibujan todos los corazones. Números decimales se redondean hacia abajo al entero anterior para asegurar que nunca se dibujen más corazones que el tope especificado.

### Tabla de casos

| Caso                        | Condición                                           | Corazones dibujados           | Texto `value/max`                     |
| --------------------------- | --------------------------------------------------- | ----------------------------- | ------------------------------------- |
| Normal                      | `round(max) < maxDrawnHearts`                       | `round(max)` corazones        | Visible solo si `showValue` es `true` |
| En el tope                  | `round(max) === maxDrawnHearts`                     | `maxDrawnHearts` corazones    | Visible solo si `showValue` es `true` |
| Compacto con vidas          | `round(max) > maxDrawnHearts` y `round(value) > 0`  | 1 corazón lleno               | Siempre visible                       |
| Compacto sin vidas          | `round(max) > maxDrawnHearts` y `round(value) <= 0` | 1 corazón vacío (`.tpi-lost`) | Siempre visible                       |
| Vidas que superan el máximo | `round(max) > maxDrawnHearts` y `value > max`       | 1 corazón lleno               | Muestra valor real (ej. `150/120`)    |
| Sin vidas                   | `max = 0`                                           | 0 corazones                   | Visible solo si `showValue` es `true` |
