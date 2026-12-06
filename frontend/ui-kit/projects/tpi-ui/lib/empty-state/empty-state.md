# generic-empty-state

Estado vacío genérico con ícono, título, descripción y acción opcionales (el `.empty` del mock).

Con `title` el mensaje arranca en negrita (vacío con ilustración). Sin `title` queda como un aviso simple de una línea (por ejemplo, filtros sin resultados).

## Cuándo usarlo

- Lista o vista sin datos, con una acción opcional.
- Estados globales de página completa: error 404, sin acceso, organización no encontrada o no disponible, o funcionalidades disponibles solo en escritorio (`appearance="page"`).

## Alternativas

- [`generic-callout`](../callout/callout.md): un aviso dentro de una vista con datos. Los fallos parciales donde otros datos siguen visibles en pantalla siguen usando `generic-callout` con `tone="danger"`.
- [`generic-skeleton`](../skeleton/skeleton.md): mientras carga.

## API

| Nombre                   | Tipo                           | Default     |
| ------------------------ | ------------------------------ | ----------- |
| `title`                  | `string`                       | `''`        |
| `description`            | `string`                       | `''`        |
| `appearance`             | `'boxed' \| 'plain' \| 'page'` | `'boxed'`   |
| `code`                   | `string`                       | `''`        |
| `size`                   | `'default' \| 'compact'`       | `'default'` |
| `tone`                   | `'neutral' \| 'error'`         | `'neutral'` |
| `retryLabel`             | `string`                       | `''`        |
| `retry`                  | output `void`                  | -           |
| `illustrationAriaLabel`  | `string`                       | `''`        |
| `illustrationDecorative` | `boolean`                      | `true`      |
| `autofocus`              | `boolean`                      | `true`      |
| `headingLevel`           | `1 \| 2 \| 3`                  | `1`         |
| `focusHeading()`         | método `() => void`            | -           |

`autofocus`, `headingLevel` y `focusHeading()` solo tienen efecto con `appearance="page"`. `headingLevel` acepta también un atributo estático (`headingLevel="2"`): el string se convierte a número.

`boxed` es el cuadro punteado de siempre. `plain` quita el borde y el radio, para cuando el contenedor (una tarjeta) ya enmarca el contenido: el vacío ocupa el alto que queda y centra su contenido en los dos ejes. No cambia roles ni foco, y el título sigue siendo texto en negrita, no un encabezado, para no alterar el orden de títulos de la tarjeta. `page` reemplaza una pantalla completa, centra el contenido en el alto disponible con el ícono dentro de un círculo decorativo y convierte el título en el `<h1>` de la página.

## Proyección de contenido

| Slot             | Uso                                                                                         |
| ---------------- | ------------------------------------------------------------------------------------------- |
| `[illustration]` | Ilustración o mascota decorativa opcional (p. ej. `generic-mascot`) situada sobre el título |
| `[icon]`         | Ícono opcional (p. ej. un `generic-icon`)                                                   |
| `[action]`       | Acción opcional, típicamente un `generic-button`                                            |

### Ilustración o mascota (`[illustration]`)

Podés proyectar una ilustración o mascota (como `<generic-mascot>`) sobre el título mediante `[illustration]`.

- **Decorativa por defecto**: El contenedor proyectado incluye `aria-hidden="true"` para que los lectores de pantalla no anuncien elementos visuales decorativos.
- **Accesibilidad personalizada (opt-out)**: Si la ilustración transmite información y necesitás que sea accesible, pasá un texto en `illustrationAriaLabel` (lo que remueve `aria-hidden` y agrega `role="img"` con esa etiqueta) o establecé `[illustrationDecorative]="false"` si el elemento proyectado ya define su propia accesibilidad.
- **Sin proyección**: Si no se proyecta contenido en este slot, el contenedor no se renderiza (permanece oculto mediante `:empty`), manteniendo intacto el DOM y la distribución habitual del componente.

## Uso

