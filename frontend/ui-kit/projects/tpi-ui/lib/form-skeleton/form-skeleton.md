# generic-form-skeleton y generic-steps-skeleton

Esqueletos de carga para pantallas de alta o edición de formularios (`split`, `form`, `editor`, `source`) y tira de pasos para proyectar en el encabezado de página. Reutilizan `.tpi-skeleton` y respetan `prefers-reduced-motion`.

## Cuándo usarlo

- Pantallas completas con estructura conocida (formularios en dos columnas, formulario simple, editor de página HTML o selector de repositorio) mientras llegan los datos iniciales.
- Usá `generic-steps-skeleton` dentro del slot de acciones del encabezado (`actions`) cuando la página cargada muestra pasos arriba.

## Alternativas

- [`generic-skeleton`](../skeleton/skeleton.md): bloques sueltos (`text`, `title`, `avatar`, `card`).
- [`generic-page-loading`](../page-loading/page-loading.md): carga de página sin forma conocida (título y spinner).

## API

### `generic-form-skeleton`

| Nombre        | Tipo                                        | Default  |
| ------------- | ------------------------------------------- | -------- |
| `label`       | `string` (requerido)                        | —        |
| `layout`      | `'split' \| 'form' \| 'editor' \| 'source'` | `'form'` |
| `showSteps`   | `boolean`                                   | `false`  |
| `showActions` | `boolean`                                   | `false`  |
| `steps`       | `number`                                    | `3`      |

### `generic-steps-skeleton`

| Nombre  | Tipo     | Default |
| ------- | -------- | ------- |
| `count` | `number` | `3`     |

## Accesibilidad

- `generic-form-skeleton` monta un único contenedor permanente `role="status"` con `aria-busy="true"`, `aria-live="polite"` y `aria-atomic="true"`, y anuncia `label` una sola vez mediante texto visualmente oculto (`.tpi-sr-only`).
- Todas las formas del esqueleto (y `generic-steps-skeleton` en su host) llevan `aria-hidden="true"`.

## Uso

```html
<generic-page title="Nuevo desafío">
  <generic-steps-skeleton actions [count]="3" />
  <generic-form-skeleton
    layout="split"
    label="Cargando configuración del desafío"
    showSteps
    showActions
  />
</generic-page>
```
