# generic-steps-carousel

Tarjeta de ayuda paso a paso: una captura por paso, un anillo sobre la zona destacada, progreso, anterior/siguiente, teclado y swipe, y un panel final de cierre. La captura se abre en grande con [`generic-step-viewer`](step-viewer.md).

## Cuándo usarlo

- Explicar una tarea dentro del chat de ayuda o del Centro de Ayuda, mostrando dónde tocar en cada pantalla.

## Alternativas

- [`generic-stepper`](../stepper/stepper.md): marcar en qué paso de un flujo está el usuario, sin contenido por paso.
- [`generic-carousel`](../carousel/carousel.md): elegir un valor entre varios, no recorrer una guía.
- [`generic-callout`](../callout/callout.md): una nota fija, sin pasos ni capturas.

## API

| Nombre                  | Tipo                                           | Default                        |
| ----------------------- | ---------------------------------------------- | ------------------------------ |
| `guide`                 | `GenericHelpGuide` (requerido)                 | —                              |
| `showHelpCenterLink`    | `boolean`                                      | `false`                        |
| `closeLabel`            | `string`                                       | `'Cerrar'`                     |
| `previousLabel`         | `string`                                       | `'Anterior'`                   |
| `nextLabel`             | `string`                                       | `'Siguiente'`                  |
| `doneLabel`             | `string`                                       | `'Listo'`                      |
| `restartLabel`          | `string`                                       | `'Reiniciar'`                  |
| `openScreenLabel`       | `string`                                       | `'Ver pantalla'`               |
| `viewInHelpCenterLabel` | `string`                                       | `'Ver en el Centro de Ayuda'`  |
| `viewerLabel`           | `string`                                       | `'Ampliar captura'`            |
| `doneTitle`             | `string`                                       | `'¡Guía completada!'`          |
| `emptyLabel`            | `string`                                       | `'No hay pasos para mostrar.'` |
| `imageUnavailableLabel` | `string`                                       | `'Captura no disponible'`      |
| `imageTemplate`         | `TemplateRef<GenericHelpImageContext> \| null` | `null`                         |
| `progressLabel`         | `string`                                       | `'Paso {current} de {total}'`  |
| `breadcrumbsLabel`      | `string`                                       | `'Ruta de la guía'`            |

Salidas:

| Nombre               | Tipo                              | Cuándo emite                                                      |
| -------------------- | --------------------------------- | ----------------------------------------------------------------- |
| `suggestionSelected` | `string`                          | Se elige una sugerencia: emite el texto (`message` si es objeto). |
| `suggestionPicked`   | `string \| GenericHelpSuggestion` | Se elige una sugerencia: emite el valor tal como se pasó.         |
| `openScreen`         | `string`                          | Se pide abrir `guide.screen` (si está definido).                  |
| `viewInHelpCenter`   | `void`                            | Se pide abrir el Centro de Ayuda.                                 |

`GenericHelpGuide` es `{ title: string; purpose?: string; breadcrumbs?: string[]; locationSteps?: GenericHelpStep[]; steps: GenericHelpStep[]; note?: string; suggestions?: (string | GenericHelpSuggestion)[]; screen?: string }`. `GenericHelpStep` es `{ text: string; bold?: string; segments?: GenericHelpStepSegment[]; details?: string[]; image?: GenericHelpStepImage }`; `GenericHelpStepImage` es `{ src?: string; alt: string; id?: string; status?: 'loading' | 'ready' | 'error' | 'unavailable'; highlights?: GenericHelpHighlight[] }`; cada `GenericHelpHighlight` es `{ x, y, width, height }` en porcentaje (0–100) de la imagen. El texto del paso acepta formato inline `**negrita**` y `details` se muestra como lista.

Se puede renderizar una captura personalizada pasando un `<ng-template let-image let-step="step">` por `imageTemplate`, conservando los anillos de destacados (`highlights`). `GenericHelpSuggestion` es `{ label: string; message: string }`, mostrando la etiqueta y emitiendo el objeto seleccionado.

Los `locationSteps` se muestran antes que los `steps` y comparten el mismo contador. El botón para abrir la pantalla solo aparece con `screen`; el del Centro de Ayuda, con `showHelpCenterLink`, que acepta el atributo vacío (`showHelpCenterLink`, sin binding). `progressLabel` es una plantilla: `{current}` se reemplaza por el paso actual y `{total}` por la cantidad de pasos.

