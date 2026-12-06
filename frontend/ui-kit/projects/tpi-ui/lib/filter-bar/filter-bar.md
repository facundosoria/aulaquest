# generic-filter-bar

Barra de herramientas para listados: búsqueda con debounce, grupos de `generic-filter`, selectores múltiples y rangos de fechas, todo reportado por un único `value`.

## Cuándo usarlo

- Una pantalla de listado necesita buscar, filtrar por varios valores y por fechas a la vez.

## Alternativas

- [`generic-filter`](../filter/filter.md): solo el panel de filtros por grupos.
- [`generic-search-field`](../search-field/search-field.md): solo búsqueda.
- [`generic-combobox`](../combobox/combobox.md): un único selector.

## API

| Nombre              | Tipo                            | Default                 |
| ------------------- | ------------------------------- | ----------------------- |
| `value`             | `GenericFilterBarValue` (model) | vacío                   |
| `label`             | `string`                        | `'Filtros de la lista'` |
| `showSearch`        | `boolean`                       | `true`                  |
| `searchLabel`       | `string`                        | `'Buscar'`              |
| `searchPlaceholder` | `string`                        | `'Buscar'`              |
| `debounce`          | `number` (ms)                   | `300`                   |
| `groups`            | `GenericFilterGroup[]`          | `[]`                    |
| `multiSelects`      | `GenericFilterBarMultiSelect[]` | `[]`                    |
| `dateRanges`        | `GenericFilterBarDateRange[]`   | `[]`                    |
| `fromLabel`         | `string`                        | `'desde'`               |
| `toLabel`           | `string`                        | `'hasta'`               |
| `clearLabel`        | `string`                        | `'Limpiar filtros'`     |
| `disabled`          | `boolean`                       | `false`                 |

`GenericFilterBarValue` es `{ search: string; filters: Record<string, string[]>; ranges: Record<string, { from: string; to: string }> }`. Los grupos de `generic-filter` y los selectores múltiples guardan en `filters` bajo su `key`; los rangos usan fechas `yyyy-mm-dd` (`''` = abierto). `search` solo cambia pasados `debounce` ms desde la última tecla; el resto de los cambios es inmediato. Con `debounce="0"` la búsqueda es inmediata.

El rango de fechas usa dos `generic-date-field` (cada uno limita al otro con `min`/`max`) hasta que exista un selector de rango dedicado. El botón de limpiar aparece cuando hay algo activo.

El componente no filtra datos ni hace HTTP: el host aplica `value` (por ejemplo con `applyGenericFilters`).

## Accesibilidad

La barra es un `role="group"` con nombre (`label`); cada control tiene nombre accesible, el rango de fechas es un grupo con nombre y los chips del combobox tienen botones de 24px para quitar.

```html
<generic-filter-bar
  [multiSelects]="[{ key: 'status', label: 'Estado', options: statuses }]"
  [dateRanges]="[{ key: 'created', label: 'Creado' }]"
  [(value)]="query"
/>
```
