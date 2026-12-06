# genericIconButton

Directiva para un botón cuadrado con solo un ícono (descargar, editar, cerrar). Se aplica a un `<button>` o `<a>` nativo, así que conserva foco, teclado y semántica. A diferencia de `<generic-button [iconOnly]>`, no lleva variante: es el botón con borde y fondo transparente del kit.

## Cuándo usarlo

- Botón cuadrado con solo un ícono y sin variante de color.

## Alternativas

- [`generic-button`](../button/button.md): con `iconOnly` si necesita variante.

## API

| Nombre | Tipo           | Default |
| ------ | -------------- | ------- |
| `size` | `'sm' \| 'md'` | `'md'`  |

`md` mide 36 px y `sm` 32 px. Siempre agregá `aria-label`, porque el botón no tiene texto visible.

## Uso

```html
<button genericIconButton type="button" aria-label="Descargar">
  <svg class="tpi-icon tpi-icon-sm" viewBox="0 0 24 24" aria-hidden="true">
    <path d="M12 15V3" />
  </svg>
</button>
```