```html
<!-- Filtros sin resultados -->
<generic-empty-state description="Nada coincide con esos filtros.">
  <svg icon class="tpi-icon" viewBox="0 0 24 24" aria-hidden="true">
    <circle cx="11" cy="11" r="7" />
    <path d="m20 20-4-4" />
  </svg>
  <generic-button action variant="ghost" size="sm">Limpiar filtros</generic-button>
</generic-empty-state>

<!-- Vacío con ilustración -->
<generic-empty-state title="Esta vitrina está vacía." description="Publicá la primera oferta.">
  <generic-item-icon icon kind="chest" [size]="56" />
  <generic-button action size="sm">Publicar la primera oferta</generic-button>
</generic-empty-state>
```

El ícono de línea con la clase `tpi-icon` toma el tamaño del mock (28px).

```html
<!-- Dentro de una tarjeta que ya enmarca: sin borde y ocupando el alto libre -->
<generic-section-card title="Últimos movimientos" fill stack>
  <generic-empty-state appearance="plain" description="Todavía no hay movimientos.">
    <generic-icon icon name="inbox" [size]="36" />
  </generic-empty-state>
</generic-section-card>
```

Para que `plain` pueda estirarse, el contenedor tiene que apilar su contenido en columna y ocupar el alto de su celda: `generic-card` y `generic-section-card` lo hacen con `fill` y `stack`.

## Tono de error y reintento

`tone="error"` tiñe el borde y el título con el token de peligro y, en `boxed` y `plain`, define `role="alert"` para que el fallo se anuncie. En `appearance="page"` con `autofocus` en `true` (default) no se usa `role="alert"`: el estado se comunica moviendo el foco al encabezado. Con `[autofocus]="false"` el foco no se mueve, así que `page` + `tone="error"` sí define `role="alert"` (ver más abajo). Con un `retryLabel` no vacío se renderiza un `generic-button` y al activarlo se emite `retry`; con la etiqueta vacía por defecto no se muestra ningún botón.

```html
<generic-empty-state
  tone="error"
  title="No pudimos cargar los datos."
  description="Revisá tu conexión."
  retryLabel="Reintentar"
  (retry)="reload()"
/>
```

`size="compact"` muestra el título en su propia línea sobre la descripción, ambos con tipografía más chica (para contenedores densos, como los pasos de un asistente). El marcado y la semántica no cambian: el título sigue siendo el encabezado en negrita y la descripción su texto. No tiene efecto con `appearance="page"`.

```html
<generic-empty-state
  size="compact"
  title="Sin preguntas."
  description="Agregá la primera pregunta."
/>
```

`layout="stacked"` places the title on its own line before the description without changing reading order or semantics.

## Estado global de página (`appearance="page"`)

`appearance="page"` se usa cuando el estado reemplaza una pantalla completa (por ejemplo 404, sin acceso, organización no encontrada o no disponible, o funcionalidades disponibles solo en escritorio):

