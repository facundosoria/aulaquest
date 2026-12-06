# generic-date-time-field

Fecha y hora con la hora en formato 24 h. Reemplaza al `<input type="datetime-local">` nativo, cuya parte de hora muestra AM/PM según el idioma del sistema.

Combina el calendario nativo (`type="date"`) con `generic-time-field`. El valor **mantiene el formato de `datetime-local`** (`'yyyy-mm-ddTHH:mm'`, hora local), así que las conversiones que ya existen en el proyecto siguen funcionando: alcanza con cambiar el `<input type="datetime-local">` por este componente.

## Cuándo usarlo

- Fecha y hora en 24 h.

## Alternativas

- [`generic-time-field`](../time-field/time-field.md): solo la hora.

## API

| Nombre                 | Tipo                                  | Default   |
| ---------------------- | ------------------------------------- | --------- |
| `value`                | model `string` (`'yyyy-mm-ddTHH:mm'`) | `''`      |
| `label`                | `string`                              | `''`      |
| `hint`                 | `string`                              | `''`      |
| `error`                | `string`                              | `''`      |
| `required`             | `boolean`                             | `false`   |
| `disabled`             | `boolean`                             | `false`   |
| `min`, `max`           | `string` (mismo formato que `value`)  | `''`      |
| `minuteStep`           | `number`                              | `5`       |
| `dateLabel`            | `string`                              | `'Fecha'` |
| `clearTimeOnDateClear` | `boolean`                             | `true`    |

- El valor es `''` hasta que hay fecha y hora; un campo a medio completar conserva lo elegido y expone `partial()` en `true` para distinguirlo de un campo vacío.
- Al vaciar el input de fecha, también se vacían los selects de hora y minutos (`clearTimeOnDateClear` en `true` por defecto). Pasá `[clearTimeOnDateClear]="false"` si querés conservar la hora.
- `min` y `max` limitan los días del calendario con su parte de fecha.
- Para limpiar el campo desde afuera llamá a `clear()` (`#due` → `due.clear()`): escribir `''` en `value` no limpia una fecha sin hora, porque el valor ya es `''`.
- A diferencia de `datetime-local`, la hora de `min`/`max` no se valida: si el formulario la necesita, validala en el componente que lo usa.

## Uso

```html
<generic-date-time-field
  label="Cierre de entregas"
  min="2026-03-01T00:00"
  max="2026-07-31T23:59"
  [(value)]="dueAt"
/>
```
