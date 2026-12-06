# generic-drawer

Panel lateral deslizable (slide-in) anclado a un borde de la pantalla. Sigue el mismo patrón de `generic-modal` (foco atrapado adentro mientras está abierto y devuelto al cerrar) pero agrega la variante de lado (`side`) que lo distingue de un modal centrado.

## Cuándo usarlo

- Contenido largo o una edición lateral que no entra en [`generic-edit-view`](../edit-view/edit-view.md).
- Un panel ancho (`xl`) para ver el detalle de un registro sin salir del listado.

Por defecto bloquea la pantalla con un backdrop, igual que un modal. Si el formulario o la página de fondo tienen que seguir visibles y operables (por ejemplo, revisar un JSON importado mientras se ve el formulario que cambia), usá `[modal]="false"`.

## Alternativas

- [`generic-edit-view`](../edit-view/edit-view.md): editar un registro de una lista en lugar de la lista.
- [`generic-modal`](../modal/modal.md): una confirmación o una tarea corta y bloqueante.
- [`generic-table`](../table/table.md) con fila expandible: ver el detalle sin bloquear.

## API

| Nombre           | Tipo                                                                                                 | Default    |
| ---------------- | ---------------------------------------------------------------------------------------------------- | ---------- |
| `open`           | `boolean` (model)                                                                                    | `false`    |
| `modal`          | `boolean`                                                                                            | `true`     |
| `push`           | `boolean` (solo con `modal` en `false`)                                                              | `false`    |
| `dismissable`    | `boolean`                                                                                            | `true`     |
| `side`           | `'left' \| 'right' \| 'top' \| 'bottom'`                                                             | `'right'`  |
| `size`           | `sm \| md \| lg \| xl`                                                                               | `'md'`     |
| `width`          | `'sm' \| 'md' \| 'lg' \| 'xl' \| string` (ancho CSS o preset para `left`/`right`, acotado a `100vw`) | `''`       |
| `title`          | `string`                                                                                             | `''`       |
| `subtitle`       | `string`                                                                                             | `''`       |
| `closeLabel`     | `string`                                                                                             | `'Cerrar'` |
| `ariaLabel`      | `string`                                                                                             | `''`       |
| `confirmClose`   | `boolean`                                                                                            | `false`    |
| `beforeClose`    | `(() => boolean \| Promise<boolean>) \| null`                                                        | `null`     |
| `closeRequested` | output `void` (cada intento de cierre: X, Esc o backdrop, antes de cerrar)                           | —          |
| `closed`         | output `void` (solo si el drawer se cerró solo por X, Esc o backdrop; `open.set(false)` no lo emite) | —          |

## Personalizar con variables CSS

Las partes del drawer se pueden ajustar desde afuera con custom properties. Se definen en el propio
`<generic-drawer>` (o en un ancestro) y heredan hasta el panel, aunque cuelgue de la capa superior.
Sin ninguna, el drawer se ve como siempre: cada valor por defecto es el aspecto actual.

| Variable                            | Qué cambia                                                    | Por defecto                           |
| ----------------------------------- | ------------------------------------------------------------- | ------------------------------------- |
| `--tpi-drawer-body-padding`         | Relleno del cuerpo                                            | `20px 22px`                           |
| `--tpi-drawer-body-gap`             | Espacio entre los hijos del cuerpo                            | `18px`                                |
| `--tpi-drawer-backdrop`             | Fondo oscurecido (con `modal`)                                | `var(--tpi-overlay)`                  |
| `--tpi-drawer-backdrop-filter`      | Filtro del fondo; `none` quita el desenfoque                  | `blur(3px)`                           |
| `--tpi-drawer-shadow`               | Sombra del panel                                              | `none` (con `modal`), `--shadow-card` |
| `--tpi-drawer-foot-min-height`      | Alto mínimo del pie; si el contenido es más alto, crece       | `auto`                                |
| `--tpi-drawer-foot-align`           | Alineación vertical del contenido del pie                     | `normal`                              |
| `--tpi-drawer-title-line-height`    | Interlineado del título                                       | `inherit`                             |
| `--tpi-drawer-subtitle-color`       | Color del subtítulo (necesita 4.5:1 de contraste, WCAG 1.4.3) | `var(--text-muted)`                   |
| `--tpi-drawer-subtitle-line-height` | Interlineado del subtítulo                                    | `inherit`                             |

