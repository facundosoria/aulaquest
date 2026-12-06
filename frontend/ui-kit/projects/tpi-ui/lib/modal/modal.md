# generic-modal

Diálogo genérico. El cuerpo se proyecta; el área de cabecera visual va en `[hero]` (opcional, sobre el cuerpo); las acciones van en un bloque `[footer]`.

## Cuándo usarlo

- Diálogo centrado: confirmar, formulario corto, celebración de logros o paneles temáticos.

## Alternativas

- [`generic-edit-view`](../edit-view/edit-view.md): editar un registro sin bloquear la pantalla. Preferilo salvo que la tarea sea importante.
- [`generic-drawer`](../drawer/drawer.md): contenido largo o edición lateral.
- [`generic-popover`](../popover/popover.md): algo chico junto a un botón.

## API

| Nombre            | Tipo                           | Default    | Descripción                                                                                                                                                       |
| ----------------- | ------------------------------ | ---------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `open`            | `boolean` (model)              | `false`    | Estado de visibilidad (two-way binding).                                                                                                                          |
| `title`           | `string`                       | `''`       | Título principal del diálogo.                                                                                                                                     |
| `subtitle`        | `string`                       | `''`       | Subtítulo opcional debajo del título.                                                                                                                             |
| `describedByBody` | `boolean`                      | `false`    | Si el cuerpo describe al diálogo (`aria-describedby`). Activalo con textos breves; un formulario u otro contenido complejo el lector lo leería completo al abrir. |
| `tone`            | `GenericModalTone \| null`     | `null`     | Tono semántico (`'gold'`, `'danger'`, etc.) o color hex (`'#10b981'`). Ajustado a WCAG 2.2 AA (>= 4.5:1).                                                         |
| `size`            | `'sm' \| 'md' \| 'lg' \| 'xl'` | `'md'`     | Ancho del diálogo.                                                                                                                                                |
| `dismissable`     | `boolean`                      | `true`     | Si se puede cerrar con botón de cierre, Escape o clic en backdrop.                                                                                                |
| `closeLabel`      | `string`                       | `'Cerrar'` | Etiqueta accesible para el botón de cierre.                                                                                                                       |
| `ariaLabel`       | `string`                       | `''`       | Nombre accesible cuando no hay `title` visible (ej. "Filtros").                                                                                                   |
| `closed`          | output `void`                  | —          | Emite al cerrarse el diálogo.                                                                                                                                     |

## Slots de contenido

- `[hero]`: área visual destacada (imágenes, escenas 3D, biomas) ubicada entre la cabecera y el cuerpo. Si no se pasa nada, no ocupa espacio.
- Default (cuerpo): contenido principal del modal. Con `describedByBody` se vincula mediante `aria-describedby` para lectores de pantalla.
- `[footer]`: barra inferior de acciones (botones primarios y secundarios).

## Personalización y Tematizado

El modal puede tematizarse mediante el input `tone` o con CSS custom properties directas:

- `--modal-frame`: color del borde del panel, separadores de cabecera/pie y botones utilitarios.
- `--modal-surface-1`: color de fondo de la superficie y del cuerpo.
- `--modal-surface-2`: color de fondo del pie de acciones (`[footer]`).
- `--modal-accent`: color de énfasis para el botón primario (`.tpi-btn-primary`) y detalles interactivos.
- `--modal-on-accent`: color de texto sobre el botón primario garantizando contraste legible.

> **Cambio de comportamiento:** `tone` volvió a tener efecto (antes figuraba como obsoleto y sin efecto). Pinta el marco, las superficies y el botón primario; el secundario queda neutro para que, con `danger`, la acción segura no parezca la destructiva. Quien aún lo pase (por ejemplo `tone="danger"` en diálogos de borrado) verá el cambio: revisá esos usos o quitá el input.

**Migración:** `tone` no está obsoleto. Para conservar el aspecto neutro anterior, quitá el input; para mantener el tono (`danger`, `primary`, hex), no hace falta cambiar nada.

Al proporcionar un color hexadecimal a `tone` (por ejemplo, `#0284c7` o biomas de badges), el kit valida y ajusta automáticamente el relleno y el color del texto mediante `readableFill` para garantizar contraste WCAG 2.2 AA (mínimo 4.5:1).

## Accesibilidad

Sigue el patrón Dialog (Modal) de ARIA APG y WCAG 2.4.3 (orden del foco) y WCAG 2.2 AA (contraste):

- **Nombre y descripción**: nombrado por `title` (o `ariaLabel` si no hay título) y, con `describedByBody`, descrito por el cuerpo mediante `aria-describedby`.
- **Al abrir**, el foco entra al diálogo: va al control con `autofocus` si hay uno, y si no al panel, así el
  lector de pantalla anuncia primero el nombre del diálogo.
- **Tab y Shift+Tab** ciclan dentro del diálogo: del último control vuelve al primero y al revés.
- **Al cerrar**, el foco vuelve al elemento que lo tenía antes de abrir.
- `Esc` y clic en backdrop cierran solo si el diálogo está abierto y `dismissable` es `true`.

### Capa superior del navegador

El overlay del diálogo se declara con `popover="manual"` y entra a la capa superior (top layer) del navegador. Así no lo atrapan los ancestros con `container-type`, `transform` o `position: sticky`.

## Uso

```html
<generic-modal [(open)]="show" title="Celebración de Insignia" tone="#10b981">
  <div hero class="badge-scene">
    <img src="assets/badge-forest.png" alt="Insignia Guardián del Bosque" />
  </div>

  <p>¡Felicitaciones! Has completado todos los desafíos del bioma bosque.</p>

  <div footer>
    <button type="button" class="tpi-btn tpi-btn-secondary" (click)="show = false">Volver</button>
    <button type="button" class="tpi-btn tpi-btn-primary" (click)="celebrate()">Reclamar</button>
  </div>
</generic-modal>
```
