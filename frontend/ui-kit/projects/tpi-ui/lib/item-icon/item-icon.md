# generic-item-icon

Ítem del juego en pixel art. Los ítems con niveles cambian de dibujo según su potencia: escudo 1–4, corazón 1–3, pociones de XP y de monedas 1–3. También: moneda, cofre, fuego y trofeo.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Dibujo de un ítem del juego.

## Alternativas

- [`generic-icon`](../icon/icon.md): íconos de interfaz.

## API

| Nombre    | Tipo                                                                                                                 | Default     |
| --------- | -------------------------------------------------------------------------------------------------------------------- | ----------- |
| `kind`    | `ItemKind` (required; includes `chest`, `chest-cheap`, `chest-iron`, `chest-emerald`, `chest-coins`, `chest-hearts`) | -           |
| `tier`    | `number`                                                                                                             | `1`         |
| `variant` | `ItemIconVariant` (see below)                                                                                        | `'default'` |
| `tint`    | `string \| undefined` (six-digit `#rrggbb`)                                                                          | `undefined` |
| `size`    | `number`                                                                                                             | `32`        |
| `label`   | `string`                                                                                                             | `''`        |

## Uso

```html
<generic-item-icon kind="shield" [tier]="charges" label="Escudo" />
<generic-item-icon kind="coin" [size]="18" />
```

## Additional presentation APIs (0.10.0)

`kind="xp"` is standalone experience artwork. Chest icons are selected by kind (`chest`, `chest-cheap`, `chest-iron`, `chest-emerald`, `chest-coins`, `chest-hearts`) and do not use `tier`. `tier` remains applicable to shields, hearts and boost potions. Nonfinite tiers fall back to tier 1. Rarity labels remain the consumer responsibility; do not communicate rarity through color alone. Consumers with exhaustive `ItemKind` switches or records must handle the added chest kinds.

## Colour variants

`variant` selects the colour design of all chest kinds, `heart`, `shield`, `xp-boost`, `coins-boost` and `ai-token`. `default` keeps each sprite's original artwork. Chest kinds use saturated, material-specific ramps: metal follows source luminance at factor 0.9 (1.25 for `chest-cheap`), while wood blends 22% of the ramp tone. The `chest-emerald` gem has separate shadow, core and highlight colours for each variant, so it stays distinct from the metal. Semantic accents such as the red heart motif keep their original colours. Other kinds, and unknown values, ignore it.

| Variant    | Palette                     |
| ---------- | --------------------------- |
| `default`  | original artwork (per kind) |
| `azure`    | blues                       |
| `amethyst` | purples                     |
| `amber`    | golds                       |
| `emerald`  | greens                      |
| `crimson`  | reds                        |

The identifiers are exported for pickers: `ITEM_ICON_VARIANTS`, `ITEM_ICON_VARIANT_KINDS`, `ITEM_ICON_CHEST_KINDS`, `itemIconVariantsFor(kind)` and the `ItemIconVariant` type. `tier` applies to tiered kinds, while `size` and `label` behave as before; the icon stays decorative unless `label` is set.

```html
@for (variant of variants; track variant) {
<button type="button" [attr.aria-pressed]="variant === selected" [attr.aria-label]="names[variant]">
  <generic-item-icon kind="chest" [variant]="variant" />
</button>
}
```

Colour must not be the only cue in a picker: the consumer owns the selected state (`aria-pressed`, a check mark) and the accessible names. Highlights and metal rims keep their colour in every variant so the silhouette and outline contrast stay intact in light/dark and arcade/sober.

## AI credits

`kind="ai-token"` renders the 20×20 AI credit token and ignores `tier`. Its four turquoise shades use the chest colour ramps at matching luminance (factor 1); white lettering and highlights remain unchanged. `default` preserves the supplied artwork. Consumers with exhaustive `ItemKind` switches or records must handle `ai-token`.

```html
<generic-item-icon kind="ai-token" variant="azure" [size]="18" label="AI credits" />
<generic-stat label="AI credits" [value]="credits" itemKind="ai-token" />
```

`generic-stat` already renders item artwork at 24px and keeps it decorative beside its label. A standalone token is also decorative unless `label` is set; use a visible credit label rather than colour alone to identify the resource.

## Free tint and shared sprite data

`tint` accepts exactly six hexadecimal digits after `#`, case-insensitively. A valid tint overrides `variant`; missing, malformed, shorthand or alpha values fall back to the named palette. `isItemIconTint(value)` provides the same validation for consumers.

Tintable kinds are the same as `ITEM_ICON_VARIANT_KINDS`. Five RGB shadow/highlight stops keep the selected colour at the middle stop; black and white may merge adjacent stops. Chests retain their metal luminance factors and subtle wood blending. Original gem colours, semantic heart accents, white token details and other untouched artwork stay unchanged. Unsupported kinds ignore tint. Colour must not be the only resource/status cue; accessible labels work as before.

```html
<generic-item-icon kind="shield" [tier]="2" variant="azure" tint="#de4080" label="Shield" />
```

For flat artwork or 3D geometry, import `resolveItemSprite` from `@2026-p4-fe/ui` instead of duplicating tier or palette logic:

```ts
const paths = resolveItemSprite('shield', { tier: 2, variant: 'azure', tint: '#de4080' });
```

The pure resolver returns the same foreground paths as the component, without its rendering-only clip/underlay. `ItemSpriteOptions` describes the options; `resolveItemSpriteName(kind, tier)` exposes the shared sprite key rules. Unknown sprite kinds return an empty string. Existing `applyItemVariant` calls remain compatible and optionally accept tint as a fourth argument. Migrating frontend rendering/3D consumers is a separate consumer change; no backend data contract is added here.

## Migration guide: `ai-token` in `ItemKind`

The release containing `ai-token` extends the exported `ItemKind` union. Existing consumers that use exhaustive `Record<ItemKind, …>` maps or `switch` statements with a `never` fallback must add an `ai-token` case before upgrading; otherwise TypeScript compilation fails. This is a source-level breaking change even though existing icons render as before.

```ts
import type { ItemKind } from '@2026-p4-fe/ui';

declare const existingLabels: Record<Exclude<ItemKind, 'ai-token'>, string>;
const labels: Record<ItemKind, string> = {
  ...existingLabels,
  'ai-token': 'AI credits',
};
```

For exhaustive switches, add `case 'ai-token':` with the appropriate consumer behavior. If the token is not supported in that context, handle it explicitly rather than assuming the union did not change.

## Fractional browser zoom

The rendered SVG adds a same-colour, half-unit stroked copy below the artwork, clipped to its original silhouette with a direct `path()` shape. This avoids fragment URLs and clip IDs, which can fail with `<base href>` or collide across independently bundled library instances. The processed markup is cached by kind, sprite, variant and tint; changing `size` does not regenerate it. The effect is applied after recolouring, including `default`. Exported `ITEM_SPRITES` and `applyItemVariant` remain plain artwork, without the rendering-only underlay.

Seam fill supports the library's `20×20` sprites made of `<path d="…" fill="#rrggbb" />` elements. The colocated test checks every shipped sprite against that contract. Other SVG shapes or fill formats are returned without the seam underlay until the renderer explicitly supports them. A composite path with opposite winding could also change the clip; such artwork needs a separate rendering test before inclusion.

In the showcase's **Economía → Cofres con gema en distintos tamaños**, inspect the default and crimson emerald chests at 80px and 96px. Compare browser zoom at 100% and 110%, in light and dark themes: no thin background-coloured box should surround the gem centre, and the outer silhouette should remain unchanged. Repeat in Safari when available. This manual browser check complements the DOM tests; it is not a new public input.
