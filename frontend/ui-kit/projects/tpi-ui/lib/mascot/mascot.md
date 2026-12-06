# generic-mascot

Mascota decorativa que se asoma sobre una tarjeta (pantalla de ingreso, diálogo de compra). Sus ojos y su cabeza siguen el puntero, o el final del texto que se escribe en un campo, salvo que la persona prefiera menos movimiento. Toma el color de la organización de `--accent-primary-fill`.

El mismo componente dibuja todas las mascotas: `kind` elige cuál. Todas tienen la misma caja (viewBox de 200 por 150), la misma cara y los seis estados, así que quien la usa no tiene que saber cuál es.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Acompañar una pantalla con una mascota que reacciona: se tapa los ojos en una contraseña, festeja un éxito o se asusta con un error.

## Alternativas

- [`generic-empty-state`](../empty-state/empty-state.md): cuando no hay datos que mostrar.
- [`generic-icon`](../icon/icon.md): un ícono de interfaz, sin personalidad.

## API

| Nombre    | Tipo                                                  | Default   |
| --------- | ----------------------------------------------------- | --------- |
| `kind`    | `GenericMascotKind`                                   | `'ROBOT'` |
| `mood`    | `idle \| shy \| happy \| oops \| thinking \| offline` | `'idle'`  |
| `hanging` | `boolean`                                             | `false`   |
| `inline`  | `boolean`                                             | `false`   |
| `label`   | `string`                                              | `''`      |

- `hanging` muestra los brazos agarrados al borde de la tarjeta mientras esta gira y, a mitad del giro, la nuca (cada dibujo tiene la suya).
- `inline` es para cuando la mascota va sola en el layout y no asoma sobre una tarjeta que le tape el borde inferior: las manos de reposo, que quedan debajo del dibujo, no se ven.
- `lookAtField(campo)` es un método: mira hacia el punto del `<input>` o `<textarea>` donde está el cursor (`selectionStart`, o el final del texto si no hay). Es una aproximación: calcula la posición por cantidad de caracteres, no por el ancho real del texto.
- Un `kind` que el kit no conoce dibuja el robot, así que una versión vieja del kit nunca queda sin mascota. Las mayúsculas no importan (`dev` dibuja `DEV`), pero el valor que se guarda es siempre en mayúsculas. Acepta cualquier `string` (un valor guardado no necesita un cast), aunque solo los `kind` del catálogo se autocompletan.
- `hanging` e `inline` se pueden escribir como atributo sin valor (`<generic-mascot hanging inline />`).

### Estados (`mood`)

| Estado     | Qué muestra                                                      |
| ---------- | ---------------------------------------------------------------- |
| `idle`     | En reposo, mirando al puntero.                                   |
| `shy`      | Se tapa los ojos con las manos (por ejemplo, en una clave).      |
| `happy`    | Contenta, con un saltito.                                        |
| `oops`     | Asustada por un error, con una sacudida.                         |
| `thinking` | Esperando una respuesta: mira de costado y aparecen tres puntos. |
| `offline`  | Apagada: ojos cerrados y colores apagados.                       |

`GENERIC_MASCOT_MOODS` exporta la lista de estados, y `GenericMascotMood` sale de ella, así que un selector o una demo que la use no compila si se suma uno. Cada dibujo suma algo propio según el estado (el Docker apila un contenedor al pensar, la base de datos escribe `200` o `500`, la terminal muestra `exit 0` o `error`).

### Mascotas disponibles

| `kind`     | Dibujo        |
| ---------- | ------------- |
| `ROBOT`    | Robot         |
| `DEV`      | Desarrollador |
| `BOOK`     | Libro         |
| `GRAD`     | Birrete       |
| `LAPTOP`   | Laptop        |
| `TERMINAL` | Terminal      |
| `PENCIL`   | Lápiz         |
| `MUG`      | Taza de café  |
| `DOCKER`   | Docker        |
| `DATABASE` | Base de datos |

`GENERIC_MASCOTS` exporta esta lista (valor y nombre en español), en el orden en que conviene mostrarla en un selector. **Para sumar una mascota** se agrega su dibujo como un `@case` en `mascot.html` y su entrada en `GENERIC_MASCOTS`; las pantallas que usan el componente no cambian. Los valores de `kind` son los que cada organización guarda, así que una vez publicados no se renombran.

## Accesibilidad y movimiento

- Es decorativa: por defecto el `<svg>` lleva `aria-hidden="true"` y no tiene nombre ni foco. Si la pantalla necesita decir algo ("Sin mascota", el estado de la IA), va en texto aparte, o se le da un `label`: entonces deja de estar oculta y se anuncia como una imagen con ese nombre (`role="img"`).
- Respeta `prefers-reduced-motion`: con esa preferencia no sigue el puntero y las animaciones de CSS se apagan. Lo lee al crearse y también se entera si cambia con la página abierta.
- En `offline` deja de seguir el puntero y cierra los ojos.
- La mirada se recalcula cuando se mueve el puntero (o con `lookAtField`). Si la mascota se mueve bajo un puntero quieto, por ejemplo con el scroll, sigue mirando hacia donde miraba hasta el próximo movimiento.

## Colores y tokens

Usa estos tokens del kit: `--accent-primary-fill` (el color de la organización), `--border-subtle` (el contorno), `--accent-secondary-fill` (manos y orejas del robot), `--accent-gold-fill`, `--accent-danger-fill`, `--bg-surface`, `--bg-surface-alt`, `--ease-out` y `--font-mono` (con fallback a `monospace`).

Los colores propios de cada dibujo salen de variables locales del `:host`, que se pueden pisar desde afuera para tematizarlos: `--m-ink` (el contorno), `--m-screen` (caras oscuras), `--m-white`, `--m-glint`, `--m-gold`, `--m-sky`, `--m-steel`, `--m-pink`, `--m-green`, `--m-ok`, `--m-danger`, `--m-cyan`, `--m-violet` y otras (están al principio de `mascot.css`). Todas las partes de color de los dibujos las usan, también las pequeñas (confeti, insignias, semáforo): ninguna lleva un color escrito en el SVG. Por defecto valen los colores con los que se dibujaron las mascotas.

## Rendimiento

Cada mascota escucha `pointermove` en la ventana, sin pasar por la detección de cambios de Angular. Cada movimiento solo guarda el punto, y la caja de la mascota se mide una vez por frame mientras la mirada se mueve. Las que están apagadas, en movimiento reducido o fuera de pantalla (fuera del scroll, en un panel oculto) no calculan nada. Una o dos por pantalla no se nota; decenas a la vez y a la vista (como la demo del showcase) siguen sumando, porque cada una mide y escribe su propio estilo.

## Uso

```html
<generic-mascot />
<generic-mascot kind="DOCKER" mood="thinking" inline />
<generic-mascot [kind]="organizationMascot()" [mood]="mood()" [hanging]="spinning()" />
```
