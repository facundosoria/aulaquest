# generic-button

Botón con las variantes del rediseño: `primary` para la acción principal, `secondary`, `ghost` y `quiet` para las secundarias, y `gold`, `success` y `danger` para casos puntuales. En arcade tiene el relieve inferior del mock. `iconOnly` lo hace cuadrado (pasale `ariaLabel`).

## Cuándo usarlo

- Cualquier acción: guardar, crear, cancelar, borrar.

## Alternativas

- [`genericIconButton`](../icon-button/icon-button.md): un botón cuadrado sin variante.
- [`generic-dropdown`](../dropdown/dropdown.md): varias acciones agrupadas.
- [`generic-import-button`](../import-button/import-button.md): elegir archivos.

## API

| Nombre            | Tipo                                                                                                            | Default                                      |
| ----------------- | --------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| `variant`         | `primary \| secondary \| gold \| success \| danger \| ghost \| quiet \| scene \| scene-success \| scene-danger` | `'primary'`                                  |
| `size`            | `sm \| md \| lg`                                                                                                | `'md'`                                       |
| `type`            | `'button' \| 'submit'`                                                                                          | `'button'`                                   |
| `disabled`        | `boolean`                                                                                                       | `false`                                      |
| `icon`            | `GenericIconName                                                                                                | undefined` (icono decorativo junto al texto) | `undefined` |
| `iconPosition`    | `'start'                                                                                                        | 'end'`                                       | `'start'`   |
| `iconOnly`        | `boolean`                                                                                                       | `false`                                      |
| `block`           | `boolean`                                                                                                       | `false`                                      |
| `ariaLabel`       | `string \| undefined`                                                                                           | `undefined`                                  |
| `ariaExpanded`    | `boolean \| null`                                                                                               | `null`                                       |
| `ariaControls`    | `string \| null`                                                                                                | `null`                                       |
| `ariaDescribedBy` | `string \| null`                                                                                                | `null`                                       |
| `busy`            | `boolean`                                                                                                       | `false`                                      |
| `pressed`         | `boolean \| null`                                                                                               | `null`                                       |

## Uso

```html
<generic-button variant="primary" (click)="save()">Guardar</generic-button>
<generic-button variant="ghost" size="sm">Cancelar</generic-button>
```

## Variantes de escena (arcade)

`scene`, `scene-success` y `scene-danger` son los botones de la pantalla de juego: fondo oscuro de escena, borde y texto del color de la variante y esquinas rectas. Usan los tokens fijos `--arcade-palette-*` (celeste, verde y rojo), así que se ven igual en tema claro u oscuro y en arcade o sobrio. Sirven para botones de decisión dentro de carteles y del HUD; en el resto de la app usá las variantes normales. El texto de cada una llega a 4.5:1 sobre el fondo de escena, también al pasar el mouse.

```html
<generic-button variant="scene-success">Aceptar</generic-button>
<generic-button variant="scene-danger">Rechazar</generic-button>
```

## Ocupado y presionado

`busy` marca una acción asíncrona en curso: muestra un spinner, expone `aria-busy="true"` y bloquea la activación (clic, Enter, Espacio y envío del formulario). El botón no queda `disabled`, así que conserva el foco. `pressed` expone `aria-pressed` para botones de alternancia; con `null` (por defecto) el atributo no se renderiza y `false` se renderiza como `aria-pressed="false"`.

```html
<generic-button [busy]="saving()" (click)="save()">Guardar</generic-button>
<generic-button variant="ghost" [pressed]="bold()" (click)="bold.set(!bold())"
  >Negrita</generic-button
>
```

## Mostrar y ocultar contenido

Para un botón que abre o cierra contenido en la misma página ("Ver detalle" / "Ocultar detalle", filas expandibles, paneles de filtros) pasale `ariaExpanded` con el estado actual y `ariaControls` con el `id` del contenido. El botón solo expone el estado: el texto lo cambia quien lo usa.

```html
<generic-button
  variant="ghost"
  size="sm"
  [ariaExpanded]="open()"
  ariaControls="detalle-semana-1"
  (click)="open.set(!open())"
>
  {{ open() ? 'Ocultar detalle' : 'Ver detalle' }}
</generic-button>
@if (open()) {
<section id="detalle-semana-1">…</section>
}
```

