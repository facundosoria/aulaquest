# generic-date-range-picker

Calendario en línea para elegir un rango de días. El primer click fija `start`, el segundo `end` (se ordenan solos); un tercero empieza otro rango. Las fechas son `'yyyy-mm-dd'`, igual que [`generic-date-field`](../date-field/date-field.md), de cuyos helpers se vale.

## Cuándo usarlo

- Filtrar por período, reservar un rango, reportes.

## Alternativas

- [`generic-date-field`](../date-field/date-field.md): una sola fecha, con texto y popover.

## API

| Nombre               | Tipo                                    | Default                        |
| -------------------- | --------------------------------------- | ------------------------------ |
| `start`              | `model<string>`                         | `''`                           |
| `end`                | `model<string>`                         | `''`                           |
| `min`                | `string`                                | `''` (sin límite)              |
| `max`                | `string`                                | `''` (sin límite)              |
| `disabled`           | `boolean`                               | `false`                        |
| `locale`             | `string`                                | `'es-AR'`                      |
| `ariaLabel`          | `string`                                | `'Rango de fechas'`            |
| `previousMonthLabel` | `string`                                | `'Mes anterior'`               |
| `nextMonthLabel`     | `string`                                | `'Mes siguiente'`              |
| `clearLabel`         | `string`                                | `'Limpiar'`                    |
| `summaryLabel`       | `(start, end) => string`                | `Del dd/mm/aaaa al dd/mm/aaaa` |
| `emptyLabel`         | `string`                                | `'Elegí un rango de fechas'`   |
| `rangeSelected`      | output `{ start: string; end: string }` | —                              |

Método `setRange(start, end)`: fija el rango completo (recorta a `min`/`max` y ordena). Se usa desde botones proyectados en el slot `[presets]`.

Teclado: flechas mueven por día y semana, `Home`/`End` inicio y fin de semana, `PageUp`/`PageDown` el mes (con `Shift`, el año), `Enter`/`Espacio` elige. Inicio, fin y días intermedios se distinguen por borde y peso, no solo por color. Cada cambio se anuncia a lectores de pantalla.

## Uso

```html
<generic-date-range-picker #range [(start)]="from" [(end)]="to" min="2026-01-01">
  <button presets type="button" (click)="range.setRange('2026-10-01', '2026-10-07')">
    Primera semana
  </button>
</generic-date-range-picker>
```
