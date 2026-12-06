# generic-widget-grid

Grilla que acomoda los widgets del home de alumnos: cuatro columnas, donde un widget `mini` ocupa una, uno `medium` ocupa dos y uno `large` ocupa toda la fila. Se proyectan los widgets adentro y cada uno define su espacio según su `size`.

Cuando el ancho de la grilla (no el de la pantalla) baja de 45 rem, pasa a una sola columna y todos los widgets ocupan la fila completa. Por eso funciona igual dentro de un panel angosto.

Con `empty` muestra una caja con borde punteado, «Hacé clic acá para agregar widgets», que es un botón: `addRequested` es el momento de abrir el selector de widgets.

Con `reorderable`, cada widget se arrastra desde cualquier parte de su encabezado. Al pasar el mouse por el encabezado aparece un ícono de agarre a la derecha, sin tapar el botón ni el menú ⋮ (en pantallas táctiles queda siempre visible). La grilla no reordena nada por su cuenta: `reordered` informa el movimiento (`previousIndex` y `currentIndex`) y la app reordena su lista; si no lo hace, el widget vuelve a su lugar. Está apagado por defecto.

En pantallas táctiles el arrastre empieza tras mantener presionado el encabezado un instante, para no impedir el scroll de la página. Los hijos de la grilla que no tengan encabezado de widget no se arrastran; `reordered` informa igual sus posiciones reales dentro de la grilla.

Por ahora el arrastre no tiene alternativa por teclado ni para lectores de pantalla. Si en tu pantalla reordenar es importante, ofrecé otra forma de hacerlo.

## Cuándo usarlo

- En «Mi resumen», el área de widgets del home de alumnos.

## Alternativas

- [`generic-widget-picker`](../widget-picker/widget-picker.md): el selector que se abre desde la caja vacía.

## API

| Input         | Tipo                               | Default | Descripción                                        |
| ------------- | ---------------------------------- | ------- | -------------------------------------------------- |
| `empty`       | `boolean`                          | `false` | Muestra la caja punteada en lugar de los widgets.  |
| `reorderable` | `boolean`                          | `false` | Permite arrastrar los widgets por su encabezado.   |
| `labels`      | `Partial<GenericWidgetGridLabels>` | `{}`    | Textos (nombre del grupo, texto de la caja vacía). |

| Output         | Tipo                       | Descripción                                                             |
| -------------- | -------------------------- | ----------------------------------------------------------------------- |
| `addRequested` | `void`                     | Se activó la caja vacía.                                                |
| `reordered`    | `GenericWidgetGridReorder` | Se soltó un widget en otra posición: `{ previousIndex, currentIndex }`. |

## Uso

```html
<generic-widget-grid [empty]="widgets().length === 0" (addRequested)="pickerOpen.set(true)">
  <generic-graded-work-widget size="medium" [items]="grades()" />
  <generic-attendance-widget size="mini" [items]="attendance()" />
</generic-widget-grid>
```

Con arrastre, la app aplica el movimiento a su lista:

```html
<generic-widget-grid reorderable (reordered)="move($event)">
  @for (w of widgets(); track w.id) { … }
</generic-widget-grid>
```

```ts
move({ previousIndex, currentIndex }: GenericWidgetGridReorder) {
  this.widgets.update(list => {
    const next = [...list];
    next.splice(currentIndex, 0, ...next.splice(previousIndex, 1));
    return next;
  });
}
```