```html
<generic-drawer
  [(open)]="open"
  title="Movimientos de ítems"
  style="--tpi-drawer-body-padding: 8px 20px 20px; --tpi-drawer-foot-min-height: 4.125rem"
>
  ...
</generic-drawer>
```

Si la app tiene una política CSP estricta (`style-src` sin `'unsafe-inline'`), el atributo `style` se
descarta y las variables no hacen nada. En ese caso definilas en una clase:

```css
.ledger-drawer {
  --tpi-drawer-body-padding: 8px 20px 20px;
  --tpi-drawer-foot-min-height: 4.125rem;
}
```

```html
<generic-drawer class="ledger-drawer" [(open)]="open" title="Movimientos de ítems"
  >...</generic-drawer
>
```

Ojo con el prefijo: las variables de esta tabla las lee el drawer y las define quien lo usa. Las
`--tpi-drawer-inset-*` de «Panel no modal» son al revés: las escribe el drawer en el elemento raíz y
no hay que definirlas.

Con `--tpi-drawer-backdrop` transparente un drawer modal sigue bloqueando la página (foco atrapado, sin
clics) pero parece interactivo: mantené el fondo visible o usá `[modal]="false"`.

El foco, Escape y el cierre no cambian. Con `--tpi-drawer-foot-min-height` el pie solo reserva un
alto mínimo: si su contenido es más alto, el pie crece y no lo recorta.

## Comportamiento

- `dismissable` controla tanto el cierre con la tecla Escape como el click en el backdrop, igual que `generic-modal`.
- `side` define desde qué borde entra el panel: `left`/`right` animan con `translateX`, `top`/`bottom` con `translateY`. El backdrop hace fade con `opacity`.
- `size` controla el ancho del panel en `left`/`right`: `sm` = 380px, `md` = 520px, `lg` = 720px y `xl` = 1080px; en pantallas más angostas ocupa el ancho completo. Usá `lg` para formularios y `xl` para el panel ancho de "ver detalle". En `top`/`bottom` el panel ocupa todo el ancho y hasta el 80% del alto.
- `width` permite ajustar el ancho de los paneles `left`/`right` con un token (`sm`, `md`, `lg`, `xl`) o cualquier expresión CSS (por ejemplo `min(40vw, 720px)` o `40vw`), o mediante la custom property `--drawer-width`, siempre acotado a `100vw` para pantallas chicas o zoom al 200%.
- El contenido del cuerpo se proyecta vía `<ng-content />`.
- Con `title` y/o `subtitle` se renderiza un encabezado (`.tpi-drawer-head`) con el botón de cierre dentro; sin ellos, el botón de cierre flota arriba a la derecha como antes.
- El slot `[footer]` se proyecta en `.tpi-drawer-foot` (acciones alineadas a la derecha); si no hay contenido, el pie no se renderiza.

## Panel no modal

Con `[modal]="false"` el drawer es un panel lateral que convive con la página:

- Sin backdrop, sin `aria-modal` (queda `role="dialog"` con su nombre) y sin trampa de foco. La página sigue en el orden de Tab, no se oculta a los lectores de pantalla, hace scroll y recibe clics; hacer clic fuera no cierra el panel.
- Escape y el botón de cierre siguen cerrándolo (y `closeRequested`, `confirmClose` y `beforeClose` funcionan igual). Si otro control de la página ya atendió Escape (`preventDefault`), el drawer no se cierra.
- Al abrir, el foco pasa al panel (al control con `autofocus` o al panel); al cerrar vuelve al elemento que lo abrió, salvo que el usuario ya lo haya movido a otro lado.
- El panel no debe tapar el elemento enfocado: con `push` el drawer publica su tamaño como `--tpi-drawer-inset-left|right|top|bottom` en el elemento raíz del documento mientras está abierto, y la página reserva el lugar:

```css
.page {
  padding-right: var(--tpi-drawer-inset-right, 0);
}
```

