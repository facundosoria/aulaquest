# generic-navbar

> **Deprecado.** Ocupa una banda entera arriba de la página. Usá [`generic-sidebar`](../sidebar/sidebar.md) para navegar y [`generic-topbar`](../topbar/topbar.md) para los avisos y la cuenta. Se va a quitar en una próxima versión.

Barra de navegación superior con marca, links principales, toggle de tema y menú móvil.

## Cuándo usarlo

- Barra superior con marca y links.

## Alternativas

- [`generic-sidebar`](../sidebar/sidebar.md): navegación lateral.

## API

| Nombre       | Tipo                    | Default |
| ------------ | ----------------------- | ------- |
| `items`      | `GenericNavItem[]`      | `[]`    |
| `activeId`   | `string \| null`        | `null`  |
| `brandLabel` | `string`                | `''`    |
| `itemClick`  | output `GenericNavItem` | —       |

## Modelo

```ts
interface GenericNavItem {
  id: string;
  label: string;
  href?: string;
  icon?: GenericIconName;
}
```

## Notas de diseño

- El toggle de tema usa `ThemeService` (`inject(ThemeService)`) y llama a `toggle()`; el ícono sol/luna se dibuja en CSS (no existe un ícono `sun`/`moon` en `icon-names.ts`) y refleja el signal `theme()` mediante `computed()`.
- El toggle de apariencia (al lado de la luna) usa `AppearanceService` y llama a `toggle()`; pasa de `arcade` (pixel) a `sober` (plano). El ícono también se dibuja en CSS.
- El menú móvil (hamburguesa) solo es visible por debajo de los 768px (breakpoint por defecto, no había uno definido en la librería). Se cierra automáticamente al hacer click fuera del componente, usando el mismo patrón `inject(ElementRef)` + `@HostListener('document:click', ...)` que `generic-dropdown`.
- Clickear un ítem de navegación cierra el menú móvil además de emitir `itemClick`.

## Proyección de contenido

`[account]` — slot a la derecha, antes de los toggles. Pensado para el perfil / legajo.

Orden a la derecha: cuenta, toggle de tema, toggle de apariencia y (solo en mobile, si hay `items`) la hamburguesa.

`items` es opcional: sin links la barra queda solo con marca, cuenta y modos, que es el uso del mock (la navegación va en un sidebar).

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre                  | Tipo     | Default                   |
| ----------------------- | -------- | ------------------------- |
| `navLabel`              | `string` | `'Principal'`             |
| `mobileNavLabel`        | `string` | `'Principal móvil'`       |
| `lightThemeLabel`       | `string` | `'Cambiar a tema claro'`  |
| `darkThemeLabel`        | `string` | `'Cambiar a tema oscuro'` |
| `soberAppearanceLabel`  | `string` | `'Cambiar a modo sobrio'` |
| `arcadeAppearanceLabel` | `string` | `'Cambiar a modo arcade'` |
| `closeMenuLabel`        | `string` | `'Cerrar menú'`           |
| `openMenuLabel`         | `string` | `'Abrir menú'`            |

## Uso

```html
<generic-navbar
  brandLabel="PiposLibrary"
  [items]="[
    { id: 'home', label: 'Inicio' },
    { id: 'courses', label: 'Cursos' }
  ]"
  activeId="home"
  (itemClick)="navigate($event)"
>
  <button account type="button">412349</button>
</generic-navbar>
```
