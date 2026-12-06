# generic-qr-code

Código QR dibujado como SVG en línea, para lo que una persona escanea con el celular, como el enlace `otpauth://` de una app de autenticación.

Siempre es oscuro sobre claro, sea cual sea el tema: un lector lee el contraste, así que el código lleva su propia tinta y su propio papel (`--qr-ink` y `--qr-paper`, por defecto negro y blanco). Deja la zona de silencio de 4 módulos que pide la especificación.

Si no hay nada que dibujar (el valor está vacío o es demasiado largo para un QR) se muestra el contenido proyectado en su lugar, así la pantalla puede ofrecer la misma información como texto.

## API

| Nombre             | Tipo                             | Default                                                        |
| ------------------ | -------------------------------- | -------------------------------------------------------------- |
| `value`            | `string` (requerido)             | —                                                              |
| `label`            | `string` (requerido)             | —                                                              |
| `size`             | `'sm' \| 'md' \| 'lg' \| 'fill'` | `'md'`                                                         |
| `correction`       | `'L'                             |
| `unavailableLabel` | `string`                         | `'El contenido es demasiado largo para generar un código QR.'` | \| 'M' \| 'Q' \| 'H'` | `'M'` |

- `value`: el texto a codificar. La versión del QR se elige sola, la más chica que alcance.
- `label`: el nombre accesible de la imagen. Decí para qué sirve el código ("Código para agregar tu cuenta a la app"), no que es un QR.
- `size`: el lado del código, o `fill` para que ocupe todo el ancho de su contenedor.
- `correction`: nivel de corrección de errores. Un nivel más alto resiste más daño, pero pide un código más denso.

## Tamaños

| `size` | Lado                                             |
| ------ | ------------------------------------------------ |
| `sm`   | 144px                                            |
| `md`   | 192px                                            |
| `lg`   | 256px                                            |
| `fill` | Todo el ancho de su contenedor, siempre cuadrado |

### Llenar el contenedor (`fill`)

Con `size="fill"` el componente pasa a ser un bloque que ocupa el ancho de su contenedor y mantiene la proporción cuadrada: sirve para un código que se proyecta a todo el salón, donde la caja es mucho más ancha que 256px. Se agranda con la caja, no se pixela: es un SVG con `crispEdges`.

El tamaño lo manda el contenedor. Si la caja es más ancha de lo que el código debe ser (por ejemplo, un proyector apaisado donde el código se saldría de la pantalla), limitalo con `max-width` en el propio componente:

```html
<generic-qr-code
  size="fill"
  [value]="url"
  label="Código para registrar la asistencia"
  style="max-width: min(70vh, 100%)"
/>
```

Los tamaños fijos (`sm`, `md` y `lg`) siguen siendo en línea y no cambian.

## Tamaño y densidad

Un lector necesita módulos (los cuadraditos) de unos 3px o más. Cuántos hay depende del texto y de la corrección: una versión más alta, con más módulos, pide más lado. La cuenta es `lado / (módulos + 8)`, porque cada lado suma 4 de zona de silencio.

| Texto                                | Corrección | Módulos | `sm` (144px) | `md` (192px) | `lg` (256px) |
| ------------------------------------ | ---------- | ------- | ------------ | ------------ | ------------ |
| `hola`                               | `M`        | 21      | 5,0px        | 6,6px        | 8,8px        |
| Enlace `otpauth://` (132 caracteres) | `M`        | 49      | 2,5px        | 3,4px        | 4,5px        |
| Enlace `otpauth://` (132 caracteres) | `H`        | 61      | 2,1px        | 2,8px        | 3,7px        |
| Un enlace de 620 caracteres          | `L`        | 85      | 1,5px        | 2,1px        | 2,8px        |

Enlaces de 100 a 130 caracteres (por ejemplo, una URL con un identificador y un token que rota), con corrección `M`, y cuánto da `fill` según el ancho de la caja:

| Largo | Versión | Módulos | `lg` (256px) | `fill` en 600px | `fill` en 800px | `fill` en 1000px |
| ----- | ------- | ------- | ------------ | --------------- | --------------- | ---------------- |
| 100   | 6       | 41      | 5,2px        | 12,2px          | 16,3px          | 20,4px           |
| 115   | 7       | 45      | 4,8px        | 11,3px          | 15,1px          | 18,9px           |
| 130   | 8       | 49      | 4,5px        | 10,5px          | 14,0px          | 17,5px           |

Con `Q`, los mismos largos pasan a las versiones 8 y 9 (49 y 53 módulos): `lg` queda en 4,2 a 4,5px y `fill` en 600px, en 9,8 a 10,5px.

Para el enlace de una app de autenticación, `md` o `lg`. `sm` queda para textos cortos. Si el valor es largo y el código sale chico, subí el tamaño o bajá la corrección.

El texto se codifica en UTF-8, así que acentos y otros caracteres se leen bien.

## Corrección de errores

| `correction` | Recupera aproximadamente |
| ------------ | ------------------------ |
| `L`          | 7%                       |
| `M`          | 15% (default)            |
| `Q`          | 25%                      |
| `H`          | 30%                      |

## Accesibilidad

- El SVG tiene `role="img"` y `aria-label` con el `label`.
- No es un control: no recibe foco ni tiene `tabindex`. Quien lo use tiene que ofrecer la alternativa en texto (ver abajo), porque no todas las personas pueden escanear.
- Con un color de contraste bajo (por ejemplo, si se cambian `--qr-ink` y `--qr-paper`) el lector puede dejar de leerlo: conviene no tocarlos.

## Uso

```html
<generic-qr-code
  [value]="otpauthUri"
  label="Código para agregar tu cuenta a la app de autenticación"
  size="lg"
>
  <!-- Se muestra solo si no se puede dibujar el código -->
  <p>Ingresá esta clave en tu app: {{ secret }}</p>
</generic-qr-code>
```

Aunque el código se dibuje, conviene dejar la clave en texto cerca, para quien no pueda escanear.

## Dependencia

Usa [`qrcode-generator`](https://github.com/kazuhikoarase/qrcode-generator) (MIT, sin dependencias, ESM). Es la primera dependencia de ejecución de terceros de la librería: el consumidor la recibe sola al instalar `@2026-p4-fe/ui`, y su licencia viaja con su propio paquete (no se copia código suyo dentro del kit, por eso no figura en `THIRD_PARTY_NOTICES.md`).
