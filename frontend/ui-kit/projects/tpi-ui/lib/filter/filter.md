# generic-filter

Botón de filtro que abre un panel de filtros y achica una lista. El circulito cuenta cuántas opciones están marcadas.

## Cuándo usarlo

- Filtrar un listado por varios grupos (curso y estado, por ejemplo) sin ocupar la barra con un control por grupo.

## Alternativas

- [`generic-filter-chips`](../filter-chips/filter-chips.md): las opciones se ven siempre, en fila.
- [`generic-select`](../select/select.md): un solo valor de formulario.
- [`generic-search-field`](../search-field/search-field.md): buscar por texto.

## API

| Nombre            | Tipo                                         | Default                                                                        |
| ----------------- | -------------------------------------------- | ------------------------------------------------------------------------------ |
| `label`           | `string`                                     | `'Filtros'`                                                                    |
| `showLabel`       | `boolean`                                    | `false`                                                                        |
| `variant`         | `'default' \| 'button'`                      | `'default'`                                                                    |
| `panelClass`      | `string \| string[]`                         | `''`                                                                           |
| `groups`          | `GenericFilterGroup[]`                       | `[]`                                                                           |
| `value`           | `GenericFilterSelection` (model)             | `{}`                                                                           |
| `items`           | `readonly T[]`                               | `[]`                                                                           |
| `read`            | `(item, key) => string \| readonly string[]` | propiedad propia                                                               |
| `clearLabel`      | `string`                                     | `'Limpiar'`                                                                    |
| `emptyLabel`      | `string`                                     | `'No hay filtros'`                                                             |
| `unreadableLabel` | `string`                                     | `'No se pudo aplicar este filtro: los datos no tienen un formato compatible.'` |
| `disabled`        | `boolean`                                    | `false`                                                                        |
| `open`            | `boolean` (model)                            | `false`                                                                        |
| `appliedCount`    | solo lectura                                 | —                                                                              |
| `filtered`        | solo lectura, `readonly T[]`                 | —                                                                              |

Cada grupo tiene `key`, `label` y `options` (`value`, `label`, `disabled` opcional). `value` guarda las opciones marcadas por `key`. Un grupo vacío no filtra. Entre grupos se exige que el ítem cumpla todos; dentro de un grupo alcanza con una opción.

`filtered` es el resultado de las opciones declaradas que están marcadas. Sin ninguna, devuelve la misma lista que `items`. Un valor guardado en `value` que no está en las opciones del grupo se conserva (no se pierde al tildar otra), pero no cuenta en el círculo ni filtra: el panel no lo puede mostrar. `Limpiar` lo borra junto con el resto.

El lector por defecto toma la propiedad `key` del ítem si es texto, número (salvo `NaN`), booleano o una lista de esos, y la compara como texto. Un objeto, una fecha o `null` no coinciden. Si el campo no tiene esa forma, pasá `[read]`; si no, al marcar una opción la lista puede quedar vacía. En desarrollo, la primera vez que aparece un campo ilegible se avisa en la consola.

El circulito usa el relleno de peligro y el color de texto que ese relleno pide, así se lee en todos los temas. No aparece cuando el conteo es 0. El nombre accesible del botón es `label` y, si hay filtros, también el número.

Por defecto el botón muestra solo el ícono. Con `showLabel` muestra `label` al lado y pasa a medir 38 px, con el mismo borde y fondo que [`generic-select`](../select/select.md), para alinearse con los controles de su fila. El nombre accesible no cambia (ya coincide con el texto visible) y el círculo del conteo sigue en la esquina.

