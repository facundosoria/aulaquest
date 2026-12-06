# generic-option-cards

Grupo de opciones grandes (radios nativos) para decisiones que necesitan explicación, por ejemplo elegir el tipo de desafío antes de completar el formulario. Reemplaza a "tarjetas de tipo" y "plantillas".

## Cuándo usarlo

- Elegir una opción entre pocas que necesitan explicación.

## Alternativas

- [`generic-radio-group`](../radio-group/radio-group.md): opciones cortas.
- [`generic-segmented`](../segmented/segmented.md): filtros chicos.

## API

| Nombre      | Tipo                              | Default         |
| ----------- | --------------------------------- | --------------- |
| `name`      | `string` (requerido)              | —               |
| `label`     | `string` (requerido)              | —               |
| `options`   | `GenericOptionCard[]` (requerido) | —               |
| `value`     | `string \| undefined` (model)     | `undefined`     |
| `infoLabel` | `string`                          | `''`            |
| `density`   | `'comfortable' \| 'compact'`      | `'comfortable'` |
| `columns`   | `number \| undefined`             | `undefined`     |

Cada `GenericOptionCard` admite, además de `icon`, un `item` (ítem pixel-art como arte, con `itemTier`), `tag` con `tagTone` (color de la etiqueta) y `color` (color del borde al seleccionarla). `disabled` deja la tarjeta no seleccionable y `disabledReason` muestra el motivo debajo de la descripción.

## Arte propio y columnas

`GenericOptionCard.art` recibe un `TemplateRef` que se dibuja dentro del recuadro del arte (44px, 32px en `compact`), con el color de la tarjeta (`currentColor`) y `aria-hidden="true"`: es decorativo, el nombre de la opción sigue siendo su `title`. Tiene prioridad sobre `item` e `icon`. Un `<svg>` dentro del template se dibuja al tamaño del ícono (24px, 20px en `compact`), con el mismo margen interno que `icon`.

`columns` pide N columnas en una fila (también en `compact`). Si el contenedor es angosto (pistas de menos de 120px) la grilla baja de columnas hasta una sola. Debe ser un entero >= 1; valores no numéricos o menores a 1 se ignoran en silencio y conservan el diseño por defecto. Sin `columns` el diseño no cambia.

```html
<ng-template #hard
  ><svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">…</svg></ng-template
>
<generic-option-cards
  name="level"
  label="Plantilla"
  density="compact"
  [columns]="3"
  [(value)]="level"
  [options]="[{ value: 'hard', title: 'Difícil', art: hard }]"
/>
```

## Densidad compacta

`density="compact"` apila las opciones en una sola columna de filas horizontales (arte de 32px, menos padding, título y descripción a la derecha del ícono, etiqueta al final) para que entren cuatro opciones con descripción en un drawer sin scroll vertical. La semántica no cambia: sigue siendo un grupo de radios con foco visible, navegación con flechas y descripciones vinculadas con `aria-describedby`; cada fila mide al menos 44px de alto. El valor por defecto (`comfortable`) no cambia el diseño actual.

## Información por opción

Con `infoLabel` (texto ya traducido por quien consume el componente) cada opción que tenga `description` muestra un botón "i" que abre un popover (`generic-popover`) con esa descripción, en lugar de mostrarla dentro de la tarjeta; sirve junto con `density="compact"` para ahorrar alto. El botón se nombra `"<infoLabel>: <título de la opción>"`, es un hermano del radio (no está dentro del `<label>`, así que no cambia el nombre accesible del radio ni lo selecciona al hacer clic) y se opera con clic, Enter o Espacio. Escape cierra el popover y devuelve el foco al botón. La descripción sigue vinculada al radio con `aria-describedby` (queda oculta visualmente pero disponible para lectores de pantalla). Sin `infoLabel` el comportamiento no cambia.

## Opciones deshabilitadas

Una opción con `disabled` **sigue dentro del grupo de radios** con `aria-disabled="true"` (ya no usa el atributo nativo `disabled`): los lectores de pantalla la anuncian como no disponible, las flechas (↑ ↓ ← →, con vuelta al inicio/fin) la saltean, y no se puede seleccionar con clic ni con teclado. `disabledReason` se vincula con `aria-describedby`. El tab stop (`tabindex="0"`) es la opción marcada o, si no hay, la primera habilitada; si todas están deshabilitadas, el grupo no recibe foco.

Cambio de comportamiento: antes la opción usaba `disabled` nativo, por lo que salía del orden de tabulación y del grupo accesible.

## Uso

```html
<generic-option-cards
  name="challenge-type"
  label="Tipo de desafío"
  [(value)]="type"
  [options]="[
    { value: 'practice', title: 'Desafío práctico', description: 'Código corregido con pruebas automáticas.', icon: 'scroll' },
    { value: 'quiz', title: 'Cuestionario teórico', description: 'Preguntas con puntaje.', icon: 'quiz' },
    { value: 'llm', title: 'Con LLM', description: 'Corrección asistida.', icon: 'scroll', disabled: true, disabledReason: 'No disponible' }
  ]"
/>
```