Con `null` (el valor por defecto) el atributo no se renderiza. `false` sí se renderiza como `aria-expanded="false"`. La directiva `genericButton` no necesita estos inputs: el `<button>` o `<a>` es del consumidor y ya puede llevar sus propios `aria-*`.

## Explicar por qué está deshabilitado

Si el botón queda deshabilitado por un motivo que se muestra en pantalla ("Se está preparando el repositorio…"), pasale a `ariaDescribedBy` el `id` de ese texto. El atributo va al `<button>` nativo; puesto en el host `<generic-button>` no llega. Acepta varios `id` separados por espacios, y con `null` (el valor por defecto) no se renderiza.

```html
<generic-button [disabled]="provisioning()" ariaDescribedBy="save-hint">Guardar</generic-button>
@if (provisioning()) {
<span id="save-hint">Se está preparando el repositorio…</span>
}
```

Un `<button disabled>` nativo sale del orden de tabulación, así que el lector de pantalla lee el motivo al recorrer la página, no al tabular. Dejá el texto visible al lado del botón para que también lo vea quien no usa lector.

## Mover el foco

`focus(options?: FocusOptions)` pone el foco en el `<button>` nativo. Usalo con un `viewChild(GenericButton)` en vez de buscar el `<button>` dentro del componente: el markup interno puede cambiar.

```ts
private readonly next = viewChild.required(GenericButton);
// …
this.next().focus({ preventScroll: true });
```

## `genericButton` — para navegar

`<generic-button>` siempre renderiza un `<button>`. Para **navegar** hace falta un link de verdad, así que
existe la directiva `GenericButtonStyle`, que le da el aspecto del botón a un `<button>` o `<a>` nativo:

```html
<a genericButton variant="secondary" routerLink="/mis-cursos">Ver mis cursos</a>
<a genericButton variant="link" href="/terminos">Términos</a>
```

Como el elemento es del consumidor, `routerLink` funciona solo y el kit no depende del router.

| Nombre        | Tipo                                                                          | Default     |
| ------------- | ----------------------------------------------------------------------------- | ----------- |
| `variant`     | `primary \| secondary \| gold \| success \| danger \| ghost \| quiet \| link` | `'primary'` |
| `size`        | `sm \| md \| lg`                                                              | `'md'`      |
| `iconOnly`    | `boolean`                                                                     | `false`     |
| `block`       | `boolean`                                                                     | `false`     |
| `destructive` | `boolean`                                                                     | `false`     |

### Por qué no un input `href` en `<generic-button>`

Si el kit renderizara el `<a>`, el consumidor no podría ponerle `routerLink` y toda navegación interna
sería una recarga de página completa. Y envolver un `<generic-button>` en un `<a>` es inválido: un link no
puede contener contenido interactivo.

### Deshabilitado

La directiva es **solo de estilo**: no tiene input `disabled`, porque en un `<a>` ese atributo no existe.

- En un `<button>`: usá el `disabled` nativo.
- En un `<a>`: sacale el `href` (o el `routerLink`) y poné `aria-disabled="true"`. `aria-disabled` por sí
  solo no impide que el link se active.

## Contraste

El texto de cada variante con relleno usa su token `--on-accent-<variante>` (nunca un color fijo) y llega a
WCAG AA (4.5:1) en los cuatro temas y en la paleta neon, también en hover. Todas las variantes con relleno
hacen hover igual, con `filter: brightness(1.08)`, que aclara el relleno y baja el contraste del texto
blanco. En claro el texto es blanco sobre un relleno oscuro; en oscuro el relleno se mantiene vivo y el
texto pasa a casi negro, para que el botón no se pierda contra el fondo.

`button-contrast.spec.ts` es la fuente de verdad: lee los tokens de `theme.css`, falla si algún par baja de
4.5:1 (normal u hover) y falla si alguna variante hace hover de otra forma en `kit.css`. Un acento elegido con
`AccentService` calcula su propio `--on-accent-primary` (ver `theme/accent.md`).
