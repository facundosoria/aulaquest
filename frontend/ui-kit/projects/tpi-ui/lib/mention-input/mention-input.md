# generic-mention-input

Campo de texto (una línea o varias) que sugiere menciones mientras se escribe `@palabra`, siguiendo el patrón _editable combobox_ de WAI-ARIA con autocompletado de lista. El host filtra: escucha `query` y pasa las coincidencias en `options`. Al elegir una, el componente escribe `@etiqueta ` sobre la palabra y emite `picked` para que el host guarde los ids mencionados.

## Cuándo usarlo

- Compositor de un chat o comentario donde se menciona a personas.

## Alternativas

- [`generic-combobox`](../combobox/combobox.md): elegir una opción de una lista, no texto libre.
- [`generic-input`](../input/input.md) / [`generic-textarea`](../textarea/textarea.md): texto sin sugerencias.

## API

| Nombre        | Tipo                          | Default                                                              |
| ------------- | ----------------------------- | -------------------------------------------------------------------- |
| `label`       | `string`                      | `''`                                                                 |
| `ariaLabel`   | `string` (sin `label`)        | `''`                                                                 |
| `placeholder` | `string`                      | `''`                                                                 |
| `disabled`    | `boolean`                     | `false`                                                              |
| `multiline`   | `boolean` (textarea)          | `false`                                                              |
| `rows`        | `number`                      | `3`                                                                  |
| `trigger`     | `string`                      | `'@'`                                                                |
| `options`     | `GenericMentionOption[]`      | `[]`                                                                 |
| `listLabel`   | `string`                      | `''`                                                                 |
| `countLabel`  | `string`                      | `'sugerencias'`                                                      |
| `value`       | `string` (model)              | `''`                                                                 |
| `query`       | output `string \| null`       | palabra tras el disparador en el cursor; `null` fuera de una mención |
| `picked`      | output `GenericMentionOption` | —                                                                    |

`GenericMentionOption` es `{ value: string; label: string; meta?: string }` (`meta`, p. ej. "Alumno", se muestra en la lista). `query` se emite solo cuando cambia y es `''` justo después del disparador. Una mención empieza al inicio del texto o tras un espacio (`mail@host` no es una mención). El componente no filtra ni guarda ids.

## Accesibilidad

- El campo tiene `role="combobox"`, `aria-autocomplete="list"`, `aria-expanded`, `aria-controls` y `aria-activedescendant`; la lista es un `role="listbox"` con nombre (`listLabel`) y opciones `role="option"` con `aria-selected`. Las opciones no son tab stops y el foco nunca sale del campo (elegir con el puntero lo mantiene).
- Teclado: `↓`/`↑` mueven (con vuelta), `Enter` o `Tab` eligen, `Escape` cierra solo la lista (no se propaga a un modal o drawer) y esta se reabre al cambiar la palabra. Sin lista abierta no se intercepta ninguna tecla.
- Una región `role="status"` anuncia la cantidad de sugerencias. Sin coincidencias la lista se oculta.
- La opción activa no depende solo del color: lleva contorno y mayor peso.

## Uso

```html
<generic-mention-input
  label="Mensaje"
  listLabel="Integrantes del canal"
  [options]="matches()"
  (query)="onQuery($event)"
  (picked)="mentions.push($event.value)"
  [(value)]="message"
/>
```

```ts
onQuery(word: string | null) {
  this.matches.set(word === null ? [] : members.filter(m => m.label.toLowerCase().includes(word.toLowerCase())));
}
```