Con `variant="button"` el disparador es el botón "Filtros" del diseño: siempre muestra `label` (no hace falta `showLabel`, y `showLabel=false` se ignora). En Sober tiene fondo transparente, borde del control, texto en semibold y ícono de 20 px; en Arcade conserva el aspecto del botón con etiqueta. En las dos lleva una flecha de 16 px que gira 180° al abrir el panel (sin animación con `prefers-reduced-motion`). El conteo va **dentro** del botón, en un círculo de 20 px de color primario entre la etiqueta y la flecha (con 10 o más opciones marcadas muestra `9+`, así el círculo y el ancho del botón no cambian; el número real queda en el nombre accesible); sin filtros activos ese lugar queda reservado con una copia invisible de `9+`, del mismo tamaño de texto que el conteo real. Así el botón mide 38 px de alto y no cambia de ancho cuando aparece el número, ni con otro tamaño de texto o de fuente: el conteo es un círculo de 20 px y, si el texto es más grande, se estira como una píldora. El conteo sigue oculto a lectores de pantalla y el nombre accesible lo incluye (`label, N`). En la variante, el alto de 38 px, el relleno y el fondo ya no dependen de variables que solo existen dentro de los controles de formulario.

## Estilar el panel

El panel de filtros cuelga de `<body>`, fuera del componente, así que no se puede estilar desde la
pantalla con una regla común. `panelClass` le agrega una clase, y con ella solo ese filtro cambia
(los demás de la app no). Sin `panelClass` el panel no cambia.

La clase se define en una hoja de estilos global (por ejemplo, `styles.css`) o en un componente con
`ViewEncapsulation.None`. En el `.css` de un componente con el encapsulado por defecto la regla no
aplica y no hay ningún error: el panel lo crea la plantilla del popover y no lleva el atributo del
componente de la pantalla.

Además de las variables del panel de [`generic-popover`](../popover/popover.md) (`--tpi-menu-surface`
y `--tpi-popover-shadow`), el filtro lee estas, que se definen en la misma clase:

| Variable                     | Qué cambia                      | Por defecto       |
| ---------------------------- | ------------------------------- | ----------------- |
| `--tpi-filter-panel-padding` | Relleno del panel               | `12px`            |
| `--tpi-filter-panel-gap`     | Espacio entre grupos            | `12px`            |
| `--tpi-filter-title-color`   | Color del título de cada grupo  | `inherit`         |
| `--tpi-filter-title-size`    | Tamaño del título de cada grupo | `var(--fs-small)` |
| `--tpi-filter-title-weight`  | Peso del título de cada grupo   | `700`             |
| `--tpi-filter-options-gap`   | Espacio entre las opciones      | `8px`             |

Las casillas y las filas (tamaño de la caja, borde, relleno de cada fila) no tienen variable: con la
clase se apuntan con selectores comunes, por ejemplo `.mochila-panel .tpi-check-box { ... }`.

```css
.mochila-panel {
  --tpi-menu-surface: #fff;
  --tpi-popover-shadow: 0 8px 24px color-mix(in srgb, black 16%, transparent);
  --tpi-filter-title-color: var(--tpi-text-secondary);
  --tpi-filter-title-size: 12px;
  --tpi-filter-title-weight: 400;
}

:root[data-theme='dark'] .mochila-panel {
  --tpi-menu-surface: var(--bg-app);
}
```

```html
<generic-filter label="Filtros" panelClass="mochila-panel" [groups]="groups" [(value)]="filters" />
```

## Teclado

El botón abre y cierra el panel. Al abrirlo elige el lado con más lugar visible en ese momento, también si lo abre otro componente con `open`. Arriba de la mitad, hacia abajo; abajo, hacia arriba. Mientras sigue abierto no cambia de lado. Tab entra a las casillas, Escape cierra y devuelve el foco al botón. Limpiar saca la selección, deja el panel abierto y pasa el foco a una casilla; sin nada que limpiar queda deshabilitado. Una opción deshabilitada que ya estaba marcada se puede destildar y el foco se mueve antes de que la casilla se bloquee, así el panel no se cierra. No se puede volver a marcar.

## Uso

```html
<generic-filter #roster label="Filtros" [groups]="groups" [items]="people" [(value)]="filters" />
@for (person of roster.filtered(); track person.id) {
<p>{{ person.name }}</p>
}
```

```ts
readonly filters = signal<GenericFilterSelection>({});
readonly groups: readonly GenericFilterGroup[] = [
  {
    key: 'course',
    label: 'Curso',
    options: [
      { value: 'iv', label: 'Programación IV' },
      { value: 'msi', label: 'MSI' },
    ],
  },
];
```
