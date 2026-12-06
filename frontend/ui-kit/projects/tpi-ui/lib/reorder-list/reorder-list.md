# generic-reorder-list

Lista de reordenamiento accesible mediante arrastrar y soltar (drag-and-drop) y operación completa 100% por teclado (`Space`/`Enter` para tomar y soltar, flechas arriba/abajo para mover, `Escape` para cancelar y botones explícitos de subida/bajada). Cumple rigurosamente con WCAG 2.2 AA emitiendo anuncios audibles en tiempo real mediante regiones activas (`aria-live="assertive"`).

## Cuándo usarlo

- Reordenar secciones y módulos en cursos.
- Reordenar preguntas y criterios de rúbricas en desafíos.
- Configurar pasos de roadmaps y rutas de aprendizaje.

## API

| Input          | Tipo                                           | Default | Descripción                                                                                              |
| -------------- | ---------------------------------------------- | ------- | -------------------------------------------------------------------------------------------------------- |
| `items`        | `readonly GenericReorderItem<T>[]` (requerido) | —       | Lista de elementos a ordenar.                                                                            |
| `ariaLabel`    | `string` (requerido)                           | —       | Nombre accesible describiendo el propósito de la lista.                                                  |
| `disabled`     | `boolean`                                      | `false` | Deshabilita el reordenamiento.                                                                           |
| `labels`       | `Partial<GenericReorderListLabels>`            | `{}`    | Textos de anuncios y nombres accesibles (funciones con `label`, posición y total). Por defecto, español. |
| `showPosition` | `boolean`                                      | `true`  | Muestra el número de posición de cada elemento.                                                          |

| Output      | Tipo                      | Descripción                                                                                                                                                                                                      |
| ----------- | ------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `reordered` | `GenericReorderItem<T>[]` | Emite el nuevo arreglo cuando el orden cambia: al mover con los botones, al soltar un arrastre y al soltar con teclado. Soltar sin haber cambiado el orden no emite; no sirve como señal de "terminé de soltar". |

### Modelo `GenericReorderItem`

```typescript
export interface GenericReorderItem<T = unknown> {
  readonly id: string;
  readonly label: string;
  readonly description?: string;
  readonly data?: T;
  readonly disabled?: boolean;
}
```

## Acciones por elemento

Un `ng-template` con la directiva `genericReorderItemActions` se dibuja en cada fila, después de los botones de subir y bajar, y queda último en el orden de tabulación. Recibe el elemento (`let-item`), su índice actual (`let-index="index"`), `let-disabled="disabled"` y `let-listDisabled="listDisabled"`. `item.data` llega como `unknown`, porque la directiva no recibe el tipo de la lista.

```html
<generic-reorder-list
  [items]="forums"
  ariaLabel="Ordenar foros"
  [showPosition]="false"
  (reordered)="onReordered($event)"
>
  <ng-template genericReorderItemActions let-item let-listDisabled="listDisabled">
    <generic-dropdown
      iconOnly
      [label]="'Acciones de ' + item.label"
      [items]="menuFor(item)"
      [disabled]="listDisabled"
    />
  </ng-template>
</generic-reorder-list>
```

- Arrastrar desde estas acciones no mueve la fila.
- Con la lista deshabilitada, las acciones quedan inertes (`inert`). Eso no alcanza a un menú ya abierto en un overlay: enlazá `listDisabled` al `disabled` de `generic-dropdown` para que se cierre.
- Un elemento con `disabled` no se puede mover, pero sus acciones siguen disponibles (por ejemplo, para restaurarlo). `let-disabled` es `true` en ese caso, para que el consumidor deshabilite las que no correspondan.
- Las flechas mueven el elemento solo con el foco en el asa, así que un menú abierto conserva sus flechas. El componente no le saca el foco a una acción.
- Pasar con `Tab` del asa a otro control suelta el elemento agarrado y confirma el movimiento. Soltar sin haber cambiado el orden no emite `reordered`.
- Si el host reemplaza `items` con un orden distinto mientras hay un elemento agarrado (una actualización en segundo plano), el agarre se cancela y se anuncia como cancelado, y un arrastre con el mouse en curso se descarta. Si `items` trae el mismo orden que la lista acaba de emitir, el agarre sigue.
- Al mover una fila, el foco vuelve al mismo control: el asa, un botón de mover o la acción del host que lo tenía. Es el mismo elemento y no una posición, así que no cambia si una acción aparece o desaparece según el índice. Si ese control quedó deshabilitado (por ejemplo "bajar" en la última fila), el foco pasa al asa.
- En Firefox, la fila arrastrable puede afectar la selección de texto de un `<input>` dentro de las acciones. Conviene usar botones o menús.

## Operación por teclado

1. Foco en el asa de arrastre (`.tpi-drag-handle`).
2. `Space` o `Enter`: Activa el modo de reordenamiento (`aria-grabbed="true"`).
3. `ArrowUp` / `ArrowDown`: Mueve el elemento hacia arriba o abajo en la lista.
4. `Space` o `Enter`: Suelta el elemento en la nueva posición y confirma el cambio (emite `reordered` solo si el orden cambió).
5. `Escape`: Cancela la operación y restaura la posición inicial.

## Uso

```html
<generic-reorder-list
  [items]="sections"
  ariaLabel="Reordenar secciones del curso"
  (reordered)="onSectionsReordered($event)"
/>
```
