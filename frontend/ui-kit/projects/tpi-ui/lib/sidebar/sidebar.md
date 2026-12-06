# GenericSidebar

`<generic-sidebar>` renders a labelled icon rail on desktop and a bottom navigation bar on narrow screens. It accepts `items`, `secondaryItems`, `activeId`, and `navLabel`. Each item needs `{ id, path, label, icon }` and may have `count`. A `[sidebarBrand]` element can be projected into the rail. Native anchors retain ordinary navigation by default; `itemClick` also emits the selected item. For a client-side router, set `[nativeNavigation]="false"` and navigate in the `itemClick` handler so the browser does not reload the page.

Set `activeId` to the ID of the current destination so its link has `aria-current="page"`. Ensure the page reserves space for the mobile bottom bar.

Counts are appended to link accessible names so assistive technology announces them.

## Cuándo usarlo

- Navegación lateral principal (barra inferior en celular).

## Alternativas

- [`generic-tabs`](../tabs/tabs.md): secciones dentro de una misma página.
