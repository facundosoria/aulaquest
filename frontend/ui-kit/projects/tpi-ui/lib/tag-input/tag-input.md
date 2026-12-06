# generic-tag-input

Campo para un conjunto chico de etiquetas quitables. Se escribe texto libre (Enter o una coma lo confirman) o se elige una sugerencia que aporta el host; el host filtra las sugerencias escuchando `query`. Es un _editable combobox_ de WAI-ARIA con autocompletado de lista.

## Cuándo usarlo

- Etiquetar una pregunta, un recurso o un desafío con 1–N etiquetas existentes o nuevas.

## Alternativas

- [`generic-combobox`](../combobox/combobox.md) con `searchable`: elegir **una** opción de una lista cerrada.
- [`generic-input`](../input/input.md): texto de una línea.

## API

| Nombre                                                                                                      | Tipo                     | Default                      |
| ----------------------------------------------------------------------------------------------------------- | ------------------------ | ---------------------------- |
| `label`                                                                                                     | `string` (requerido)     | —                            |
| `value`                                                                                                     | `string[]` (model)       | `[]`                         |
| `suggestions`                                                                                               | `GenericTagSuggestion[]` | `[]`                         |
| `separators`                                                                                                | `string[]`               | `[',', 'Enter']`             |
| `addLabel`                                                                                                  | `string`                 | `''`                         |
| `mono`                                                                                                      | `boolean`                | `false`                      |
| `maxTags`                                                                                                   | `number \| undefined`    | `undefined` (sin límite)     |
| `hint` / `error`                                                                                            | `string`                 | `''`                         |
| `disabled`                                                                                                  | `boolean`                | `false`                      |
| `loading`                                                                                                   | `boolean`                | `false`                      |
| `placeholder`                                                                                               | `string`                 | `''`                         |
| `query`                                                                                                     | output `string`          | texto escrito, recortado     |
| `removeLabel`, `suggestionsLabel`, `addedLabel`, `removedLabel`, `limitLabel`, `loadingLabel`, `countLabel` | `string`                 | textos en español, para i18n |

`GenericTagSuggestion` es `{ id: string; name: string }`. `value` guarda siempre el valor canónico: el texto recortado y con espacios colapsados, o el `name` de la sugerencia elegida. No se repiten etiquetas (sin distinguir mayúsculas), no se agregan vacías y, con `maxTags`, la que excede el límite se ignora y se anuncia.

Las entradas de `separators` de un solo carácter (p. ej. `,`) parten el texto escrito; las de varios caracteres son nombres de tecla (`Enter`, `Tab`, `Space`) y se manejan en `keydown`. `Enter` solo evita el envío del formulario cuando es un separador. Con `separators` se puede restringir los separadores a `['Enter']`, permitiendo conservar comas en fragmentos de código o texto libre (ej. `foo(a, b)`). Si usás `Tab` como separador, el primer `Tab` con texto escrito agrega la etiqueta en vez de mover el foco, y el siguiente `Tab` ya lo mueve; evitalo si el campo es el último de un formulario corto. `addLabel` muestra un botón visible para agregar la etiqueta actual sin necesidad de presionar Enter. `mono` renderiza las etiquetas y el campo con tipografía monoespaciada (`--font-mono`).

El texto que se escribe y no se confirma no se agrega solo al perder el foco: queda en el campo.

## Accesibilidad

- Etiqueta visible ligada al campo; `hint` y `error` lo describen (`aria-describedby`) y `error` marca `aria-invalid`.
- `role="combobox"` con `aria-autocomplete="list"`, `aria-expanded`, `aria-controls` y `aria-activedescendant`; las sugerencias son un `role="listbox"`. El foco nunca sale del campo; la opción activa se distingue también por contorno y peso, no solo por color.
- Teclado: escribir filtra (vía `query`); `↓`/`↑` abren y mueven la sugerencia; `Enter` elige la sugerencia solo si se llegó a ella con las flechas; si no, confirma el texto escrito aunque sea prefijo de una sugerencia (y no envía el formulario mientras haya algo que confirmar); `,` confirma; `Escape` cierra la lista; `Backspace` con el campo vacío quita la última etiqueta.
- Cada etiqueta tiene un botón "Quitar etiqueta: …" de al menos 24×24 px (32×32 con puntero táctil). Al quitar, el foco vuelve al campo.
- Una región `role="status"` (siempre montada) anuncia altas, bajas, el límite alcanzado, la cantidad de sugerencias y la carga.
- La caja usa los tokens compartidos `--control-*` (claro/oscuro, arcade/sober).

## Uso

```html
<generic-tag-input
  label="Etiquetas"
  hint="De 1 a 5 etiquetas"
  [maxTags]="5"
  [loading]="searching()"
  [suggestions]="found()"
  (query)="search($event)"
  [(value)]="tags"
/>
```
