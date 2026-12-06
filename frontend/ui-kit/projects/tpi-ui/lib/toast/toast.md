# generic-toast

Avisos temporales en esquina. El host se pone una vez en el layout; el resto de la app llama a `ToastService`.

## Cuándo usarlo

- Aviso temporal en la esquina ("Guardado").

## Alternativas

- [`generic-callout`](../callout/callout.md): un aviso que queda fijo.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre         | Tipo     | Default            |
| -------------- | -------- | ------------------ |
| `regionLabel`  | `string` | `'Notificaciones'` |
| `dismissLabel` | `string` | `'Cerrar aviso'`   |

## Uso

```html
<generic-toast />
```

```ts
import { ToastService } from '@2026-p4-fe/ui';

this.toast.show('Cambios guardados', { tone: 'success' });
this.toast.show('No se pudo enviar', { tone: 'danger', duration: 6000 });
```

`duration` en ms. `0` deja el aviso hasta que se cierre. Default `4000`; si el aviso tiene `action` y no se indica `duration`, queda hasta que se cierre (el botón debe ser alcanzable con teclado y lector de pantalla). Pasá una `duration` explícita para que un aviso con acción se cierre solo. Tonos: `neutral` `info` `success` `warning` `danger`. Usan el mismo ícono y color que `generic-callout`.

La cuenta regresiva se pausa mientras el puntero o el foco están sobre los avisos (`pause()` y `resume()` también están en el servicio). Los avisos `danger` se anuncian con `role="alert"`; el resto, por la región `polite`.

## Título, acción y deduplicación

`show` acepta además `title` (línea en negrita sobre el mensaje), `action` (`{ label, handler }`, un botón como "Deshacer"; al activarlo se ejecuta el `handler` y el aviso se cierra) y `dedupeKey`. Si se vuelve a mostrar un aviso con la `dedupeKey` de uno que sigue visible, no se apila: se reemplaza su contenido en el lugar (mismo `id`) y se reinicia su cuenta regresiva. Sin `dedupeKey` el comportamiento no cambia.

```ts
this.toast.show('Elemento eliminado', {
  title: 'Papelera',
  action: { label: 'Deshacer', handler: () => this.restore() },
  dedupeKey: 'item-deleted',
});
```
