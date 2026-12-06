# GenericAccountMenu

`<generic-account-menu>` is an account disclosure for a top bar. Supply `user` with `name`, `role`, `initials`, and optional `avatarUrl`; project application-owned links or buttons as its content. `open` is a two-way model. Escape closes the panel and restores focus to the trigger; clicking outside closes it. Keep account actions and authentication logic in the consuming app. Set `compact` to show only the avatar (or initials), e.g. inside `generic-topbar`; the name and role stay as the button's accessible name.

## Cuándo usarlo

- Menú de cuenta (perfil, salir) en la barra superior.

## Alternativas

- [`generic-dropdown`](../dropdown/dropdown.md): menú de acciones sobre otra cosa.
- [`generic-topbar`](../topbar/topbar.md): la barra superior donde va, con avisos y mensajes.