`previousLabel`, `nextLabel`, `closeLabel` y `progressLabel` se reenvían al visor integrado, así una guía traducida conserva sus textos al ampliar la captura. Si `guide` cambia con el visor abierto, el visor se cierra, vuelve al primer paso y el foco pasa a la captura del paso nuevo o a la tarjeta cuando ese paso no tiene imagen.

## Cómo se recorre

- **Botones** anterior y siguiente. En el último paso, siguiente pasa a ser «Listo» y muestra el panel final con las sugerencias y «Reiniciar».
- **Teclado**: con la tarjeta enfocada, `←` y `→` cambian de paso.
- **Swipe** horizontal de unos 40 px sobre la tarjeta. Un gesto que empieza sobre un botón no cuenta como swipe: el botón recibe un clic normal y no se avanza dos veces. La supresión del clic residual vale solo para el clic de puntero que cierra un swipe sobre la captura; la activación por teclado (Enter o Space) de la captura siempre abre el visor.
- **Enter o clic** sobre la captura abre el visor en grande.

## Estados

- **Vacío**: una guía sin pasos muestra un mensaje corto y ninguna navegación.
- **Final**: panel de cierre con sugerencias; «Reiniciar» vuelve al primer paso. El foco pasa al título del panel, así el cambio se anuncia y la acción siguiente queda a mano.
- **Deshabilitado**: anterior se deshabilita en el primer paso. Si tenía el foco, el foco vuelve a la tarjeta.
- **Carga**: no aplica: la guía es un dato estático y no tiene estado de carga.
- **Error**: si una captura no carga (`error` de la imagen), se ocultan sus anillos destacados; el resto de la guía sigue funcionando. Los anillos son decorativos, así que no se pierde información esencial.

## Accesibilidad

- El progreso se anuncia una sola vez, en una región `aria-live="polite"` con el texto de `progressLabel`. La barra de progreso queda `aria-hidden` para no duplicar el anuncio.
- La captura es un botón cuyo nombre accesible une `viewerLabel` y el `alt` de la imagen (por ejemplo "Ampliar captura: Menú lateral"), y conserva el foco visible del kit. Mide al menos 24 × 24 px aunque la imagen sea muy panorámica o no cargue.
- La imagen y sus anillos viven en un contenedor propio posicionado: el área mínima del botón no desplaza las zonas destacadas.
- El visor atrapa el foco. Al cerrarse, el foco vuelve a la captura del paso resultante; si ese paso no tiene imagen, vuelve a la tarjeta.
- Los botones y las sugerencias respetan el mínimo de 24 px del kit.
- Al terminar la guía, el foco va al título del panel final; al reiniciar, vuelve a la tarjeta.
- Si una flecha cambia de paso mientras el foco está en la captura, el foco pasa a la captura del paso nuevo o a la tarjeta cuando ese paso no tiene imagen; así la navegación con flechas no se corta. Si el foco está en un botón que sigue visible, no se mueve.
- Con `prefers-reduced-motion: reduce` no hay transición ni escala al presionar la captura.

## Uso

```html
<generic-steps-carousel
  [guide]="guide"
  showHelpCenterLink
  (suggestionSelected)="search($event)"
  (openScreen)="goTo($event)"
  (viewInHelpCenter)="openHelpCenter()"
/>
```

```ts
readonly guide: GenericHelpGuide = {
  title: 'Publicar una oferta',
  purpose: 'Vendé un ítem en la tienda.',
  breadcrumbs: ['Tienda', 'Ofertas'],
  locationSteps: [{ text: 'Abrí la tienda', bold: 'Tienda' }],
  steps: [
    {
      text: 'Completá el formulario',
      image: {
        src: 'form.png',
        alt: 'Formulario de la oferta',
        highlights: [{ x: 10, y: 20, width: 30, height: 40 }],
      },
    },
    { text: 'Publicá la oferta', bold: 'Publicar' },
  ],
  suggestions: ['¿Cómo edito una oferta?', '¿Cómo la pauso?'],
  screen: 'store',
};
```
