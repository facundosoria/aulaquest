# generic-date-field

Campo de fecha (sin hora) que **siempre** muestra y acepta `dd/mm/aaaa`, sin importar el idioma del navegador. Reemplaza a `<input type="date">`, que se dibuja según el idioma del navegador (`mm/dd/yyyy` en uno en inglés). Se puede escribir la fecha o elegirla en un calendario.

El valor mantiene el formato de `type="date"` (`'yyyy-mm-dd'`), así que las conversiones existentes siguen funcionando. Es `''` hasta que haya una fecha completa, real y dentro de `min`/`max`.

## Cuándo usarlo

- Una fecha sola (inicio y fin de una cohorte, vencimiento) que debe verse igual en todos los navegadores.

## Alternativas

- [`generic-date-time-field`](../date-time-field/date-time-field.md): fecha y hora (24 h).
- [`generic-time-field`](../time-field/time-field.md): solo la hora.
- [`generic-input`](../input/input.md) con `type="date"`: usa el selector nativo, cuyo formato depende del navegador.

## API

| Nombre        | Tipo             | Default         |
| ------------- | ---------------- | --------------- |
| `label`       | `string`         | `''`            |
| `hint`        | `string`         | `''`            |
| `error`       | `string`         | `''`            |
| `required`    | `boolean`        | `false`         |
| `disabled`    | `boolean`        | `false`         |
| `min`         | `string`         | `''` (sin tope) |
| `max`         | `string`         | `''` (sin tope) |
| `name`        | `string`         | `''`            |
| `placeholder` | `string`         | `'dd/mm/aaaa'`  |
| `locale`      | `string`         | `'es-AR'`       |
| `value`       | `string` (model) | `''`            |

`min`, `max` y `value` van en `'yyyy-mm-dd'`. `locale` solo cambia los nombres de meses y días del calendario; lo que se escribe es siempre `dd/mm/aaaa`.

`focus()` enfoca el campo de texto.

## Escribir, pegar y formularios nativos

- Al escribir se agregan las barras solas. Al pegar se leen los formatos conocidos: `d/m/aaaa` (también con `-` o `.`) y `aaaa-mm-dd`, con o sin hora; no se interpreta `mm/dd`.
- Con `name`, un `<input type="hidden">` lleva el valor ISO (`yyyy-mm-dd`, o vacío si la fecha no está completa) en un submit nativo. El campo de texto no tiene `name`, así que no envía `dd/mm/aaaa`.
- Un texto que no es una fecha usable (`22/1`, `31/04/2026`, fuera de `min`/`max`) deja el campo inválido para la validación nativa (`checkValidity()`), también con `required`, con el mismo mensaje que muestra el componente.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en español.

| Nombre               | Tipo     | Default                  |
| -------------------- | -------- | ------------------------ |
| `dateLabel`          | `string` | `'Fecha'`                |
| `pickerLabel`        | `string` | `'Elegir fecha'`         |
| `previousMonthLabel` | `string` | `'Mes anterior'`         |
| `nextMonthLabel`     | `string` | `'Mes siguiente'`        |
| `invalidLabel`       | `string` | `'Fecha inválida'`       |
| `outOfRangeLabel`    | `string` | `'Fecha fuera de rango'` |

- `dateLabel` nombra el campo cuando no hay `label` visible; `pickerLabel` nombra el botón del calendario y el diálogo.
- `hint` y el error quedan enlazados por `aria-describedby`; con error, el campo expone `aria-invalid`.
- `error` tiene prioridad. Sin él, el campo muestra `invalidLabel` (texto incompleto o fecha inexistente) o `outOfRangeLabel` (fuera de `min`/`max`) recién cuando se sale del campo.

### Calendario

Sigue el patrón _date picker dialog_ de WAI-ARIA, sobre [`generic-popover`](../popover/popover.md): el botón abre un diálogo no modal con una grilla (`role="grid"`) de un solo tab stop. Abre sobre el día elegido o, si no hay, sobre hoy (siempre dentro de `min`/`max`).

| Tecla                 | Acción                             |
| --------------------- | ---------------------------------- |
| `←` `→`               | Día anterior / siguiente           |
| `↑` `↓`               | Semana anterior / siguiente        |
| `Inicio` / `Fin`      | Primer / último día de la semana   |
| `RePág` / `AvPág`     | Mes anterior / siguiente           |
| `Mayús + RePág/AvPág` | Año anterior / siguiente           |
| `Enter` o `Espacio`   | Elegir el día enfocado y cerrar    |
| `Escape`              | Cerrar y devolver el foco al botón |

El día de hoy lleva un marco (no depende solo del color), el elegido va relleno y subrayado en modo de colores forzados, y los días fuera de rango están deshabilitados.

## Uso

```html
<generic-date-field
  label="Inicio de cursada"
  hint="Siempre se ve como dd/mm/aaaa."
  min="2026-03-01"
  max="2026-07-31"
  [(value)]="start"
/>
```
