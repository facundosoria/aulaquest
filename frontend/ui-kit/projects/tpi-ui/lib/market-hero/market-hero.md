# generic-market-hero

Banner destacado con degradado que abre cada pestaña de la tienda (Vitrina, Subastas, Metas colaborativas). El contenido va en slots, sin una variante por pestaña.

## Cuándo usarlo

- Abrir una pantalla de tienda con un elemento destacado, su valor principal y una acción.

## Alternativas

- [`generic-callout`](../callout/callout.md): un aviso en línea.
- [`generic-countdown-timer`](../countdown-timer/countdown-timer.md) y [`generic-progress`](../progress/progress.md): van dentro del slot `[heroValue]`.

## API

| Nombre      | Tipo                                                                         | Default                          |
| ----------- | ---------------------------------------------------------------------------- | -------------------------------- |
| `tag`       | `string`                                                                     | `''`                             |
| `title`     | `string` (requerido)                                                         | —                                |
| `tone`      | `primary \| secondary \| danger \| gold \| success \| neutral`               | `'primary'`                      |
| `count`     | `number`: cantidad de destacados; los puntos aparecen si es mayor a 1        | `0`                              |
| `index`     | `model<number>`: destacado activo (base 0)                                   | `0`                              |
| `dotsLabel` | `string`                                                                     | `'Elementos destacados'`         |
| `dotLabel`  | `string \| ((index: number, total: number) => string)` (plantilla o función) | `'Destacado {index} de {total}'` |

Slots: `[heroArt]`, `[heroValue]` (precio, cuenta regresiva o progreso), `[heroAction]` y `[heroAside]` (paneles laterales: contenido libre, sin componente propio; en pantallas angostas pasan debajo).

`dotLabel` acepta una plantilla con `{index}` (base 1) y `{total}`, o una función `(index, total) => string` con `index` en base 0 para traducir la etiqueta de cada punto.

## Accesibilidad

- `<section>` nombrado por su título con `aria-labelledby` (landmark `region` implícito).
- Colores y contraste WCAG AA derivados de los pares `--accent-*-fill` / `--on-accent-*` del tema activo (y `--bg-surface-alt` / `--text-primary` en `neutral`), sin hex literales.
- Círculos decorativos con `aria-hidden`.
- Puntos: botones con etiqueta configurable (`dotLabel`), `aria-current` en el activo y anillo de foco con `--focus-ring-*` remapeado al color de texto del banner (`--hero-fg`) para mantener ≥ 3:1 en todos los tonos.
- No rota solo: el consumidor decide si rota (escuchando `index`) y debe ofrecer pausa (WCAG 2.2.2).
- Respeta `prefers-reduced-motion` y `forced-colors`.

## Uso

```html
<generic-market-hero tag="Destacado" title="Espada de fuego" tone="gold" [count]="3" [(index)]="i">
  <span heroValue>1.200 monedas</span>
  <generic-button heroAction>Comprar</generic-button>
  <div heroAside>...paneles...</div>
</generic-market-hero>
```
