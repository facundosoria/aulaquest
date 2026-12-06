# GenericAppShell

`<generic-app-shell>` is the application frame: a 64px navigation rail (icons only while collapsed: each label stays as the item's accessible name, shows in a `generic-tooltip` on hover and focus, and is visible when the rail expands) and a content panel that fills the rest of the frame. There is no header strip: the notifications, messages and account buttons float over the panel's top-right corner, and `[shellHeader]` places page context (such as a `generic-breadcrumb` or title) on the same line next to the actions. The host exposes the header height via `--shell-header-height` (`56px`), which pages can use to offset content below the floating header. Page content goes inside the element. Roles (student, teacher, manager, admin) are not variants: pass a different `items` list for each one.

The rail expands into a floating 224px panel above the content (it never pushes it). It closes with the fold button (`»` / `«`, one persistent element below the logo, at the bottom of the brand area: centred while collapsed and on the right edge while expanded, so it never shares a row with the logo — that keeps keyboard focus and stays first in the tab order in both states), `Escape`, a click outside, or after selecting an item. `expanded` is a two-way `model`.

The active item (`aria-current="page"`) gets a tinted indicator, `--accent-primary-text` for text and icon (`currentColor`) in both collapsed and expanded states, and a decorative accent bar on the rail's outer edge (sharp in arcade, rounded in sober, `Highlight` in forced colors), so the current page is marked by shape and position, not only by colour. `secondaryItems` (such as the help center) sit at the foot of the rail and are set apart by position only, without a divider line (Figma: «sin líneas ni colores»).

## Cuándo usarlo

- El marco de una app con navegación lateral plegable y cuenta arriba a la derecha.

## Alternativas

- [`generic-sidebar`](../sidebar/sidebar.md): solo el riel (y barra inferior en celular), sin encabezado ni panel.
- [`generic-topbar`](../topbar/topbar.md): fila fina de avisos y cuenta junto al sidebar.

## API

| Nombre               | Tipo                       | Default                                                                            |
| -------------------- | -------------------------- | ---------------------------------------------------------------------------------- |
| `items`              | `GenericShellItem[]`       | `[]`                                                                               |
| `secondaryItems`     | `GenericShellItem[]`       | `[]` (grupo inferior)                                                              |
| `activeId`           | `string \| null`           | `null`                                                                             |
| `expanded`           | `boolean` (two-way)        | `false`                                                                            |
| `navLabel`           | `string`                   | `'Navegación principal'`                                                           |
| `expandLabel`        | `string`                   | `'Expandir navegación'`                                                            |
| `collapseLabel`      | `string`                   | `'Plegar navegación'`                                                              |
| `notifications`      | `number \| null`           | `null` (campana sin contador)                                                      |
| `messages`           | `number \| null`           | `null` (botón oculto)                                                              |
| `notificationsLabel` | `string`                   | `'Notificaciones'`                                                                 |
| `messagesLabel`      | `string`                   | `'Mensajes'`                                                                       |
| `unreadLabel`        | `string`                   | `'sin leer'`                                                                       |
| `accountLabel`       | `string`                   | `'Cuenta'` (sin efecto si `account` es `false` o hay `[shellAccount]`)             |
| `accountInitials`    | `string`                   | `''` (ícono de usuario; sin efecto si `account` es `false` o hay `[shellAccount]`) |
| `account`            | `boolean`                  | `true` (`false` oculta el botón por defecto)                                       |
| `nativeNavigation`   | `boolean`                  | `true`                                                                             |
| `itemSelected`       | `output<GenericShellItem>` | —                                                                                  |
| `notificationsClick` | `output<void>`             | — (botón por defecto)                                                              |
| `messagesClick`      | `output<void>`             | — (botón por defecto)                                                              |
| `accountClick`       | `output<void>`             | — (botón por defecto; sin efecto si `account` es `false` o hay `[shellAccount]`)   |

`GenericShellItem` is `{ id, label, icon, href? }`; `icon` must be a `GenericIconName` unless a `genericShellItemIcon` template is projected. An item with `href` is a link; without it, a button. With a client-side router set `[nativeNavigation]="false"` and navigate in the `itemSelected` handler.

## Slots

- `[shellBrand]`: logo in the 64×128 brand area (for example an `<img>` or inline `<svg>`). It is capped at 48px wide (`height: auto` keeps its ratio), so give it a mark that reads at that size.
- `[shellHeader]`: page context (for example a `generic-breadcrumb` or page title) laid out on the left of the header line next to the actions, without reserving a fixed width.
- `[shellActions]`: replaces the default messages and notifications buttons. If your projected actions already include an account menu, pass `[account]="false"` to hide the default account button.
- `[shellAccount]`: replaces the default account (avatar) button. Project a `generic-account-menu` here for the profile menu, or pass `[account]="false"` when no account button is needed (which also leaves `accountLabel`, `accountInitials` and `accountClick` without effect).
- `<ng-template genericShellItemIcon let-item>` (import `GenericShellItemIcon`): replaces the kit icon of every item, primary and secondary, collapsed and expanded. The item is the implicit context, and `icon` then accepts any string. The shell wraps it in `aria-hidden="true"`; the label keeps naming the item.

  ```html
  <generic-app-shell [items]="items">
    <ng-template genericShellItemIcon let-item>
      <svg width="20" height="20"><use [attr.href]="'#nav-' + item.icon" /></svg>
    </ng-template>
  </generic-app-shell>
  ```

- Default slot: the page content. The shell renders no `main` landmark (and the rail is a plain `nav`, not an `aside`): the page content should provide its own `<main>`.

## Contadores del encabezado

Similar to [`generic-topbar`](../topbar/topbar.md), except for the bell: `messages` `null` hides the chat button and `0` shows it without a counter, but the bell is always shown (unlike the topbar, `notifications` `null` does not hide it; the counter only appears for `notifications` > 0). Counts above 99 read "99+" and the unread count is part of the button's accessible name ("Mensajes, 3 sin leer").

## Menú de cuenta (perfil)

The account menu is projected, not built in: the shell only gives it room. The floating header does not clip and sits on the dropdown layer (`--z-dropdown`), above sticky page content such as a sticky `generic-page-header` and above the floating rail (`--z-nav`), so the open panel of a `generic-account-menu` is laid over both. The shell also publishes the actions cluster's measured width and sets `--tpi-page-header-bg` and `--tpi-page-header-inset-end` on its panel, so a `generic-page-header` inside matches the panel and keeps its actions clear of the corner cluster even when `[shellHeader]` is projected. Use its `compact` trigger (avatar only, from `user.avatarUrl` or `user.initials`) for the corner; the non-compact trigger (avatar, name, role, chevron) also fits but covers more of the page. Compose the panel (links, appearance/theme switches, language, logout) from kit components; use a native `generic-select` for the language, because the overlay of a `generic-dropdown` lives outside the menu and its clicks count as outside clicks that close it.

```html
<generic-app-shell [items]="items" [messages]="0" [notifications]="unread()">
  <generic-account-menu shellAccount compact [user]="user" [(open)]="menuOpen">
    <a href="/perfil">Mi perfil</a>
    <generic-button variant="ghost" icon="logout" destructive (click)="logout()"
      >Cerrar sesión</generic-button
    >
  </generic-account-menu>
  <router-outlet />
</generic-app-shell>
```

## Apariencia

Colors, fonts and the focus ring come from the theme tokens, so light/dark and the palettes follow automatically. Sober uses rounded corners and a soft shadow; arcade uses straight corners, a 2px border and the kit's 8-bit shadow.

```html
<generic-app-shell
  [items]="items"
  [secondaryItems]="[{ id: 'help', label: 'Ayuda', icon: 'chat', href: '/ayuda' }]"
  [activeId]="current()"
  [(expanded)]="open"
  accountInitials="NA"
>
  <img shellBrand src="tup.svg" alt="TUP" />
  <router-outlet />
</generic-app-shell>
```

Give the host a height (it fills its parent: `height: 100%`).
