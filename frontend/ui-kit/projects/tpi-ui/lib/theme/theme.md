# ThemeService

Controla el tema claro/oscuro de toda la librería. Escribe `data-theme` en `<html>` y lo persiste en `localStorage`.

## Uso

```ts
import { ThemeService } from 'generic-ui';

constructor(private readonly theme: ThemeService) {}

this.theme.toggle();
this.theme.set('dark');
this.theme.theme(); // 'light' | 'dark'
```

En el CSS de entrada del monolito:

```css
@import 'generic-ui/theme.css';
```

El servicio se provee con `providedIn: 'root'`. No hace falta registrar providers extra.

La piel arcade/sobrio es un eje aparte: ver `AppearanceService`. El acento de la piel arcade es un tercer
eje: ver `PaletteService`.

## Semantic tones

Light themes keep warning badges warm and visually distinct from neutral badges. Gold semantic surfaces
use `--accent-gold-semantic`, `--accent-gold-semantic-fill`, and `--on-accent-gold-semantic` so rewards,
artwork, and `gold` variants retain their meaning without changing the palette tokens used by the
contrast-focused theme surfaces.

## Paleta de escena arcade

Los tokens `--arcade-palette-*` son fijos (no cambian con tema ni apariencia) y pertenecen a la escena del juego, no a la paleta de la app: no los mapees a `--accent-*`.

| Token                         | Uso                                                               | Contraste sobre `--arcade-palette-bg` |
| ----------------------------- | ----------------------------------------------------------------- | ------------------------------------- |
| `--arcade-palette-sky`        | Botón `scene` y texto de carteles                                 | ≥ 4.5:1                               |
| `--arcade-palette-success`    | Botón `scene-success`                                             | ≥ 4.5:1                               |
| `--arcade-palette-danger`     | Botón `scene-danger`                                              | ≥ 4.5:1                               |
| `--arcade-palette-amber`      | Texto pequeño del HUD (puntos, alertas)                           | ≥ 4.5:1                               |
| `--arcade-palette-hud-danger` | Solo texto grande, íconos y bordes del HUD (llega a 3:1, no a AA) | ≥ 3:1                                 |
| `--arcade-palette-bg`         | Fondo de la escena                                                | —                                     |
