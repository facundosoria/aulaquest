# generic-course-pill

Pastilla del curso en la barra superior: un solo botón que abre el selector de curso. La del alumno muestra nivel, nombre del curso, vidas y monedas; la del profesor, que no tiene ninguno de los tres, muestra solo el nombre del curso. Corresponde a `Curso/Pastilla` en la página «Sistema» de Figma.

Es presentacional: solo emite `menuToggle`. El menú con la lista de cursos (nivel con barra de XP, vidas, monedas, créditos de IA, Modo Aventura, Mis insignias) lo arma el consumidor, por ejemplo con `generic-dropdown`, y le pasa `expanded`.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Barra superior de las pantallas de curso del alumno.
- Barra superior del profesor, como selector de curso: `[level]="null"` y sin `lives` ni `coins`.

## Alternativas

- [`generic-level-badge`](../level-badge/level-badge.md): solo el nivel.
- [`generic-coin-counter`](../coin-counter/coin-counter.md): solo el saldo, como región `status`.
- [`generic-account-menu`](../account-menu/account-menu.md): el menú de la cuenta.

## API

| Nombre         | Tipo                               | Default   |
| -------------- | ---------------------------------- | --------- |
| `courseName`   | `string` (requerido)               | —         |
| `level`        | `number \| null` (requerido)       | —         |
| `lives`        | `number \| null \| undefined`      | `null`    |
| `compactCoins` | `boolean`                          | `false`   | Abrevia las monedas visibles desde 10.000 (`10K`, `1,7M`, `1B` usando el separador de `locale`); el nombre accesible conserva el valor exacto. |
| `coins`        | `number \| null \| undefined`      | `null`    |
| `expanded`     | `boolean`                          | `false`   |
| `controls`     | `string \| null`                   | `null`    |
| `locale`       | `string`                           | `'es-AR'` |
| `labels`       | `Partial<GenericCoursePillLabels>` | `{}`      |

> La salida se llama `menuToggle` y no `toggle`, como proponía la issue #493: `toggle` es un evento nativo del DOM (el de `<details>`), y Angular enlazaría `(toggle)` a ese evento sin avisar, así que el menú nunca se abriría.

| Salida       | Payload | Cuándo                  |
| ------------ | ------- | ----------------------- |
| `menuToggle` | `void`  | Al activar la pastilla. |

- `level` es requerido para que una barra de alumno no se lo olvide: el profesor pasa `null` (o `undefined`) y el anillo no se muestra. Un número se muestra tal cual.
- `lives` o `coins` en `null`, `undefined`, `NaN` o `Infinity` ocultan ese bloque y su separador. Los negativos pasan a `0` y los decimales se truncan.
- Sin nivel, vidas ni monedas, la pastilla queda como selector de curso con solo el nombre (la del profesor), con el mismo margen a los dos lados.
- Con `lives` en `0` el corazón pasa a gris y se muestra el `0`.
- `expanded` cambia el borde al color primario y gira la flecha hacia arriba.
- El anillo del nivel se estira para niveles de tres cifras o más.
- El nombre del curso se muestra completo y la pastilla crece con él. Si una pantalla necesita acotarla, puede fijar `--course-pill-name-max` (por ejemplo `10rem`) en la pastilla o en un contenedor, como `generic-course-pill { --course-pill-name-max: 10rem; }`: a partir de ese ancho el nombre se corta con «…» y el nombre completo queda en el tooltip nativo.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español; una app en otro idioma debe pasar `labels`.

| Nombre         | Tipo                        | Default                      |
| -------------- | --------------------------- | ---------------------------- |
| `level`        | `string`                    | `'nivel'`                    |
| `lives`        | `(count: number) => string` | `'1 vida'` / `'N vidas'`     |
| `coins`        | `(count: number) => string` | `'1 moneda'` / `'N monedas'` |
| `switchCourse` | `string`                    | `'cambiar de curso'`         |

- Es un único `button` con `aria-expanded` y, si se pasa `controls`, `aria-controls`.
- El nombre accesible lee toda la pastilla: «6 Programación 5: nivel 6, 2 vidas, 120 monedas, cambiar de curso». Empieza con el texto visible y en el mismo orden (WCAG 2.5.3), para que los comandos de voz coincidan. Incluye el nombre completo aunque una pantalla lo acote.
- Las partes visibles están ocultas para los lectores de pantalla, así que los números no se anuncian sueltos.
- El nivel se dibuja como un anillo propio y no reutiliza `generic-level-badge`, porque ese badge muestra el prefijo «Nivel» y un nombre accesible propio. Las monedas usan el ícono de `generic-item-icon` y no `generic-coin-counter`, que es una región `status` y no debe ir dentro de un botón.
- El diseño es solo para escritorio y el tema clásico; los colores salen de los tokens.

## Uso

```html
<generic-course-pill
  courseName="Programación 5"
  [level]="6"
  [lives]="2"
  [coins]="120"
  [expanded]="menuOpen()"
  controls="course-menu"
  (menuToggle)="menuOpen.set(!menuOpen())"
/>
```
