# AccentService

Controla un acento **personalizado** de la apariencia arcade: cualquier color `#rrggbb` que elija la persona,
en lugar de una de las paletas fijas de `PaletteService`. Escribe propiedades CSS en línea sobre `<html>` y lo
persiste en `localStorage` (`generic-ui-accent`). `null` significa "el acento del tema".

## Uso

```ts
import { AccentService } from '@2026-p4-fe/ui';

private readonly accent = inject(AccentService);

this.accent.preview('#10b981'); // en vivo, sin guardar
this.accent.set('#10b981'); // aplica y guarda
this.accent.discardPreview(); // vuelve al color guardado
this.accent.reset(); // vuelve al acento del tema
this.accent.accent(); // color guardado o null (señal de solo lectura)
this.accent.active(); // color en pantalla (guardado o en vista previa; solo lectura)
this.accent.setBrand('#7c3aed'); // color de la organización (también en sober); null lo quita
this.accent.brand(); // color de la organización o null (solo lectura)
```

Se provee con `providedIn: 'root'`. Los cambios se ven al instante, sin recargar: son propiedades CSS
en `<html>`. Un valor que no es hex se ignora. Una vista previa sin guardar no se persiste: quien la use debe
llamar a `discardPreview()` al salir de la pantalla de edición.

## Contraste

El color elegido es el **relleno** (botones, badges). Los tokens que se leen como texto, borde o contorno se
mueven más claro o más oscuro, conservando el tono, hasta llegar a WCAG AA contra las superficies del tema
activo. Un color que ya cumple se usa tal cual.

| Token                                                          | Se calcula para                                      | Mínimo |
| -------------------------------------------------------------- | ---------------------------------------------------- | ------ |
| `--accent-primary`, `--border-highlight`, `--focus-ring-color` | contraste contra `--bg-app`, `--bg-surface` y `-alt` | 3:1    |
| `--accent-primary-text`, `--badge-text`                        | contraste contra `--bg-app`, `--bg-surface` y `-alt` | 4.8:1  |
| `--sidebar-active`                                             | contraste contra el riel ya tintado con el acento    | 3:1    |
| `--on-accent-primary`                                          | blanco u oscuro, el que mejor lee sobre el relleno   | 4.5:1  |

`--accent-primary-text` es el acento para texto (por ejemplo el ribbon de unidad o `tone="primary"`) y el único que debe usarse como `color` de texto: `--accent-primary` solo llega a 3:1 (íconos) y `--accent-primary-fill` no se valida contra las superficies. En `sober` también se valida contra `--badge-bg` compuesto sobre `--bg-surface`, el fondo de las filas seleccionadas. `--accent-primary-fill` es el color elegido; solo se oscurece o aclara apenas, conservando el tono, cuando
ni el blanco ni el oscuro llegan a 4.5:1 sobre él (tonos medios como `#0284c7`). `accent()` guarda siempre
el color tal como se eligió. También se escriben `--focus-glow`, `--badge-bg`,
`--badge-border` y `--sidebar-bg` (el acento mezclado con la base oscura del riel).

Las superficies de referencia (`--bg-app`, `--bg-surface`, `--bg-surface-alt`, base del riel) y el alfa de
`--focus-glow` de cada apariencia están copiados de `theme.css` en `accent.service.ts`: si cambian allá, hay
que actualizarlos también. El spec los lee de `theme.css`, así que una diferencia lo hace fallar.

## Convivencia

- Con `PaletteService`: el acento personalizado manda mientras esté activo, porque las propiedades en línea
  ganan a los selectores `data-palette`. Al hacer `reset()` vuelve la paleta.
- Con `ThemeService`: al cambiar claro/oscuro se recalculan los tokens.
- Con `AppearanceService`: en `sober` (Fabio) no escribe nada y esa apariencia conserva su paleta. El color
  guardado no se pierde: vuelve a aplicarse al volver a `arcade`.
- Color de la organización (`setBrand`): es branding, no una preferencia. En `arcade` se usa mientras no haya
  acento personal (el personal manda). En `sober` es lo único que se aplica, sobre un subconjunto acotado:
  `--accent-primary`, `--accent-primary-text`, `--accent-primary-fill`, `--on-accent-primary`,
  `--border-highlight`, `--focus-ring-color` y `--focus-glow`, con las mismas reglas de contraste. El riel y los badges conservan la
  paleta sober. No se persiste: la app lo vuelve a fijar al cargar el contexto de la organización. `null`, `''`
  o un valor que no es hex lo quitan, para que al cambiar a una organización sin color válido no quede el de la
  anterior.
- Con la paleta para daltonismo (`data-vision="colorblind"` en `<html>`, ver `vision.md`): mientras esté activa
  no escribe nada, ni el acento personal ni el de la organización (la necesidad de accesibilidad gana al
  branding), porque un color cualquiera puede confundirse con el éxito o el peligro de esa paleta, y se ve
  el primario del tema. El servicio observa el atributo, así que la app solo tiene que escribirlo. El color
  guardado (y una vista previa) vuelve a aplicarse al quitar el atributo.

Los helpers puros (`normalizeHex`, `contrastRatio`, `ensureContrast`, `onColor`, `readableFill`) se exportan para quien
necesite validar o previsualizar un color por su cuenta.
