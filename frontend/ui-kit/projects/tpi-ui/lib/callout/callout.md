# generic-callout

Recuadro destacado con ícono para notas, advertencias, éxitos o errores, con contenido proyectado.

El tono define el color del borde, el fondo y el ícono. Una acción opcional se proyecta con el atributo `action`.

## Cuándo usarlo

- Aviso fijo dentro de la página: nota, advertencia, éxito o error.

## Alternativas

- [`generic-toast`](../toast/toast.md): un aviso temporal.
- [`generic-empty-state`](../empty-state/empty-state.md): una vista sin datos.

## API

| Nombre  | Tipo                                   | Default     |
| ------- | -------------------------------------- | ----------- |
| `tone`  | `info \| danger \| success \| warning` | `'info'`    |
| `title` | `string \| undefined`                  | `undefined` |
| `live`  | `boolean`                              | `true`      |

Por defecto el recuadro es su propia región live (`role="alert"` en `danger`, `role="status"` en el resto). Si ya está dentro de una región live del host, usá `[live]="false"` para que el mensaje se anuncie una sola vez.

## Uso

```html
<generic-callout tone="warning">
  Este endpoint va a dejar de funcionar en la próxima versión.
</generic-callout>

<generic-callout tone="danger" title="Error de validación">
  El campo email es obligatorio.
</generic-callout>
```

## Additional presentation APIs (0.10.0)

`density`: comfortable (default) or compact. Compact reduces spacing and places title/body inline while allowing wrapping. Existing `live` behavior is preserved; use `live=false` for static notices in cards.

`titleLevel` puede ser `2`, `3`, `4`, `5` o `6`. Cuando se define, el título visible se renderiza como ese heading semántico; si se omite, conserva el texto plano.
