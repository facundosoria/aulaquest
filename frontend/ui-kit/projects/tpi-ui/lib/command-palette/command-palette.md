# generic-command-palette

Superficie de búsqueda y ejecución pensada para el teclado, dentro de un [`generic-modal`](../modal/modal.md). Se escribe para filtrar (coincidencia difusa, sin acentos), se mueve con las flechas y `Enter` ejecuta: emite `commandSelected` con el comando y, por defecto, se cierra. No ejecuta nada por sí misma.

## Cuándo usarlo

- Acceso rápido a acciones y navegación en apps con muchas funciones.

## Alternativas

- [`generic-combobox`](../combobox/combobox.md): elegir un valor de un campo de formulario.

## API

| Nombre            | Tipo                        | Default                    |
| ----------------- | --------------------------- | -------------------------- |
| `open`            | `model<boolean>`            | `false`                    |
| `query`           | `model<string>`             | `''` (se limpia al cerrar) |
| `commands`        | `GenericCommand[]`          | `[]`                       |
| `closeOnSelect`   | `boolean`                   | `true`                     |
| `ariaLabel`       | `string`                    | `'Paleta de comandos'`     |
| `placeholder`     | `string`                    | `'Escribí un comando…'`    |
| `emptyLabel`      | `string`                    | `'Sin resultados'`         |
| `closeLabel`      | `string`                    | `'Cerrar'`                 |
| `resultsLabel`    | `(count: number) => string` | `N resultados`             |
| `commandSelected` | output `GenericCommand`     | —                          |

### GenericCommand

| Campo         | Tipo        | Significado                                             |
| ------------- | ----------- | ------------------------------------------------------- |
| `id`          | `string`    | Identificador único                                     |
| `label`       | `string`    | Texto visible y buscable                                |
| `group`       | `string?`   | Encabezado del grupo                                    |
| `description` | `string?`   | Línea secundaria, también buscable                      |
| `keywords`    | `string[]?` | Términos de búsqueda ocultos                            |
| `shortcut`    | `string?`   | Atajo mostrado a la derecha (solo informativo)          |
| `disabled`    | `boolean?`  | Se muestra pero no se ejecuta ni se alcanza con flechas |

Semántica combobox + listbox: el foco queda en el campo y `aria-activedescendant` apunta a la opción activa; flechas, `Home`, `End` y `Enter`; `Escape` cierra (lo resuelve el modal, que además atrapa el foco y lo devuelve al abrir). El conteo de resultados se anuncia a lectores de pantalla. Abrirla con un atajo global (p. ej. `Ctrl+K`) es responsabilidad del host.

## Uso

```html
<generic-command-palette
  [(open)]="paletteOpen"
  [commands]="commands"
  (commandSelected)="run($event)"
/>
```