- **Centrado y jerarquía visual**: ocupa el alto disponible del contenedor y centra su contenido en ambos ejes, mostrando un ícono más grande dentro de un círculo decorativo (`.tpi-empty-icon-circle`, con `aria-hidden="true"`).
- **Código opcional (`code`)**: cuando se pasa `code` (por ejemplo `"404"`), se renderiza arriba del título dentro del mismo `<h1>` (`.tpi-empty-code`), de modo que los lectores de pantalla lo anuncian como parte del encabezado de la página.
- **Semántica y nivel (`headingLevel`)**: el título se renderiza como el `<h1>` de la página (`.tpi-empty-title`, `tabindex="-1"`). Con `headingLevel` (`1 | 2 | 3`) podés usar `<h2>` o `<h3>` cuando el estado no es el encabezado principal de la página. Acepta un valor enlazado (`[headingLevel]="2"`) o un atributo estático (`headingLevel="2"`). El tamaño del título sigue al nivel: `--fs-h1` para `<h1>`, `--fs-h2` para `<h2>` y `--fs-h3` para `<h3>`.
- **Foco una sola vez (`autofocus`)**: con `autofocus` en `true` (default) el encabezado recibe el foco una única vez, en el primer render en que el foco realmente llega a él (`focus({ preventScroll: true })`); si el navegador no lo mueve, se reintenta en el siguiente render. Los cambios posteriores de `title` o `code` nunca vuelven a mover el foco. Con `[autofocus]="false"` el componente no mueve el foco.
- **Reenfocar tras un reintento (`focusHeading()`)**: si el usuario activa el reintento y el estado vuelve a fallar, el foco ya no está en el encabezado y el componente no lo mueve de nuevo por sí solo. Llamá a `focusHeading()` (por ejemplo con `viewChild(GenericEmptyState)`) cuando el reintento falle otra vez; enfoca el encabezado con `preventScroll`. No hace nada fuera de `appearance="page"` o si no hay encabezado.
- **`role="alert"` solo cuando el foco no anuncia**: `role="alert"` está presente cuando `tone="error"` y (`appearance` no es `page` **o** `autofocus` es `false`). En `page` + `tone="error"` + `autofocus` en `true` no se define, porque mover el foco al encabezado ya anuncia el estado; con `[autofocus]="false"` se define para que el fallo igualmente se anuncie. Los estados `boxed` y `plain` con `tone="error"` siempre lo mantienen.
- **Ícono decorativo**: el ícono proyectado en `[icon]` queda dentro de `.tpi-empty-icon-circle`, que es `aria-hidden="true"` solo en modo `page` (en `boxed` y `plain` el ícono sigue siendo hijo directo de `.tpi-empty`). Por eso, en `page` el significado nunca debe depender del ícono: cualquier etiqueta con sentido va en `title` o `description`.
- **Fallback a la descripción**: si no hay `title` ni `code` pero sí `description`, el encabezado se renderiza igual con el texto de la descripción (y el `<p>` de descripción no se duplica). Así el encabezado siempre existe en modo `page` cuando hay algún texto.
- **Tamaño del ícono**: el diámetro del círculo se ajusta con la propiedad CSS `--tpi-empty-icon-size` en el host (default `64px`). El tamaño del glifo lo define el propio ícono: en `generic-icon` usá `[size]` (por ejemplo `[size]="28"`); un `<svg class="tpi-icon">` crudo toma los `28px` del kit. Dentro del círculo el kit anula el `margin-bottom` del ícono para que quede centrado.

```css
generic-empty-state.compact-page {
  --tpi-empty-icon-size: 48px;
}
```

```html
<!-- Ícono compacto: círculo más chico y glifo con [size] explícito -->
<generic-empty-state class="compact-page" appearance="page" title="Sin acceso">
  <generic-icon icon name="lock" [size]="22" />
</generic-empty-state>
```

```html
<!-- 404 con código y acción -->
<generic-empty-state
  appearance="page"
  code="404"
  title="Página no encontrada"
  description="La dirección no existe o fue movida."
>
  <generic-icon icon name="search" [size]="28" />
  <generic-button action variant="secondary" size="sm">Volver al inicio</generic-button>
</generic-empty-state>

<!-- Sin acceso -->
<generic-empty-state
  appearance="page"
  title="Sin acceso"
  description="No tenés permisos para ver esta sección."
>
  <generic-icon icon name="lock" [size]="28" />
  <generic-button action variant="secondary" size="sm">Volver al inicio</generic-button>
</generic-empty-state>

<!-- Organización no encontrada o no disponible -->
<generic-empty-state
  appearance="page"
  tone="error"
  title="Organización no disponible"
  description="No pudimos conectar con esta organización en este momento."
  retryLabel="Reintentar"
  (retry)="reload()"
>
  <generic-icon icon name="alert" [size]="28" />
</generic-empty-state>

<!-- Disponible solo en escritorio (sin código ni acción) -->
<generic-empty-state
  appearance="page"
  title="Disponible solo en escritorio"
  description="Abrí esta actividad desde una computadora para usar el entorno completo."
>
  <generic-icon icon name="terminal" [size]="28" />
</generic-empty-state>
```
