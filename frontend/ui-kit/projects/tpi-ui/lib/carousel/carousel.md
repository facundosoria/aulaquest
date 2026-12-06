# generic-carousel

Selector de un valor en una sola línea, para listas de niveles de cualquier largo. La opción elegida queda centrada, en negrita y con un subrayado corto; las vecinas se desvanecen por los bordes. Mide 40 px de alto, como los controles de formulario.

## Cuándo usarlo

- Elegir un nivel (por ejemplo la dificultad de un desafío) en un formulario, con más opciones de las que entran como botones.

## Alternativas

- [`generic-segmented`](../segmented/segmented.md): pocas opciones, todas visibles a la vez.
- [`generic-radio-group`](../radio-group/radio-group.md): formularios con opciones que necesitan descripción.
- [`generic-select`](../select/select.md): listas largas que no son niveles ordenados.

## API

| Nombre          | Tipo                      | Default      |
| --------------- | ------------------------- | ------------ |
| `options`       | `GenericCarouselOption[]` | `[]`         |
| `label`         | `string` (requerido)      | —            |
| `value`         | `string` (model)          | `''`         |
| `disabled`      | `boolean`                 | `false`      |
| `loop`          | `boolean`                 | `true`       |
| `previousLabel` | `string`                  | `'Previous'` |
| `nextLabel`     | `string`                  | `'Next'`     |

`GenericCarouselOption` es `{ value: string; label: string; disabled?: boolean }`. El cambio se emite con `valueChange` (la sintaxis `[(value)]` lo cubre). Con `loop`, desde la última opción se vuelve a la primera; sin `loop`, las flechas se desactivan en los extremos. Las opciones deshabilitadas se saltean. Si `value` no coincide con ninguna opción, nada queda centrado: la primera flecha derecha elige la primera opción habilitada y la izquierda la última.

## Cómo se mueve

- **Teclado** (la lista enfocada): `←` y `→` cambian de opción; `Home` y `End` van a la primera y a la última habilitadas.
- **Flechas laterales**: botones con nombre accesible, fuera del orden de Tab.
- **Clic** sobre una opción.
- **Arrastre o swipe** horizontal y **rueda**: atajos. La rueda vertical solo actúa con la lista enfocada, para no bloquear el scroll de la página; la horizontal siempre actúa.

Arrastre, rueda y flechas nunca son la única forma de usarlo: el teclado cubre todo.

## Accesibilidad

- Lista con `role="listbox"`, nombre desde `label`, `aria-activedescendant` y opciones `role="option"` con `aria-selected`.
- El elegido se distingue por negrita y subrayado, no solo por color. El texto no elegido usa `--text-muted` (4.5:1 sobre las superficies del kit).
- Foco visible con el anillo del kit. Con `disabled` la lista sale del orden de Tab y se marca `aria-disabled`.
- Con `prefers-reduced-motion: reduce` no hay animación de desplazamiento.
- Pasá `previousLabel` y `nextLabel` en el idioma de la app.

## Uso

```html
<generic-carousel
  label="Dificultad"
  previousLabel="Anterior"
  nextLabel="Siguiente"
  [options]="[
    { value: 'easy', label: 'Fácil' },
    { value: 'medium', label: 'Media' },
    { value: 'hard', label: 'Difícil' },
  ]"
  [(value)]="difficulty"
/>
```
