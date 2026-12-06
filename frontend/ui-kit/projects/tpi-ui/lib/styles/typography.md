# Tipografía

Tokens de fuente del kit. Cambian según `data-appearance` en `<html>` (`arcade` por defecto, `sober` para Fabio).

## Tokens

| Token            | Arcade         | Sober (Fabio) | Para qué                                          |
| ---------------- | -------------- | ------------- | ------------------------------------------------- |
| `--font-display` | Chakra Petch   | Inter         | Títulos y headings.                               |
| `--font-ui`      | Chakra Petch   | Inter         | Chrome de UI: chips, badges, triggers, tooltips.  |
| `--font-body`    | Inter          | Inter         | Texto corrido. Siempre legible.                   |
| `--font-mono`    | IBM Plex Mono  | IBM Plex Mono | Código, fórmulas, nombres de archivo.             |
| `--font-retro`   | Press Start 2P | Inter         | Opt-in para headings pixel. Ver la nota de abajo. |
| `--font-arcade`  | → `--font-ui`  | → `--font-ui` | Alias retrocompatible. No usar en código nuevo.   |

Las fuentes ya no las importa `theme.css`: se cargan con `<link>` (ver README) con `font-display: swap`.

## `--font-retro` y la escala pixel

`--font-retro` (Press Start 2P) es la fuente pixel del modo arcade. La usan solo en arcade los títulos pixel del kit:
`.tpi-offer-name`, `.tpi-type-name`, `.tpi-t-title`, títulos de modales, notificaciones y disclosures, el
countdown y la marca del footer. En sober se mapea a Inter. También queda expuesta para que la app pida un
heading pixel puntual.

Press Start 2P corre ~1.35x más ancho que una tipografía proporcional, así que tiene su propia escala de tamaños.
Si la usás, emparejala con esos tokens y nunca con los de título:

```css
.mi-heading-pixel {
  font-family: var(--font-retro);
  font-size: var(--fs-h1-px); /* 18px / 14px / 12px */
}
```

Por accesibilidad, un heading pixel tiene que ser **corto**. El texto corrido va en `--font-body`.

## Escalas de tamaño

| Token                              | Arcade            | Sober             | Emparejar con    |
| ---------------------------------- | ----------------- | ----------------- | ---------------- |
| `--fs-display`                     | 36px (26px móvil) | 36px (26px móvil) | `--font-display` |
| `--fs-projector`                   | 80px (56px móvil) | 80px (56px móvil) | `--font-display` |
| `--fs-title-1` / `-2` / `-3`       | 24 / 19 / 16px    | 24 / 19 / 16px    | `--font-display` |
| `--fs-h1-px` / `-h2-px` / `-h3-px` | 18 / 14 / 12px    | 18 / 14 / 12px    | `--font-retro`   |

Usá `--fs-projector` solo para cifras que se leen a distancia (proyector o pantalla de pared), con `line-height: 1.1` y color `--tpi-text`.

## Uso

```css
@import '@2026-p4-fe/ui/theme.css';

.mi-titulo {
  font-family: var(--font-display);
  font-size: var(--fs-title-2);
}
```

## Escala de texto del usuario (`--tpi-font-scale`)

Cuando el usuario activa la escala de texto, `kit.css` aplica `--tpi-font-scale` sobre `html` y sobrescribe el `font-size` de `body` (`calc(16px * escala)`). Un `font-size` propio en `body` deja de aplicarse mientras la preferencia esté activa; definilo en un contenedor interno o en `rem`.
