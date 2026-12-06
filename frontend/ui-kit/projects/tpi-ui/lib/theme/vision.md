# Paleta para daltonismo (`data-vision`)

Paleta de colores pensada para personas con daltonismo. Se activa con `data-vision="colorblind"` en `<html>` y
quitando el atributo se vuelve a la paleta normal. La declara `theme.css`, así que no hace falta importar nada extra.

```ts
document.documentElement.setAttribute('data-vision', 'colorblind'); // activar
document.documentElement.removeAttribute('data-vision'); // desactivar
```

La app es la que guarda la preferencia y escribe el atributo. En `2026-PIV-TPI-FE` lo hará un `VisionService`, que llega
en una PR aparte de ese repo.

## Qué cambia

Solo los tonos semánticos de éxito y peligro, que en la paleta normal son verde y rojo: el par que confunden la
protanopia y la deuteranopia (cerca del 8 % de los hombres). Éxito pasa a verde azulado (teal) y peligro a rosa
oscuro (coral en dark). El dorado (`--accent-gold`, advertencias y monedas) no cambia.

Éxito no usa azul a propósito: todos los primarios de la librería (arcade, neon y Fabio) son azules o magenta, y
bajo protan/deutan el magenta también se ve azul. Un éxito azul quedaría igual al acento primario.

| Token                                       | Light     | Dark      |
| ------------------------------------------- | --------- | --------- |
| `--accent-success`, `--accent-success-fill` | `#115e59` | `#2dd4bf` |
| `--on-accent-success`                       | `#ffffff` | `#04201c` |
| `--accent-danger`, `--accent-danger-fill`   | `#9f1239` | `#e05a6d` |
| `--on-accent-danger`                        | `#ffffff` | `#1f0309` |
| `--good`                                    | `#115e59` | `#99f6e4` |
| `--urgent`                                  | `#881337` | `#e05a6d` |
| `--badge-success-text`                      | `#0f766e` | `#99f6e4` |
| `--badge-danger-text`                       | `#881337` | `#ea6a7c` |

Los fondos y bordes de los badges acompañan el tono nuevo.

### Primario de arcade claro (paleta electric)

Bajo tritanopia (confusión azul/amarillo) el celeste del primario de arcade claro (`#06659b`) se ve casi
igual al verde azulado de éxito. En modo daltónico ese tema toma el grupo del primario de Fabio:
`--accent-primary`, `--accent-primary-text`, `--accent-primary-fill`, `--on-accent-primary`, `--border-highlight`,
`--focus-glow` y el badge primario (`--badge-bg`, `--badge-text`, `--badge-border`) pasan a `#1d4ed8` y sus tintes, y
éxito/primario sube a 20.4 sin cambiar protan ni deutan. El sidebar es oscuro también en light, así que
`--sidebar-active` toma el celeste de Fabio (`#38bdf8`, 6.83:1 sobre `--sidebar-bg`) y no el primario (`#1d4ed8` ahí
queda en 2.18:1).

Fabio, neon light y dark ya cumplen y el selector los excluye. Neon light se excluye solo cuando su bloque aplica, que
requiere `data-theme='light'` (`:not([data-palette='neon'][data-theme='light'])`): sin `data-theme` se ven los valores
de electric y también este ajuste.

### Primario de arcade oscuro (paleta electric)

Bajo tritanopia el celeste del primario de arcade oscuro (`#38bdf8`) se ve casi igual al verde azulado de éxito
(`#2dd4bf`): ΔE2000 5.6, ΔE76 9.7. En modo daltónico ese tema toma el grupo del primario de Fabio dark: `--accent-primary`,
`--accent-primary-text`, `--accent-primary-fill`, `--border-highlight` y `--sidebar-active` pasan a `#3b82f6` (4.77:1
sobre `--bg-surface`, 5.00:1 sobre `--sidebar-bg`), `--on-accent-primary` a `#0b1220` (5.09:1 sobre el relleno) y el
badge primario a sus tintes. Éxito/primario sube a 18.9 en ΔE2000 (protan 35.6, deutan 28.9).

