# generic-tooltip

Tooltip disparado por hover/foco. Envuelve el contenido proyectado y muestra un globo en el overlay del CDK, anclado al elemento host.

## Cuándo usarlo

- Ayuda corta de texto al pasar el mouse o con foco.

## Alternativas

- [`generic-popover`](../popover/popover.md): contenido interactivo.

## API

| Nombre       | Tipo                                     | Default     |
| ------------ | ---------------------------------------- | ----------- |
| `text`       | `string`                                 | `''`        |
| `position`   | `'top' \| 'bottom' \| 'left' \| 'right'` | `'top'`     |
| `disabled`   | `boolean`                                | `false`     |
| `describe`   | `boolean`                                | `true`      |
| `appearance` | `'default' \| 'surface'`                 | `'default'` |

## Posici?n y viewport (E-10)

`position` indica el lado preferido. Si no entra, se prueba el opuesto y los dos lados perpendiculares; el CDK ajusta el resultado con un margen de 8 px respecto del viewport. El globo se monta fuera del contenedor del control, por lo que no lo recortan `overflow: hidden`, un drawer o un panel fijo. Su ancho y alto m?ximos siguen el viewport din?mico y los textos largos se parten o desplazan dentro del globo.

Se reposiciona al hacer scroll y al redimensionar; si el disparador sale del viewport, se cierra. No mueve el foco ni captura clics cuando solo se abri? por teclado. Al pasar del disparador al overlay se permite cruzar la separaci?n sin cerrarlo. El contenido con `role="tooltip"` vive en el overlay: para encontrarlo desde un test se puede usar el `id` en `aria-describedby`, no un selector descendiente del host.

## Accesibilidad

- El globo tiene `role="tooltip"` con un `id` único.
- El elemento que recibe el foco adentro del tooltip suma ese `id` a su propio `aria-describedby` mientras el
  globo está visible, y lo saca al ocultarse. Solo saca ese `id`: las descripciones que ya tenía quedan.
  Si no hay nada enfocado adentro (un ícono, un `span`, o abierto solo por hover), el `id` se suma de la misma
  forma al `aria-describedby` del host `<generic-tooltip>`.
- Con `describe="false"` el globo no se suma a ningún `aria-describedby`. Sirve cuando el texto repite el
  nombre accesible del disparador (por ejemplo, el label oculto de un ícono), así no se anuncia dos veces.
- Se muestra con `mouseenter`/`focusin` y se oculta con `mouseleave`/`focusout`, así funciona con mouse y teclado.
- Cumple WCAG 2.2, criterio 1.4.13 (contenido que aparece con hover o foco):
  - **Se puede cerrar:** `Esc` oculta el globo sin mover el foco. Vuelve a aparecer cuando el mouse entra de
    nuevo o el foco llega desde afuera; moverse con Tab entre controles del mismo tooltip no lo reabre.
    - Con el foco adentro, el `Esc` llega primero a ese elemento y después al tooltip, que lo frena: así no cierra
      además el `generic-modal` o el `generic-drawer` que lo contiene. Un `Esc` que el elemento ya manejó
      (`preventDefault`) o que viene de una composición IME no cierra el tooltip.
    - Abierto solo con hover, el `Esc` lo cierra y sigue su camino: el control que tiene el foco (un select, un
      buscador, un modal) lo recibe igual.
  - **Se puede pasar el mouse por encima:** mientras un mouse está encima, el globo acepta el puntero y un
    puente invisible cubre la separación de 8px, así no se cierra al mover el mouse hacia él. Abierto por foco
    o con touch no captura el puntero, así no tapa los controles de abajo.
  - **Persistente:** queda visible mientras haya hover o foco.
- Si el consumidor también enlaza `[attr.aria-describedby]` en el elemento enfocado y ese valor cambia mientras el
  globo está visible, Angular reescribe el atributo y el `id` del tooltip se pierde hasta el próximo foco.

## Uso

```html
<generic-tooltip text="Guarda los cambios" position="bottom">
  <generic-button>Guardar</generic-button>
</generic-tooltip>
```

## Rich content

Proyectá un `<ng-template genericTooltipContent>` y se renderiza en el globo en lugar de `text` (que pasa a ser opcional). Con `appearance="surface"` el globo usa los tokens de superficie (`--bg-surface`, `--border-subtle`, `--shadow-card`) en lugar del globo inverso, para contenido como `generic-badge`. Sin `text` ni plantilla el globo no se muestra.

```html
<generic-tooltip appearance="surface">
  <ng-template genericTooltipContent>
    <generic-badge tone="success">Activa</generic-badge>
    <generic-badge tone="gold">Compartida</generic-badge>
  </ng-template>
  <generic-badge interactive ariaLabel="Más etiquetas" size="sm">…</generic-badge>
</generic-tooltip>
```

- El globo sigue siendo `role="tooltip"` y el activador enfocado lo referencia por `aria-describedby`, también con contenido proyectado. Hover y foco abren, el puntero puede entrar al globo y `Esc` lo cierra sin mover el foco (WCAG 1.4.13). Mantené el contenido no interactivo: para controles usá `generic-popover`.
- Una palabra larga sin espacios se corta dentro de los 240 px del globo (`overflow-wrap: anywhere`).
- `generic-badge` suma `interactive` y `ariaLabel`: un `<button type="button">` con la altura del badge (no la de un `generic-button` `sm`, de 32 px), sin tooltip propio, pensado para envolverse en `generic-tooltip`. Dale un nombre accesible con `ariaLabel` cuando su contenido visible no lo sea ("…"). Se ignora si hay `explanation`.
