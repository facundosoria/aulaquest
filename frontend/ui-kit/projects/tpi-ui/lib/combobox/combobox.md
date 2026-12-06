# generic-combobox

Selector compacto con lista: un botón con un prefijo (`label`, por ejemplo "Permiso:") y el valor actual, que abre un listbox de opciones. Pensado para filtros en barras de herramientas.

Teclado: flechas arriba/abajo abren y mueven la opción activa, Inicio/Fin saltan a los extremos, Enter o Espacio eligen, Escape cierra. Un clic afuera también cierra.

## Cuándo usarlo

- Filtro compacto en una barra de herramientas.

## Alternativas

- [`generic-select`](../select/select.md): un campo de formulario.
- [`generic-segmented`](../segmented/segmented.md): pocas opciones siempre visibles.

## API

| Nombre         | Tipo                      | Default     |
| -------------- | ------------------------- | ----------- |
| `options`      | `GenericComboboxOption[]` | `[]`        |
| `label`        | `string`                  | `''`        |
| `ariaLabel`    | `string`                  | `''`        |
| `size`         | `'sm' \| 'md'`            | `'md'`      |
| `disabled`     | `boolean`                 | `false`     |
| `value`        | `string` (model)          | `''`        |
| `error`        | `string`                  | `''`        |
| `hint`         | `string`                  | `''`        |
| `disabledHint` | `string`                  | `''`        |
| `required`     | `boolean`                 | `false`     |
| `labelHidden`  | `boolean`                 | `false`     |
| `clearable`    | `boolean`                 | `false`     |
| `clearLabel`   | `string`                  | `'Limpiar'` |

`GenericComboboxOption` es `{ value: string; label: string }`.

## Uso

```html
<generic-combobox
  label="Permiso:"
  size="sm"
  [(value)]="permission"
  [options]="[
    { value: '', label: 'Todos' },
    { value: 'manager', label: 'Gestor' },
    { value: 'teacher', label: 'Profesor' }
  ]"
/>
```

## Búsqueda (`searchable`)

Con `searchable` el trigger pasa a ser un campo de texto (patrón _editable combobox_ de WAI-ARIA con autocompletado de lista): al escribir se filtran las opciones por `label`, `description` y `badge` (sin distinguir mayúsculas), y si nada coincide se muestra el estado vacío (`emptyLabel`, `'No hay resultados'` por defecto). Fuera de la escritura el campo muestra la etiqueta de la opción elegida; `Escape` o perder el foco la restauran.

| Nombre              | Tipo      | Default               |
| ------------------- | --------- | --------------------- |
| `searchable`        | `boolean` | `false`               |
| `emptyLabel`        | `string`  | `'No hay resultados'` |
| `searchPlaceholder` | `string`  | `''`                  |

`GenericComboboxOption` suma `description?: string` (segunda línea) y `badge?: string` (chip al final de la fila); se muestran siempre que existan, también sin `searchable`.

Accesibilidad: el `<input>` tiene `role="combobox"`, `aria-autocomplete="list"`, `aria-expanded`, `aria-controls` y `aria-activedescendant`; la lista es un `role="listbox"` con `role="option"` y `aria-selected`. El foco nunca sale del campo. Flechas mueven la opción activa (y abren la lista), `Enter` elige, `Escape` cierra; `Espacio`, `Inicio` y `Fin` quedan para el texto. El estado vacío se anuncia con una región `role="status"` siempre montada.

```html
<generic-combobox
  searchable
  label="Desafío:"
  emptyLabel="Ningún desafío coincide"
  [(value)]="challengeId"
  [options]="[
    { value: 'c1', label: 'Ordenamiento', description: 'CH-101', badge: 'Fácil' },
    { value: 'c2', label: 'Grafos', description: 'CH-204', badge: 'Difícil' }
  ]"
/>
```

`fullWidth` es `false` por defecto. Al activarlo, el trigger ocupa el ancho disponible y elimina el mínimo intrínseco, útil dentro de grids y flex.

## Selección múltiple (`multiple`)

Con `multiple` elegir una opción la alterna y la lista queda abierta; la selección es el modelo `values` (`string[]`) y se muestra como chips con un botón para quitar cada uno (nombre accesible `removeLabel` + etiqueta, 24px mínimo). `value` se ignora en este modo. El listbox expone `aria-multiselectable`. Combinable con `searchable`.

## Opciones asíncronas

| Nombre          | Tipo               | Default       |
| --------------- | ------------------ | ------------- |
| `multiple`      | `boolean`          | `false`       |
| `values`        | `string[]` (model) | `[]`          |
| `loading`       | `boolean`          | `false`       |
| `loadingLabel`  | `string`           | `'Cargando…'` |
| `filterLocally` | `boolean`          | `true`        |
| `removeLabel`   | `string`           | `'Quitar'`    |
| `searchChange`  | `output<string>`   | -             |
| `queryChange`   | `output<string>`   | -             |

El componente no hace HTTP: el host escucha `searchChange` o `queryChange` (texto escrito; `''` al cerrar), carga las opciones y las pasa por `options` mientras `loading` está activo (fila de carga y `aria-busy`). Con `filterLocally="false"` el componente no filtra la lista. Las etiquetas ya elegidas se recuerdan, así los chips sobreviven a listas que ya no las contienen.

```html
<generic-combobox
  multiple
  searchable
  [filterLocally]="false"
  [loading]="loading()"
  [options]="results()"
  [(values)]="selected"
  (searchChange)="search($event)"
/>
```
