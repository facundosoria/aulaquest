# generic-widget-picker

Contenido del drawer «Agregar widgets» del home de alumnos: los tipos de widget que todavía se pueden agregar. Cada uno es una fila que se abre para elegir el tamaño (Mini, Medio o Grande), ver una vista previa y agregarlo. Se abre una fila a la vez.

No dibuja el drawer: se monta adentro de `generic-drawer`, así la app decide dónde se abre. Tampoco sabe qué widget ni qué datos mostrar en la vista previa: la app pasa un `ng-template` que recibe la opción y el tamaño. Sin plantilla, la fila no tiene vista previa. La vista previa es una imagen del widget: está oculta para lectores de pantalla y no se puede usar.

## Cuándo usarlo

- Dentro de un `generic-drawer`, para agregar widgets a la grilla `generic-widget-grid`.

## Alternativas

- [`generic-widget-grid`](../widget-grid/widget-grid.md): donde se acomodan los widgets ya agregados.

## API

| Input     | Tipo                                             | Default | Descripción                                                  |
| --------- | ------------------------------------------------ | ------- | ------------------------------------------------------------ |
| `options` | `GenericWidgetPickerOption[]`                    | `[]`    | Tipos de widget que se pueden agregar.                       |
| `preview` | `TemplateRef<GenericWidgetPickerPreviewContext>` | `null`  | Plantilla de la vista previa (recibe la opción y el tamaño). |
| `labels`  | `Partial<GenericWidgetPickerLabels>`             | `{}`    | Textos (tamaños, botón, vacío).                              |

`GenericWidgetPickerOption`: `id`, `title`, `description?` y `sizes?` (los tamaños que admite; los tres por defecto).

| Output | Tipo                           | Descripción                                      |
| ------ | ------------------------------ | ------------------------------------------------ |
| `add`  | `GenericWidgetPickerSelection` | Se pulsó «Agregar»: `{ id, size }` de la opción. |

## Teclado y accesibilidad

- Cada fila es un botón con `aria-expanded` y `aria-controls`.
- El selector de tamaño es un grupo con nombre propio por fila.
- El botón «Agregar» dice qué agrega y en qué tamaño.

## Uso

```html
<generic-drawer [(open)]="pickerOpen" title="Agregar widgets">
  <generic-widget-picker [options]="available()" [preview]="preview" (add)="addWidget($event)" />
</generic-drawer>

<ng-template #preview let-option let-size="size">
  <!-- el widget de «option.id» en «size», con datos de ejemplo -->
</ng-template>
```
