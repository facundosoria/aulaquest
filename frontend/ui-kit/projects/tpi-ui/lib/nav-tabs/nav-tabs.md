# generic-nav-tabs

Page navigation using real anchors, distinct from GenericTabs in-page panels.

| Input    | Default  | Meaning                                                                             |
| -------- | -------- | ----------------------------------------------------------------------------------- |
| items    | []       | GenericNavTabItem[]: id, label, href, optional link/queryParams/disabled/icon/count |
| activeId | empty    | Current page identifier; when empty, derived from the router                        |
| navLabel | required | Navigation landmark name                                                            |
| align    | start    | start or center                                                                     |
| level    | primary  | primary (page navigation) or secondary (smaller sub-tabs, see GenericTabs)          |

`level="secondary"` draws the second navigation level (Figma `Tab` with `nivel=sub`): smaller, no rule under the strip, and the current link filled and outlined instead of underlined. Give the sub strip its own `navLabel` so the two navigation landmarks are told apart.

Router links: give an item `link` (a path or a `UrlTree`, with optional `queryParams`) and it renders with `routerLink`, so navigation stays inside the app. `link` wins over `href`, which is still required and acts as the fallback. When `activeId` is omitted the active tab comes from the router: the items whose `link` matches the current URL are candidates and the longest link wins (then the one with more query params), so `/shop` and `/shop/orders` do not both look current. The active link gets `aria-current="page"`. A custom `genericNavTabLink` template still takes precedence and receives the derived `active`.

```html
<generic-nav-tabs
  navLabel="Sections"
  [items]="[
    { id: 'shop', label: 'Shop', href: '/shop', link: '/shop' },
    { id: 'orders', label: 'Orders', href: '/shop/orders', link: '/shop/orders' },
  ]"
/>
```

Disabled items are noninteractive text. All enabled links remain in the normal Tab order; native open/copy-link actions are retained. Import GenericNavTabLink to supply an optional typed link template with RouterLink. The template receives the item as its implicit value and active as a boolean, and must render a real anchor with aria-current.

[Router integration example](../../../../docs/marketplace-ui-capabilities.md#navigation-with-angular-router).
