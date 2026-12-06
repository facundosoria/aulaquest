# generic-step-viewer

Visor casi de pantalla completa para las capturas de una guía de ayuda. Usa el tamaño `xl` del modal y muestra la imagen en grande con los anillos de la zona destacada; permite pasar de paso con anterior/siguiente o con las flechas del teclado. Está construido sobre [`generic-modal`](../modal/modal.md), así que atrapa el foco, cierra con Escape y lo devuelve al elemento que lo abrió.

## Cuándo usarlo

- Ampliar la captura de un paso de [`generic-steps-carousel`](steps-carousel.md) sin salir de la ayuda.
- Mostrar una sola captura con sus zonas destacadas desde otro contenedor.

## Alternativas

- [`generic-modal`](../modal/modal.md): un diálogo con contenido propio, sin capturas ni pasos.
- [`generic-drawer`](../drawer/drawer.md): contenido largo o edición lateral.
- [`generic-course-modal`](../course-modal/course-modal.md): la ficha de un curso.

## API

| Nombre                  | Tipo                                           | Default                           |
| ----------------------- | ---------------------------------------------- | --------------------------------- |
| `steps`                 | `GenericHelpStep[]`                            | `[]`                              |
| `startIndex`            | `number` (model)                               | `0`                               |
| `open`                  | `boolean` (model)                              | `false`                           |
| `title`                 | `string`                                       | `'Vista de la captura'`           |
| `previousLabel`         | `string`                                       | `'Anterior'`                      |
| `nextLabel`             | `string`                                       | `'Siguiente'`                     |
| `closeLabel`            | `string`                                       | `'Cerrar'`                        |
| `progressLabel`         | `string`                                       | `'Paso {current} de {total}'`     |
| `emptyLabel`            | `string`                                       | `'No hay capturas para mostrar.'` |
| `imageUnavailableLabel` | `string`                                       | `'Captura no disponible'`         |
| `imageTemplate`         | `TemplateRef<GenericHelpImageContext> \| null` | `null`                            |

Salida:

| Nombre   | Tipo   | Cuándo emite          |
| -------- | ------ | --------------------- |
| `closed` | `void` | El diálogo se cierra. |

`startIndex` se limita al rango de `steps`. El pie usa `[footer]` del modal y anterior/siguiente se deshabilitan en los extremos. Un paso sin imagen muestra su texto una sola vez, en lugar de la captura. `progressLabel` es una plantilla: `{current}` y `{total}` se reemplazan por el paso actual y la cantidad de pasos. `closeLabel` es el nombre accesible del botón de cierre del modal.

Estados: **carga** no aplica (las capturas ya vienen en `steps`); **error** es una imagen que no carga, y en ese caso se ocultan sus anillos destacados sin romper la navegación.

## Accesibilidad

- El diálogo se nombra con `title` y sigue el patrón Dialog (Modal) de ARIA APG: foco atrapado, Escape y backdrop si el modal es descartable.
- Al cerrarse, el foco vuelve a la captura que abrió el visor.
- `←` y `→` cambian de paso mientras el visor está abierto, aunque el foco esté en el panel o en los botones del pie. Solo se escuchan dentro del diálogo de este visor: dos visores abiertos no se mueven a la vez, y las flechas de un `input`, `textarea`, `select`, `contenteditable` o de un evento ya manejado no se consumen.
- El progreso se anuncia en una región `role="status"` con `aria-live="polite"` y el texto de `progressLabel`.
- Si el botón siguiente o anterior queda deshabilitado al llegar a un extremo, el foco pasa al otro botón.
- Los anillos son decorativos y no reciben foco.
- Las imágenes no se pueden arrastrar, así el gesto de swipe no se cancela por el arrastre nativo del navegador.
- `prefers-reduced-motion: reduce` desactiva la animación de entrada del modal.

## Uso

```html
<generic-step-viewer
  [steps]="steps"
  [(open)]="viewerOpen"
  [(startIndex)]="viewerIndex"
  (closed)="onViewerClosed()"
/>
```

```ts
readonly viewerOpen = signal(false);
readonly viewerIndex = signal(0);
```
