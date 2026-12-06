# generic-time-field

Hora del día en formato 24 h (`'HH:mm'`), igual en todos los navegadores. Reemplaza al `<input type="time">` nativo, que muestra AM/PM según el idioma del sistema del usuario y no se puede forzar a 24 h.

Son dos `select` nativos (hora 00–23 y minutos) dentro de un grupo con el `label`; cada uno tiene su propio nombre accesible ("Hora", "Minutos").

## Cuándo usarlo

- Hora del día en 24 h.

## Alternativas

- [`generic-date-time-field`](../date-time-field/date-time-field.md): fecha y hora.

## API

| Nombre        | Tipo                          | Default     |
| ------------- | ----------------------------- | ----------- |
| `value`       | model `string` (`'HH:mm'`)    | `''`        |
| `label`       | `string`                      | `''`        |
| `hint`        | `string`                      | `''`        |
| `error`       | `string`                      | `''`        |
| `required`    | `boolean`                     | `false`     |
| `disabled`    | `boolean`                     | `false`     |
| `minuteStep`  | `number` (minutos por opción) | `5`         |
| `hourLabel`   | `string`                      | `'Hora'`    |
| `minuteLabel` | `string`                      | `'Minutos'` |

- El valor es `''` hasta que se elige una hora; al elegir la hora primero, los minutos se completan con `00`.
- `hasSelection()` vale `true` cuando hay hora o minutos elegidos, aunque `value()` siga en `''` (por ejemplo si solo se eligieron minutos).
- Un valor que no cae en el paso de minutos (por ejemplo `08:07` con `minuteStep` 15) igual se muestra.
- Para limpiar el campo desde afuera (botón "Limpiar", reset del formulario) llamá a `clear()` con una referencia (`#start` → `start.clear()`): escribir `''` en `value` no limpia una hora a medio elegir, porque el valor ya es `''`.

## Uso

```html
<generic-time-field label="Hora de inicio" [minuteStep]="15" [(value)]="start" />
```
