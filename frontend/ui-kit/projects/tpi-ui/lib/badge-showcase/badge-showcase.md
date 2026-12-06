# generic-badge-showcase

Galería en grilla de insignias de logro obtenidas/no obtenidas. **No confundir con `<generic-badge>`**: ese componente es un átomo de UI genérico (etiqueta pequeña con tono), mientras que `generic-badge-showcase` es un concepto de dominio para gamificación (logros/achievements) y usa un modelo de datos propio (`GenericAchievementBadge`), sin relación con `GenericBadge`.

`badgeClick` se emite al hacer click en cualquier insignia (obtenida o no) cuando `interactive` es `true`, útil para mostrar un popover/tooltip de detalle en la app consumidora.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Galería de logros obtenidos y pendientes.

## Alternativas

- [`generic-badge`](../badge/badge.md): una etiqueta de estado.

## API

| Nombre        | Tipo                             | Default       |
| ------------- | -------------------------------- | ------------- |
| `badges`      | `GenericAchievementBadge[]`      | `[]`          |
| `interactive` | `boolean`                        | `true`        |
| `earnedLabel` | `string`                         | `'Obtenida'`  |
| `lockedLabel` | `string`                         | `'Bloqueada'` |
| `badgeLabel`  | `string`                         | `'Insignia'`  |
| `badgeClick`  | output `GenericAchievementBadge` | —             |

## Modelo

```ts
export interface GenericAchievementBadge {
  id: string;
  label: string;
  imageUrl?: string; // arte propio (imagen); reemplaza a `art` si está definido
  imageAlt?: string; // texto alternativo de la imagen; vacío = decorativa
  art?: InsigniaKind; // arte pixel de generic-insignia-icon (fallback)
  iconName?: GenericIconName; // @deprecated: solo se usa si falta `art`
  color?: string; // color base del arte (default: acento primario)
  earned: boolean;
  description?: string;
}
```

## Accesibilidad

- **`interactive` (default)**: cada tile es un `<button>` real y enfocable. Su nombre accesible es `"{badgeLabel}: {label}, {estado}"` (p. ej. `"Insignia: Pionero, obtenida"`), con el estado tomado de `earnedLabel`/`lockedLabel` en minúsculas. La `description` no va en el `aria-label`: se expone con `aria-describedby` apuntando a un id único y estable por instancia.
- **`interactive = false`**: se renderiza un `<ul role="list">` con un `<li>` por insignia, sin tab stops ni cursor de puntero, y `badgeClick` nunca se emite. El nombre sale del contenido visible (label, descripción y estado).
- Todo texto visible o accesible se puede sobrescribir con `earnedLabel`, `lockedLabel` y `badgeLabel` (i18n).

Las insignias no obtenidas se muestran atenuadas y en escala de grises, también con `imageUrl`. La imagen es decorativa por defecto (`alt=""`); con `imageAlt` se expone como texto alternativo en la lista de solo lectura. En modo interactivo el nombre del botón sigue siendo el `aria-label` y el estado "bloqueada" lo comunica el chip de texto, no solo el color.

El arte lo dibuja `generic-insignia-icon` (set de insignias). Los íconos del mercado (`generic-item-icon`) son otro set y no se usan acá.

## Uso

```html
<generic-badge-showcase [badges]="achievements" (badgeClick)="onBadgeClick($event)" />
```

```ts
achievements: GenericAchievementBadge[] = [
  { id: 'perfect', label: 'Sección perfecta', art: 'shield', earned: true },
  { id: 'xp-bronze', label: 'Hito de XP · Bronce', art: 'trophy', color: '#b87333', earned: false, description: 'Alcanzá el primer umbral de XP del curso.' },
];
```