El texto del badge primario no copia el de Fabio dark (`#93c5fd`), que contra el verde azulado queda en 8.4 bajo
tritanopia: usa el índigo claro `#a5b4fc` (7.29:1 sobre su tinte, 15.1 contra éxito). El primario de Fabio dark y el de
neon dark ya cumplen, así que el selector los excluye (`:not([data-appearance='sober']):not([data-palette='neon'])`).
Fabio dark sí comparte el problema del badge: tiene la misma superficie, el mismo tinte y el mismo verde azulado, así
que su `#93c5fd` también queda en 8.4. Un bloque aparte
(`[data-vision='colorblind'][data-theme='dark'][data-appearance='sober']`) le cambia solo `--badge-text` al mismo
`#a5b4fc`.

Fabio, neon y arcade dark no declaraban `--accent-primary-text`, así que heredaban de `:root` el celeste de electric
(`#0369a1`) en las pestañas seleccionadas y la cinta de unidad, con o sin modo daltónico (en dark, 2.96:1). Ahora cada
tema declara su propio primario como texto: Fabio `#1d4ed8` (6.70:1 sobre `--bg-surface`), Fabio dark `#3b82f6`
(4.77:1; el bloque de Fabio no lleva `data-theme`, así que dark necesita el suyo), neon light `#a21caf` (6.32:1),
arcade dark `#38bdf8` (8.19:1) y neon dark `#e879f9` (7.13:1). `theme-tokens.spec.ts` exige el token en todo bloque
que cambie `--accent-primary`.

## Ejes

Es un eje propio y se combina con los demás: `ThemeService` (claro/oscuro), `AppearanceService` (arcade/Fabio) y
`PaletteService` (acento de arcade). Arcade y Fabio comparten superficies, así que alcanza con una paleta por tema.

Los selectores usan `html:root[data-vision='colorblind']`: el selector de tipo `html` les da más especificidad que las
declaraciones actuales de los mismos tokens semánticos, así que ganan sin depender del orden en `theme.css`. El
selector de la paleta neon es más específico, pero no redefine esos tokens. Si en el futuro otra paleta los redefine,
hay que volver a comprobar la precedencia. Un override de estos tokens en modo daltónico necesita al menos la misma
especificidad para ganar sin depender del orden.

El bloque light no lleva `data-theme`, así que también aplica en dark salvo lo que el bloque dark redefine. Por eso
los dos bloques deben declarar los mismos tokens; un spec lo verifica.

Un acento personalizado de `AccentService` puede ser cualquier color, así que con ese acento no se podría garantizar
la distinción. Por eso `AccentService` no lo aplica mientras `data-vision="colorblind"` esté en `<html>`: se ve el
primario del tema y el color elegido sigue guardado para cuando se quite el atributo.

## Verificación

- **Distinción**: simulación de Machado (2009, severidad 1), ΔE CIE76. Entre éxito, peligro, dorado y todos los
  primarios de la librería, el par más cercano queda en ΔE ≥ 24 en light y ≥ 30 en dark, para protan y deutan. En
  la paleta normal clara, éxito/peligro cae a 9. Para tritanopia el par más cercano queda en ΔE ≥ 17 en light (con
  el primario de arcade claro y el texto del primario de Fabio y neon light de arriba) y ≥ 24 en dark (dorado/neon;
  éxito/primario de arcade oscuro queda en 28.7). En ΔE2000, la métrica de la auditoría del frontend, éxito/primario
  queda en 13.7 o más en todos los temas para los tres tipos.
- **Contraste** (WCAG AA): cada par de texto llega a 4.5:1 o más. Los valores están comentados por línea en
  `theme.css`.

El color nunca es la única señal: los estados igual llevan texto o icono (WCAG 1.4.1). Esta paleta es un refuerzo.