```html
<generic-drawer [(open)]="importOpen" [modal]="false" [push]="true" title="Importar / exportar">
  ...
</generic-drawer>
```

- Si varios drawers no modales con `push` coinciden abiertos en el mismo borde, el inset publicado adopta el tamaño del panel más grande (el espacio máximo requerido) y solo se retira cuando todos los paneles de ese lado se cierran.
- La animación de entrada se desactiva con `prefers-reduced-motion: reduce` (también en la versión modal).

## Cierre cancelable

Por defecto nada cambia: X, Escape y backdrop ponen `open` en `false` y emiten `closed`. Además, cada intento emite antes `closeRequested`. Hay dos formas de vetar el cierre:

- `confirmClose`: el drawer solo emite `closeRequested` y deja `open` intacto; el host decide y hace `open.set(false)` cuando corresponda (por ejemplo tras confirmar con `generic-confirm-modal`). En este modo `closed` no se emite. Tiene prioridad sobre `beforeClose`.
- `beforeClose`: función que devuelve `boolean` o `Promise<boolean>`; el drawer cierra (y emite `closed`) solo si da `true`. Cada intento de cierre invalida a los anteriores: si llega tarde la respuesta de un intento viejo (o el drawer se cerró o reabrió mientras tanto), se descarta. Un nuevo intento reemplaza a una promesa pendiente, así que una promesa que nunca se resuelve no bloquea el cierre para siempre (pero cada intento vuelve a ejecutar la guarda y a emitir `closeRequested`).

```html
<generic-drawer [(open)]="open" [confirmClose]="true" (closeRequested)="onCloseRequested()"
  >...</generic-drawer
>
<generic-confirm-modal
  [(open)]="discardOpen"
  title="¿Descartar los cambios?"
  destructive
  (confirmed)="open.set(false)"
/>
```

```ts
onCloseRequested(): void {
  if (this.dirty()) this.discardOpen.set(true);
  else this.open.set(false);
}
```

## Accesibilidad

Con `modal` en `false` ver «Panel no modal». El foco se maneja igual que en `generic-modal` (ver su sección de accesibilidad): entra al abrir (al control con
`autofocus` o al panel), Tab y Shift+Tab ciclan adentro y al cerrar vuelve al elemento que lo tenía.

Mientras hay otro diálogo `aria-modal` visible apilado encima del drawer (posterior en el orden del DOM, por ejemplo un `generic-confirm-modal` de descarte), Escape lo atiende solo ese diálogo y el drawer lo ignora. Los modales ocultos o anteriores en el DOM no cuentan, así que dos drawers apilados cierran de a uno (el de arriba primero). El foco queda atrapado en el modal; al cancelar vuelve adentro del drawer (el backdrop no le roba el foco) y al confirmar vuelve al disparador original.

Si se pasa `title`, se usa también como `aria-label` del diálogo. Si no se usa `title`, el `role="dialog"` no tiene nombre accesible por defecto. Para que los lectores de pantalla anuncien el drawer correctamente, quien lo consuma debe proveer `aria-labelledby` apuntando a un encabezado propio dentro del contenido proyectado, o `aria-label` directamente sobre el host `<generic-drawer>`:

```html
<generic-drawer aria-label="Filtros">
  <h2>Filtros</h2>
  ...
</generic-drawer>
```

```html
<generic-drawer aria-labelledby="drawer-titulo">
  <h2 id="drawer-titulo">Filtros</h2>
  ...
</generic-drawer>
```

## Uso

```html
<generic-drawer
  [(open)]="isDrawerOpen"
  title="Filtros"
  subtitle="Refiná el listado."
  (closed)="onDrawerClosed()"
>
  <p>Contenido del panel lateral.</p>
  <div footer>
    <generic-button (click)="isDrawerOpen.set(false)">Aplicar</generic-button>
  </div>
</generic-drawer>
```

```ts
readonly isDrawerOpen = signal(false);

onDrawerClosed(): void {
  console.log('drawer closed');
}
```

Sin `title`, pasá `ariaLabel` para que el diálogo tenga nombre accesible. Mientras está abierto, la página de fondo no hace scroll.
