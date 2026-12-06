# generic-popover

Superficie interactiva flotante, anclada a un trigger y renderizada con Angular CDK Overlay. Acepta contenido proyectado y cambia de posición automáticamente cuando no entra en el viewport.

Usalo para perfiles breves, detalles enriquecidos y acciones compactas. Para ayuda textual corta usá `generic-tooltip`; para una lista de acciones usá `generic-dropdown`; para tareas que bloquean el resto de la interfaz usá `generic-modal`.

## Cuándo usarlo

- Contenido interactivo flotante junto a un botón.

## Alternativas

- [`generic-tooltip`](../tooltip/tooltip.md): solo texto al pasar el mouse.
- [`generic-dropdown`](../dropdown/dropdown.md): un menú de acciones.

## API

| Nombre                | Tipo                                     | Default            |
| --------------------- | ---------------------------------------- | ------------------ |
| `triggerLabel`        | `string`                                 | requerido          |
| `panelLabel`          | `string`                                 | usa `triggerLabel` |
| `placement`           | `'top' \| 'right' \| 'bottom' \| 'left'` | `'bottom'`         |
| `alignment`           | `'start' \| 'center' \| 'end'`           | `'start'`          |
| `gap`                 | `number`                                 | `8`                |
| `width`               | `number`                                 | `340`              |
| `viewportMargin`      | `number`                                 | `12`               |
| `closeOnOutsideClick` | `boolean`                                | `true`             |
| `closeOnFocusOut`     | `boolean`                                | `true`             |
| `disabled`            | `boolean`                                | `false`            |
| `animateClose`        | `boolean`                                | `false`            |
| `panelClass`          | `string \| string[]`                     | `''`               |
| `triggerAppearance`   | `'none' \| 'ghost-icon'`                 | `'none'`           |
| `open`                | `model<boolean>`                         | `false`            |
| `opened`              | `output<void>`                           | —                  |
| `closed`              | `output<void>`                           | —                  |
| `panelElement`        | `Signal<HTMLElement \| undefined>`       | —                  |

`panelElement` es el panel renderizado (el `role="dialog"`), o `undefined` mientras está cerrado.
Usalo en vez de buscar el panel con `closest('[role="dialog"]')`.

## Estilar el panel desde afuera

El panel cuelga de `<body>` (el contenedor de overlays), fuera de cualquier componente, así que una
regla de la pantalla no lo alcanza. `panelClass` le agrega una clase propia, y con ella solo ese
popover cambia, sin tocar los demás de la app. Además el panel lee estas variables, que se definen en
esa clase:

| Variable               | Qué cambia               | Por defecto          |
| ---------------------- | ------------------------ | -------------------- |
| `--tpi-menu-surface`   | Color de fondo del panel | `var(--bg-surface)`  |
| `--tpi-popover-shadow` | Sombra del panel         | `var(--shadow-card)` |

`--tpi-menu-surface` es la variable del fondo del panel del popover (por ejemplo, blanco en claro).
La lee también el menú de [`generic-select`](../select/select.md) con `variant="listbox"`, así que
una sola variable alinea el fondo de los dos. Los demás menús flotantes no la leen todavía. El color
del texto del panel cambia con el tema, así que la superficie también tiene que cambiar: con un
blanco fijo, en tema oscuro el texto casi no se lee.

**La clase se define en una hoja de estilos global** (por ejemplo, `styles.css`) o en un componente
con `ViewEncapsulation.None`. En el `.css` de un componente con el encapsulado por defecto, Angular
le agrega a la regla un atributo del componente que el panel no tiene (lo crea la plantilla del
popover), así que la regla no aplica y no hay ningún error.

```css
.mochila-panel {
  --tpi-menu-surface: #fff;
  --tpi-popover-shadow: 0 8px 24px color-mix(in srgb, black 16%, transparent);
}

:root[data-theme='dark'] .mochila-panel {
  --tpi-menu-surface: var(--bg-app);
}
```

```html
<generic-popover triggerLabel="Opciones" panelClass="mochila-panel">...</generic-popover>
```

## Cierre animado

Con `animateClose` el panel se desvanece (200 ms) antes de desmontarse, cerrando con `Escape`, click
exterior, click en el trigger, `Tab`, `open` en `false` o `disabled`. El cierre por scroll, cuando el
trigger sale del viewport, sigue siendo inmediato. Mientras se desvanece:

- `aria-expanded` del trigger ya es `false` y `open()` ya es `false`; `closed` se emite al terminar.
- El panel es `inert`: no retiene el foco ni recibe teclas. Si el foco estaba adentro, vuelve al
  trigger al empezar el cierre.
- Un nuevo click en el trigger cancela el cierre y deja el panel abierto.
- Con `prefers-reduced-motion: reduce` no hay animación y cierra al instante.

## Uso

```html
<generic-popover triggerLabel="Abrir perfil de Ana" placement="right" alignment="start">
  <generic-avatar popoverTrigger name="Ana Torres" />

  <article class="profile-card">
    <h2>Ana Torres</h2>
    <p>&#64;ana</p>
    <a href="/profile/public/123">Ver perfil</a>
  </article>
</generic-popover>
```

Con `triggerAppearance="ghost-icon"` el trigger usa las clases del botón fantasma de ícono del kit
(`tpi-btn tpi-btn-ghost tpi-btn-icon`) y queda resaltado mientras el panel está abierto. Pensado para
un solo `generic-icon`:

```html
<generic-popover triggerLabel="Abrir notificaciones" triggerAppearance="ghost-icon">
  <generic-icon popoverTrigger name="bell" />

  <p>No tenés notificaciones nuevas.</p>
</generic-popover>
```

El componente crea el botón del trigger. El contenido marcado con `popoverTrigger` debe ser visual y no debe incluir otro botón o enlace interactivo.

## Accesibilidad

- El trigger expone `aria-haspopup="dialog"`, `aria-expanded` y `aria-controls`.
- El panel usa `role="dialog"` no modal y recibe foco sin desplazar la página al abrirse.
- `Escape` y un nuevo click en el trigger cierran el panel. `closeOnOutsideClick` controla los clicks
  exteriores y `closeOnFocusOut` controla por separado la salida de foco.
- `Shift+Tab` desde el primer control vuelve al trigger; `Tab` desde el último continúa por el
  elemento siguiente al trigger, aunque el panel se renderice al final de `body`. Si el trigger
  recupera foco mientras el panel sigue abierto, `Tab` vuelve a entrar al primer control. Los grupos
  de radios respetan el radio marcado y los controles dentro de Shadow DOM respetan su host.
- Al cerrar con `Escape` o de forma programática mientras el foco sigue dentro, el foco vuelve al
  trigger. Un click exterior conserva el foco elegido por el usuario.
- Los overlays abiertos desde el contenido, como selects o datepickers, no cierran el popover padre.
- `disabled` bloquea el trigger y oculta el overlay sin reescribir el valor controlado de `open`.
  Como `opened` y `closed` representan el montaje real del overlay, deshabilitar un popover abierto
  emite `closed`; volver a habilitarlo con `open` todavía activo lo monta nuevamente y emite `opened`.
- El componente funciona mediante click, toque, `Enter` y `Espacio`; la apertura por hover no es necesaria para acceder al contenido.

## Integración

La aplicación consumidora debe instalar una versión de `@angular/cdk` compatible con Angular 22.
La incorporación del popover y de esta peer dependency debe incluirse en las notas del próximo
release minor del UI kit; la versión se actualiza en la rama `release/*`, no en esta feature.
