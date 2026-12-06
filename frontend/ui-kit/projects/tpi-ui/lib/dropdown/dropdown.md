# generic-dropdown

Menú de acciones. No es un select de formulario: para eso usá `generic-select`.

## Cuándo usarlo

- Menú de acciones (⋮, "Más acciones").

## Alternativas

- [`generic-select`](../select/select.md): elegir un valor en un formulario.
- [`generic-popover`](../popover/popover.md): contenido libre flotante.

## API

| Nombre              | Tipo                                  | Default   |
| ------------------- | ------------------------------------- | --------- |
| `label`             | `string`                              | `'Menú'`  |
| `menuLabel`         | `string`                              | `''`      |
| `items`             | `GenericMenuItem[]`                   | `[]`      |
| `variant`           | `'primary' \| 'secondary' \| 'ghost'` | `'ghost'` |
| `size`              | `'sm' \| 'md'`                        | `'sm'`    |
| `align`             | `'left' \| 'right'`                   | `'left'`  |
| `multiple`          | `boolean`                             | `false`   |
| `iconOnly`          | `boolean`                             | `false`   |
| `disabled`          | `boolean`                             | `false`   |
| `matchTriggerWidth` | `boolean`                             | `false`   |
| `truncate`          | `boolean`                             | `false`   |
| `ariaDescribedBy`   | `string`                              | `''`      |
| `itemSelect`        | output `GenericMenuItem`              | —         |

Una opción `danger` que va después de otras se separa con una línea, así la acción destructiva queda al final y marcada ("Archivar", "Eliminar"). Si es la única, o va primera, no se separa.

Con `iconOnly` el botón muestra solo el ícono ⋮ (o ⋯ con `iconOnlyIcon="more-horizontal"`; con `variant="quiet"` es solo el ícono, sin caja, borde ni fondo en ningún estado: en hover solo cambia de color y con teclado muestra el anillo de foco) y `label` pasa a ser su nombre accesible. Es el menú de acciones de filas y cards: usá un `label` que diga de qué es ("Acciones de Ana Torres"), no solo "Acciones".

Con `disabled`, el trigger expone `aria-disabled="true"` y sigue siendo enfocable para que la razón
de solo lectura pueda descubrirse. Pasá en `ariaDescribedBy` el id de un texto visible que explique
el motivo. El menú no abre por mouse ni teclado; si ya estaba abierto cuando se deshabilita, se
cierra y el foco vuelve al trigger.

## Submenú

Una opción con `children` muestra una flecha `›` y abre sus opciones al costado (a la izquierda si no hay lugar) en vez de emitir `itemSelect`. Las opciones del submenú sí lo emiten y cierran los dos niveles. Con `checked` en las hijas, el menú se lee como una elección entre hermanas (`menuitemradio`): `true` muestra la tilde y `false` deja el espacio para que las etiquetas queden alineadas.

```html
<generic-dropdown
  label="Opciones"
  [items]="[{ id: 'size', label: 'Tamaño', children: [{ id: 'mini', label: 'Mini', checked: false }, { id: 'medium', label: 'Medio', checked: true }] }]"
  (itemSelect)="onPick($event)"
/>
```

## Selección múltiple

Con `multiple`, las opciones con `checked` son casillas (`menuitemcheckbox`): cada pick emite `itemSelect` pero el menú **queda abierto** para tildar la siguiente. El componente no guarda la selección: quien lo usa actualiza `checked` en `items`. Escape, Tab y un clic afuera cierran el menú.

```html
<generic-dropdown
  multiple
  label="2 cursos"
  [items]="[{ id: 'a', label: 'BASE DE DATOS I', checked: true }, { id: 'b', label: 'PROGRAMACIÓN 4', checked: true }, { id: 'c', label: 'Programación 5', checked: false }]"
  (itemSelect)="toggle($event)"
/>
```

## Teclado

Al abrir, el foco va a la primera opción habilitada. Flechas arriba y abajo recorren las opciones (con el menú cerrado, lo abren), Inicio y Fin van a la primera y la última, Escape y Tab cierran y devuelven el foco al botón. En una opción con submenú, flecha derecha lo abre y enfoca su primera opción; flecha izquierda o Escape lo cierran y devuelven el foco a la opción que lo abrió, dejando abierto el primer nivel.

## Uso

```html
<generic-dropdown
  label="Cuenta"
  [items]="[{ id: 'profile', label: 'Ver perfil' }, { id: 'out', label: 'Salir', danger: true }]"
  (itemSelect)="onMenu($event)"
/>

<generic-dropdown
  variant="primary"
  size="md"
  label="Nueva pregunta"
  [items]="[{ id: 'manual', label: 'Escribir a mano' }, { id: 'ai', label: 'Generar con IA' }]"
  (itemSelect)="onNewQuestion($event)"
/>

<generic-dropdown
  iconOnly
  align="right"
  label="Acciones de Ana Torres"
  [items]="[{ id: 'edit', label: 'Editar' }, { id: 'delete', label: 'Eliminar', danger: true }]"
  (itemSelect)="onRowAction($event)"
/>
```

## Menu width and long labels

`matchTriggerWidth` makes the menu exactly as wide as the trigger instead of the 220px minimum. The width is measured when the menu opens and again on window resize; entry labels longer than that width wrap (`overflow-wrap: anywhere`) and keep a 24px minimum target height.

`truncate` lets the trigger shrink to its container (`min-width: 0; max-width: 100%`): the visible label ends in an ellipsis, while the full label stays the accessible name (it is the button's text) and is also set as the native `title`. This avoids horizontal page scroll at 320px (WCAG 1.4.10). It has no effect with `iconOnly`.

`menuLabel` names the `<ul role="menu">` independently of the trigger text (for example `"Otros cursos"` when the trigger shows the current course name). When empty, the menu uses `label`.

Keyboard behaviour is unchanged. Check the four arcade/sober × light/dark combinations at 320px and 200% zoom in the showcase; jsdom cannot measure real layout.

```html
<generic-dropdown
  [label]="course.name"
  menuLabel="Otros cursos"
  [items]="otherCourses"
  matchTriggerWidth
  truncate
/>
```
