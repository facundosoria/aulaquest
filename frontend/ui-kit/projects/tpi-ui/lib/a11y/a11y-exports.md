# Trampa de foco, enlace de salto y anunciador en vivo

Tres piezas públicas de accesibilidad de `lib/a11y`. El resto de esa carpeta es interno (ver `a11y.md`).

## Directiva `genericFocusTrap`

Mantiene Tab y Shift+Tab dentro de su host, para diálogos y superposiciones.

```html
<div role="dialog" aria-modal="true" aria-label="Settings" [genericFocusTrap]="open()">
  <button type="button">Save</button>
</div>
```

| Input                          | Tipo      | Default | Descripción                                                       |
| ------------------------------ | --------- | ------- | ----------------------------------------------------------------- |
| `genericFocusTrap`             | `boolean` | `true`  | Activa o desactiva la trampa. El atributo solo equivale a activo. |
| `genericFocusTrapAutoFocus`    | `boolean` | `true`  | Mueve el foco adentro cuando la trampa se activa.                 |
| `genericFocusTrapRestoreFocus` | `boolean` | `true`  | Devuelve el foco al elemento previo al desactivarse.              |

- El foco va al primer elemento tabulable, o al host (con `tabindex="-1"`) cuando no hay ninguno.
- Se omiten los elementos con `tabindex` negativo, `disabled`, `hidden` o `inert`.
- Solo cicla Tab. No bloquea el puntero ni oculta la página de fondo; combinala con un backdrop y `aria-modal`.
- `focusInside()` y `tabbables()` son públicos para los hosts que los necesiten.

## Componente `generic-skip-link`

Enlace "Saltar al contenido" (WCAG 2.4.1), fuera de pantalla hasta que recibe foco. Ubicalo primero en la página.

```html
<generic-skip-link target="main-content" />
<main id="main-content">…</main>
```

| Input    | Tipo     | Default                 | Descripción                            |
| -------- | -------- | ----------------------- | -------------------------------------- |
| `target` | `string` | `'main-content'`        | `id` del elemento a enfocar (sin `#`). |
| `label`  | `string` | `'Saltar al contenido'` | Texto del enlace.                      |

Al activarlo enfoca el destino, agregando `tabindex="-1"` si hace falta, en lugar de depender del hash de la URL. Usa `--bg-surface`, `--text-primary`, `--border-highlight`, los tokens del anillo de foco y `--z-toast`, y tiene un área de 44px.

## Servicio `GenericLiveAnnouncer`

```ts
private readonly announcer = inject(GenericLiveAnnouncer);
this.announcer.announce('3 results found');
this.announcer.announce('Connection lost', 'assertive');
this.announcer.clear();
```

Los mensajes `polite` reutilizan la región compartida `role="status"` de `announcePolitely` (ver `form-helpers.md`); los asertivos usan una región `role="alert"` aparte. Ambas están ocultas visualmente y viven en `document.body`. Se ignoran los mensajes vacíos y la ausencia de documento (SSR). Repetir el mismo texto lo vuelve a anunciar.
