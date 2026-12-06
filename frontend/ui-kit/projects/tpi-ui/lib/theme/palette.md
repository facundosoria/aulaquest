# PaletteService

Controla la paleta de acento de la apariencia arcade. Escribe `data-palette` en `<html>` y lo persiste en
`localStorage` (`generic-ui-palette`).

| Paleta     | Nombre en el mock   | Light     | Dark      |
| ---------- | ------------------- | --------- | --------- |
| `electric` | ⚡ Cian Eléctrico   | `#0284c7` | `#38bdf8` |
| `neon`     | 🌸 Magenta Original | `#a21caf` | `#e879f9` |

`electric` es el default y es la paleta que el kit ya tenía, así que una app que no use este servicio no cambia.

## Uso

```ts
import { PaletteService } from 'generic-ui';

private readonly palette = inject(PaletteService);

this.palette.set('neon');
this.palette.palette(); // 'electric' | 'neon'
```

El servicio se provee con `providedIn: 'root'`. No hace falta registrar providers extra.

## Alcance

Una paleta sobreescribe **solo el acento de marca**: `--accent-primary`, `--accent-primary-fill`,
`--border-highlight`, `--focus-glow`, `--sidebar-active` y los tokens `--badge-*` primarios. Los tonos
semánticos (`danger`, `success`, `gold`) son compartidos: un error es rojo en toda paleta.

Es un eje exclusivo de arcade. Fabio (`data-appearance="sober"`) mantiene su propia paleta y los selectores
están scopeados con `:not([data-appearance='sober'])` para no pisarla.

Los otros dos ejes son independientes: `ThemeService` (claro/oscuro) y `AppearanceService` (arcade/Fabio).

## Contraste

Los dos acentos cumplen WCAG AA en ambos temas, verificado por par:

| Par                                         | electric  | neon   | Mínimo |
| ------------------------------------------- | --------- | ------ | ------ |
| `--on-accent-primary` sobre el fill         | 4.10:1 ⚠️ | 6.32:1 | 4.5:1  |
| `--accent-primary` sobre `--bg-app` (light) | 3.72:1    | 5.74:1 | 3:1    |
| `--accent-primary` sobre `--bg-app` (dark)  | 8.81:1    | 7.67:1 | 3:1    |
| `--badge-text` sobre `--badge-bg`           | 5.17:1    | 7.08:1 | 4.5:1  |

⚠️ El texto blanco sobre el fill de `electric` da 4.10:1 y queda por debajo del 4.5:1 de AA. Es un
desvío preexistente del kit, no lo introduce `neon`. Oscurecer el fill a `#0372ae` lo llevaría a 5.22:1,
pero cambia el color de marca, así que la decisión es del equipo y está anotada aparte.

## Accent personalizado

`PaletteService` no acepta colores arbitrarios a propósito: un acento libre necesita validar contraste en
runtime y ajustar el color si no llega a AA. Eso lo resuelve `AccentService` (ver `accent.md`), que manda
sobre la paleta mientras haya un color personalizado activo.
