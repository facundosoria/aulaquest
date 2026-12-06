# generic-breadcrumb

Ruta de navegación (trail) para indicar la ubicación actual dentro de una jerarquía de páginas. El último ítem se renderiza como texto no interactivo (página actual); el resto son enlaces clicables.

## Cuándo usarlo

- Indicar dónde está la persona en una jerarquía de páginas.

## Alternativas

- [`generic-back-link`](../back-link/back-link.md): solo volver un nivel.
- [`generic-tabs`](../tabs/tabs.md): cambiar de vista en la misma página.

## API

| Nombre            | Tipo                                                              | Default         |
| ----------------- | ----------------------------------------------------------------- | --------------- |
| `items`           | `GenericBreadcrumbItem[]`                                         | `[]`            |
| `showHome`        | `boolean`                                                         | `false`         |
| `homeLink`        | `string \| UrlTree`                                               | —               |
| `homeQueryParams` | `Params`                                                          | —               |
| `itemClick`       | output `GenericBreadcrumbItem`                                    | —               |
| `homeClick`       | output `void`                                                     | —               |
| `menuItemClick`   | output `{ item, entry }` (entry picked from an item's menu)       | —               |
| `menuLabelPrefix` | `string` (accessible-name prefix when an item has no `menuLabel`) | `'Destinos de'` |

## Modelo

```ts
interface GenericBreadcrumbItem {
  id: string;
  label: string;
  href?: string;
  link?: string | UrlTree;
  queryParams?: Params;
  icon?: GenericIconName;
  /** Sibling destinations. With `menu`, a chevron next to the crumb opens them. */
  menu?: GenericBreadcrumbMenuItem[];
  /** Accessible name of the chevron and its menu, e.g. "Cambiar de curso". Optional. */
  menuLabel?: string;
}

interface GenericBreadcrumbMenuItem {
  id: string;
  label: string;
  link?: string | UrlTree;
  queryParams?: Params;
  /** Colored dot before the text (decorative). */
  dotColor?: string;
  /** Current destination: `aria-current="page"` and a visible check mark. */
  current?: boolean;
  /** Closing entry set apart from the list ("Ver todos mis cursos"). */
  footer?: boolean;
}
```

## Item menu

An item with `menu` keeps its crumb (a link or a button, `itemClick`) and gets a chevron button next to it that opens a menu of sibling destinations (`Inicio › Mis cursos ▾ › Base de Datos I`). Picking an entry emits `menuItemClick` with the item and the entry. Items without `menu` look the same as before.

Accessible name: the chevron and the panel are named by `menuLabel`. When it is missing, both use `"<menuLabelPrefix> <label>"` (default `Destinos de Mis cursos`), so the chevron never shares its name with the crumb and always says it opens destinations. Pass `menuLabel` when the generic fallback is not specific enough ("Cambiar de curso").

The menu follows its item by `id` when `items` is replaced (for example with a `.map()` on every refresh) and closes only when that item disappears. Item and entry `id`s may repeat or contain spaces: the DOM and ARIA ids are built from the position, and the lists are tracked by position. If there is no room at the chevron's start edge the menu lines up with its end edge, and a long list scrolls inside the panel.

The chevron is a `<button>` with `aria-haspopup="menu"`, `aria-expanded` and the name above. Keyboard, as `generic-dropdown`: opening moves focus to the first entry (ArrowUp on the closed chevron opens on the last one); arrows, Home and End move between entries; Escape and Tab close the menu and return focus to the chevron. A click on the chevron while the menu is open closes it. The current entry does not rely on color alone (`aria-current` and a check mark). Entry text aligns to the inline start, so it follows RTL.

## Notas de diseño

Todos los pasos anteriores a la página actual (el "Inicio" y cada ítem, tenga `href` o no) se ven y se comportan igual: color secundario que se aclara al pasar el mouse, y foco visible. Solo la página actual cambia: texto más fuerte y sin enlace.

`showHome` controla si se antepone un primer crumb de "Home". Si es `false`, no se renderiza ningún elemento extra: no existe un botón de home "muerto" sin comportamiento asociado (un bug conocido de la versión anterior en React). El home solo se muestra como botón interactivo cuando `showHome` es `true`, y su click emite `homeClick`. El crumb de home muestra el ícono de casa antes de "Inicio", como en el mockup.

Los crumbs se separan con el ícono `chevron` (›) de `generic-icon`, oculto para lectores de pantalla, así sigue la apariencia (pixel en arcade, trazo en sobrio) y se lee como jerarquía ("Cursos › Programación IV"), igual que en la guía de unificación.

## Textos y accesibilidad

Todo texto leído por lectores de pantalla es configurable. El default está en español
para no cambiar el render actual; una app en otro idioma debe pasar este input.

| Nombre      | Tipo     | Default         |
| ----------- | -------- | --------------- |
| `navLabel`  | `string` | `'Miga de pan'` |
| `homeLabel` | `string` | `'Inicio'`      |

## Uso

```html
<generic-breadcrumb
  [items]="[
    { id: 'courses', label: 'Cursos', href: '/courses' },
    { id: 'angular', label: 'Angular', href: '/courses/angular' },
    { id: 'signals', label: 'Signals' }
  ]"
  [showHome]="true"
  (homeClick)="goHome()"
  (itemClick)="navigate($event)"
/>
```
