# generic-confirm-modal

Diálogo chico para confirmar **una** acción importante: eliminar algo, descartar cambios, publicar. Bloquea la pantalla a propósito, así que usalo solo cuando la acción importa y no se puede deshacer o tiene consecuencias para otros. Para todo lo demás (ver un detalle, editar), no bloquees: usá el detalle de la fila o [`generic-edit-view`](../edit-view/edit-view.md).

## Cuándo usarlo

- Confirmar algo destructivo o irreversible (con `destructive`).
- Confirmar una acción con efecto en otros, como publicar.

## Alternativas

- [`generic-modal`](../modal/modal.md): un formulario corto o contenido propio dentro de un diálogo.
- [`generic-popover`](../popover/popover.md): algo chico junto a un botón, sin bloquear.

## API

| Nombre            | Tipo                                                           | Default       |
| ----------------- | -------------------------------------------------------------- | ------------- |
| `open`            | `boolean` (model)                                              | `false`       |
| `title`           | `string` (obligatorio; es también el nombre del diálogo)       | —             |
| `message`         | `string` (qué pasa si se confirma; también se puede proyectar) | `''`          |
| `confirmLabel`    | `string`                                                       | `'Confirmar'` |
| `cancelLabel`     | `string`                                                       | `'Cancelar'`  |
| `destructive`     | `boolean` (botón rojo y foco en Cancelar)                      | `false`       |
| `closeOnConfirm`  | `boolean` (cerrar al confirmar)                                | `true`        |
| `confirmDisabled` | `boolean` (deshabilitar Confirmar)                             | `false`       |
| `cancelDisabled`  | `boolean` (deshabilitar Cancelar y Esc)                        | `false`       |
| `confirmed`       | output `void`                                                  | —             |
| `cancelled`       | output `void` (botón Cancelar o `Esc`)                         | —             |

Por defecto, al confirmar o cancelar el diálogo se cierra solo (`open` pasa a `false`). Con
`closeOnConfirm="false"`, la confirmación emite `confirmed` y mantiene el diálogo abierto para
validación o guardado asíncrono. La aplicación debe cerrar `open` al terminar con éxito. Usá
`confirmDisabled` para impedir confirmaciones inválidas o repetidas y `cancelDisabled` cuando no
sea seguro salir durante el guardado; este último también bloquea Esc.

## Accesibilidad

Sigue el patrón Alert and Message Dialog de ARIA APG: `role="alertdialog"` con `aria-labelledby` (el título) y `aria-describedby` (el mensaje y lo proyectado), así el lector de pantalla los lee al abrir. Comparte con `generic-modal` el manejo de foco: entra al diálogo, Tab y Shift+Tab ciclan adentro y al cerrar vuelve a quien lo abrió.

- **Foco inicial:** en Cancelar si es `destructive`, así Enter no confirma sin querer; en el botón de confirmar si no.
- **Cierre:** solo con los dos botones o `Esc` (que cancela). Un clic en el fondo no cierra: una confirmación no debería resolverse por un clic de más.
- **Sin ✕ en la esquina**: la salida es Cancelar.

## Uso

```html
<generic-confirm-modal
  [(open)]="confirming"
  title="Eliminar entrega"
  message="Se borra la entrega y su corrección. No se puede deshacer."
  confirmLabel="Eliminar"
  destructive
  (confirmed)="remove()"
  (cancelled)="log('cancelado')"
/>
```

Para un mensaje con formato, proyectalo en lugar de `message`:

```html
<generic-confirm-modal [(open)]="publishing" title="Publicar el desafío" (confirmed)="publish()">
  <p>Lo van a ver <b>42 alumnos</b> apenas lo publiques.</p>
</generic-confirm-modal>
```
