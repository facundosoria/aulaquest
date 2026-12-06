# generic-segmented

Botones excluyentes para filtros y cambios de modo chicos. Cada opción puede mostrar un contador.

## Cuándo usarlo

- Filtro o modo chico con pocas opciones visibles.

## Alternativas

- [`generic-tabs`](../tabs/tabs.md): cambiar de sección.
- [`generic-view-toggle`](../view-toggle/view-toggle.md): solo tarjetas / grilla.
- [`generic-radio-group`](../radio-group/radio-group.md): formularios.

## API

| Nombre         | Tipo                                   | Default     |
| -------------- | -------------------------------------- | ----------- |
| `options`      | `GenericSegmentedOption[]` (requerido) | —           |
| `value`        | `string` (model)                       | `''`        |
| `label`        | `string` (requerido)                   | —           |
| `size`         | `sm \| md \| lg \| control`            | `'md'`      |
| `fullWidth`    | `boolean`                              | `false`     |
| `equalWidth`   | `boolean`                              | `false`     |
| `selectedTone` | `default \| primary`                   | `'default'` |

`size="control"` iguala la altura exterior del control (`38px`, `--control-height`) a la de los campos de formulario (`generic-input`, `generic-select`) y estira sus opciones para llenar la caja, de modo que queden alineados en la misma fila. `md` (default) y `sm` mantienen las alturas compactas de siempre.

## Sin contador

El estándar del kit es **opciones sin número**: se ven más limpias y se leen igual en todas las pantallas. El campo `count` se mantiene por compatibilidad con quien ya lo usa, pero no lo uses en pantallas nuevas.

## Uso

`equalWidth` reparte el ancho de la opción más ancha entre todas sin estirar el control; `selectedTone="primary"` pinta la opción elegida con el color primario. Combinadas (`fullWidth` + `equalWidth`), el control ocupa todo el ancho y las opciones se reparten ese ancho en partes iguales. Mantienen `role="group"` y `aria-pressed`.

```html
<generic-segmented
  label="Estado de la oferta"
  [(value)]="status"
  [options]="[{ value: 'all', label: 'Todas' }, { value: 'on', label: 'Activas' }]"
/>
```
