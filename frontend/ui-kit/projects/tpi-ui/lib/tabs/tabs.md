# generic-tabs

Tira de navegación por pestañas (tab strip). Solo renderiza el header/selección — el contenido del panel lo maneja la app consumidora según el `id` activo.

## Cuándo usarlo

- Cambiar entre vistas de la misma página.

## Alternativas

- [`generic-segmented`](../segmented/segmented.md): un filtro chico.
- [`generic-stepper`](../stepper/stepper.md): pasos con orden.

## API

| Nombre      | Tipo                       | Default             |
| ----------- | -------------------------- | ------------------- |
| `tabs`      | `GenericTabItem[]`         | `[]`                |
| `align`     | `'start' \| 'center'`      | `'start'`           |
| `level`     | `'primary' \| 'secondary'` | `'primary'`         |
| `variant`   | `'underline' \| 'buttons'` | `'underline'`       |
| `label`     | `string`                   | `''`                |
| `activeId`  | `string` (model)           | `''`                |
| `idPrefix`  | `string`                   | Unique per instance |
| `tabChange` | output `GenericTabItem`    | —                   |

`align="center"` centers the tab row (`justify-content: center`). El tipo se exporta como `GenericTabsAlign`.

## Dos niveles

`level` elige el nivel de la tira (tipo `GenericTabsLevel`, también lo usa `generic-nav-tabs`):

- `'primary'` (default): la navegación de la página. Pestañas subrayadas, con la regla debajo de la tira.
- `'secondary'`: las subpestañas dentro de una pestaña del primer nivel (Figma «Sistema», `Tab` con `nivel=sub`). Más chicas (`--fs-small`, unos 34px de alto) y sin regla debajo; la activa lleva fondo `--bg-surface` y borde `--text-muted` en lugar del subrayado. El borde es lo que marca la selección con 3:1 de contraste (WCAG 1.4.11): dentro de una tarjeta del mismo color, el fondo no se distingue.

Según la guía «E11. Pestañas» de Figma: el primer nivel va centrado en la fila del título y el segundo a la izquierda, dentro del contenido, debajo del primero. Máximo dos niveles y una sola pestaña activa por nivel.

Con dos tiras en la misma pantalla, dale a cada una su nombre con `label` (queda como `aria-label` del `tablist`) para que un lector de pantalla las distinga.

## Variante `buttons`

`variant="buttons"` dibuja la tira como botones con borde de ancho igual que ocupan toda la fila; el seleccionado se rellena con el color primario (`--accent-primary-fill` / `--on-accent-primary`). Pensada para elegir entre pocas formas de hacer algo dentro de un panel (por ejemplo «Agregar preguntas»). El tipo se exporta como `GenericTabsVariant`. El rol `tablist`/`tab`, `aria-selected` y la navegación con flechas no cambian. Combinaciones: `variant="buttons"` no está pensada para combinarse con `level="secondary"` — ambas reglas pisan el fondo y el borde de la tab activa y gana la que se cargue última, así que el resultado no está definido; usá `level="primary"` (default). Con `align="center"` no cambia nada: los botones ocupan toda la fila (`flex: 1 1 0`), no hay espacio libre que centrar.

## Estilo de la tab activa

La tab activa usa `color: var(--text-primary)` y `font-weight: 700`; el acento solo marca el subrayado, así que un acento elegido por la persona nunca baja el contraste de la etiqueta. Cumple AA contra `--bg-app` y `--bg-surface` (ver `tabs-contrast.spec.ts`). En el nivel `secondary` la activa mantiene el mismo color y peso, y cambia el subrayado por el fondo y el borde. La variante pills conserva su propio estilo activo.

## `GenericTabItem`

```ts
interface GenericTabItem {
  id: string;
  label: string;
  disabled?: boolean;
  icon?: GenericIconName;
}
```

## Accesibilidad

- `role="tablist"` en el contenedor, `role="tab"` + `aria-selected` + `tabindex` en cada botón.
- Navegación con flechas Izquierda/Derecha entre tabs habilitadas, a partir de la tab que tiene el foco. Inicio/Fin saltan a la primera y a la última.
- Tabs deshabilitadas usan `aria-disabled` y no reciben foco por teclado ni click.
- Cada tab recibe `id="{idPrefix}-tab-{tabId}"` y `aria-controls="{idPrefix}-panel-{tabId}"`. La app debe renderizar el panel correspondiente con `role="tabpanel"`, `aria-labelledby` apuntando al ID del tab y `tabindex="0"`.

## Sin contador

El estándar del kit es **pestañas sin número**: se ven más limpias y se leen igual en todas las pantallas. El campo `count` se mantiene por compatibilidad con quien ya lo usa, pero no lo uses en pantallas nuevas.

## Uso

```html
<generic-tabs
  idPrefix="account"
  [tabs]="[{ id: 'overview', label: 'Resumen' }, { id: 'stats', label: 'Estadísticas', icon: 'trophy' }]"
  [(activeId)]="activeTab"
  (tabChange)="onTabChange($event)"
/>
<section
  id="account-panel-overview"
  role="tabpanel"
  aria-labelledby="account-tab-overview"
  tabindex="0"
>
  Contenido del panel
</section>
```
