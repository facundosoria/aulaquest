# @2026-p4-fe/ui · Catálogo de componentes

Guía para elegir componente según **lo que querés mostrar**. Cada nombre lleva a su ficha (`.md`), donde están los inputs, outputs y ejemplos.

Todo se importa desde un único punto de entrada:

```typescript
import { GenericButton, GenericBadge } from '@2026-p4-fe/ui';
```

Los componentes son standalone: agregalos al `imports` del componente que los usa. Los selectores empiezan con `generic-` (por ejemplo `<generic-button>`).

Para verlos en vivo, con los cuatro estilos (arcade/sobrio × claro/oscuro), corré `npm run showcase` en el repo de la librería.

---

## Componentes genéricos

Sirven para cualquier pantalla.

### Acciones

| Quiero…                                                  | Usá                                                           | En vez de                                                    |
| -------------------------------------------------------- | ------------------------------------------------------------- | ------------------------------------------------------------ |
| Un botón de acción (principal, secundaria)               | [`generic-button`](lib/button/button.md)                      | un `<button>` con clases a mano                              |
| Un botón cuadrado con solo un ícono                      | [`genericIconButton`](lib/icon-button/icon-button.md)         | `generic-button [iconOnly]` si no necesita variante de color |
| Un menú de acciones (⋮, "Más acciones")                  | [`generic-dropdown`](lib/dropdown/dropdown.md)                | `generic-select`, que es para formularios                    |
| Elegir archivos del disco                                | [`generic-import-button`](lib/import-button/import-button.md) | `generic-file-modal` si querés arrastrar y soltar            |
| Un link "Volver" arriba del título                       | [`generic-back-link`](lib/back-link/back-link.md)             |                                                              |
| El encabezado de una pantalla (volver, título, acciones) | [`generic-page-header`](lib/page-header/page-header.md)       | un encabezado escrito a mano en cada pantalla                |

### Estado y etiquetas

| Quiero…                                             | Usá                                                     | En vez de   |
| --------------------------------------------------- | ------------------------------------------------------- | ----------- |
| Una etiqueta chica de estado ("Activo", "Borrador") | [`generic-badge`](lib/badge/badge.md)                   |             |
| Un ícono de estado (info, éxito, aviso, error)      | [`generic-status-icon`](lib/status-icon/status-icon.md) |             |
| Una persona (foto o iniciales)                      | [`generic-avatar`](lib/avatar/avatar.md)                |             |
| Un ícono del set del kit                            | [`generic-icon`](lib/icon/icon.md)                      | SVG sueltos |
| Calificación con estrellas                          | [`generic-star-rating`](lib/star-rating/star-rating.md) |             |

### Avisos y feedback

| Quiero…                                         | Usá                                                    | En vez de                                           |
| ----------------------------------------------- | ------------------------------------------------------ | --------------------------------------------------- |
| Un aviso fijo dentro de la página (nota, error) | [`generic-callout`](lib/callout/callout.md)            | un toast, que desaparece                            |
| Un aviso temporal en la esquina ("Guardado")    | [`generic-toast`](lib/toast/toast.md) + `ToastService` | un callout, que queda fijo                          |
| Una ayuda corta al pasar el mouse o con foco    | [`generic-tooltip`](lib/tooltip/tooltip.md)            | `generic-popover`, que acepta contenido interactivo |

### Formularios

| Quiero…                                      | Usá                                                                 | En vez de                       |
| -------------------------------------------- | ------------------------------------------------------------------- | ------------------------------- |
| Texto de una línea                           | [`generic-input`](lib/input/input.md)                               |                                 |
| Etiqueta, ayuda y error en un control nativo | [`generic-form-field`](lib/form-field/form-field.md)                |                                 |
| Usar los controles con Signal Forms          | [Signal Forms](lib/forms/signal-forms.md)                           |                                 |
| Texto largo                                  | [`generic-textarea`](lib/textarea/textarea.md)                      |                                 |
| Elegir de una lista en un formulario         | [`generic-select`](lib/select/select.md)                            | `generic-dropdown` (acciones)   |
| Un filtro compacto en una barra              | [`generic-combobox`](lib/combobox/combobox.md)                      | `generic-select`                |
| Texto con menciones (@persona)               | [`generic-mention-input`](lib/mention-input/mention-input.md)       | `generic-textarea`              |
| Texto en Markdown con vista previa           | [`generic-markdown-editor`](lib/markdown-editor/markdown-editor.md) | `generic-textarea`              |
| Etiquetas quitables, con sugerencias         | [`generic-tag-input`](lib/tag-input/tag-input.md)                   | `generic-input`                 |
| Buscar                                       | [`generic-search-field`](lib/search-field/search-field.md)          | `generic-input`                 |
| Una hora (24 h)                              | [`generic-time-field`](lib/time-field/time-field.md)                | `<input type="time">`           |
| Una fecha (dd/mm/aaaa)                       | [`generic-date-field`](lib/date-field/date-field.md)                | `<input type="date">`           |
| Fecha y hora (24 h)                          | [`generic-date-time-field`](lib/date-time-field/date-time-field.md) | `<input type="datetime-local">` |
| Un código de verificación numérico           | [`generic-otp-input`](lib/otp-input/otp-input.md)                   |                                 |
| Sí/no que aplica al instante                 | [`generic-switch`](lib/switch/switch.md)                            | un checkbox                     |
| Aceptar o marcar opciones sueltas            | [`generic-checkbox`](lib/checkbox/checkbox.md)                      |                                 |

### Selección

| Quiero…                                            | Usá                                                                 | En vez de              |
| -------------------------------------------------- | ------------------------------------------------------------------- | ---------------------- |
| Una opción entre pocas, en un formulario           | [`generic-radio-group`](lib/radio-group/radio-group.md)             |                        |
| Una opción entre pocas que necesitan explicación   | [`generic-option-cards`](lib/option-cards/option-cards.md)          | `generic-type-card`    |
| Una opción entre pocas con vista previa grande     | [`generic-icon-picker`](lib/icon-picker/icon-picker.md)             | `generic-option-cards` |
| Cambiar un filtro o modo chico ("Todos / Activos") | [`generic-segmented`](lib/segmented/segmented.md)                   |                        |
| Un nivel entre muchos, en una sola línea           | [`generic-carousel`](lib/carousel/carousel.md)                      | `generic-segmented`    |
| Alternar una lista entre tarjetas y grilla         | [`generic-view-toggle`](lib/view-toggle/view-toggle.md)             |                        |
| Una pregunta tipo quiz                             | [`generic-multiple-choice`](lib/multiple-choice/multiple-choice.md) |                        |
| Una encuesta de varias preguntas                   | [`generic-survey`](lib/survey/survey.md)                            |                        |

### Navegación

| Quiero…                                                | Usá                                                              |
| ------------------------------------------------------ | ---------------------------------------------------------------- |
| Marco de la app (riel plegable, encabezado, contenido) | [`generic-app-shell`](lib/app-shell/app-shell.md)                |
| Riel lateral (y barra inferior en celular)             | [`generic-sidebar`](lib/sidebar/sidebar.md)                      |
| Avisos, mensajes y cuenta junto al sidebar             | [`generic-topbar`](lib/topbar/topbar.md)                         |
| Menú de cuenta (perfil y sesión)                       | [`generic-account-menu`](lib/account-menu/account-menu.md)       |
| Ruta "Inicio / Cursos / …"                             | [`generic-breadcrumb`](lib/breadcrumb/breadcrumb.md)             |
| Pestañas                                               | [`generic-tabs`](lib/tabs/tabs.md)                               |
| Pasos de un flujo                                      | [`generic-stepper`](lib/stepper/stepper.md)                      |
| Guía de ayuda paso a paso, con capturas                | [`generic-steps-carousel`](lib/steps-carousel/steps-carousel.md) |
| Ampliar una captura de la guía a pantalla completa     | [`generic-step-viewer`](lib/steps-carousel/step-viewer.md)       |
| Paginar una lista                                      | [`generic-pagination`](lib/pagination/pagination.md)             |
| Pie de página                                          | [`generic-footer`](lib/footer/footer.md)                         |

### Texto

| Quiero…      | Usá                                            |
| ------------ | ---------------------------------------------- |
| Un título    | [`generic-title`](lib/title/title.md)          |
| Un subtítulo | [`generic-subtitle`](lib/subtitle/subtitle.md) |
| Un párrafo   | [`generic-text`](lib/text/text.md)             |

### Contenedores

| Quiero…                                       | Usá                                                        | En vez de                |
| --------------------------------------------- | ---------------------------------------------------------- | ------------------------ |
| Una superficie para agrupar contenido         | [`generic-card`](lib/card/card.md)                         |                          |
| Un ítem de listado (curso, desafío, archivo)  | [`generic-content-card`](lib/content-card/content-card.md) | armar una card a mano    |
| Una sección que se abre y se cierra           | [`generic-disclosure`](lib/disclosure/disclosure.md)       |                          |
| Una fila de lista (archivo, recurso, entrega) | [`generic-list-item`](lib/list-item/list-item.md)          | una tabla de una columna |
| Un layout de tablero con KPIs                 | [`generic-dashboard`](lib/dashboard/dashboard.md)          |                          |

### Superposiciones

**Regla: no bloquear la pantalla salvo que sea importante.** El detalle de una fila se abre en la misma fila, si entra sin scroll; si no, en una pantalla propia con `generic-back-link`. La edición va en `generic-edit-view`; el modal queda para confirmar algo destructivo o irreversible, o una tarea corta que no puede quedar a medias. El `generic-drawer` bloquea la pantalla igual que un modal: usalo solo cuando el contenido es largo o la edición lateral no entra en `generic-edit-view`.

| Quiero…                                                     | Usá                                                                                                                | En vez de         |
| ----------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ | ----------------- |
| Confirmar algo importante, que bloquea a propósito          | [`generic-modal`](lib/modal/modal.md)                                                                              |                   |
| Ver o editar el detalle de un registro                      | el detalle en la fila de [`generic-table`](lib/table/table.md) o [`generic-edit-view`](lib/edit-view/edit-view.md) |                   |
| Contenido largo o edición lateral que no entra en una vista | [`generic-drawer`](lib/drawer/drawer.md)                                                                           |                   |
| Contenido interactivo flotante junto a un botón             | [`generic-popover`](lib/popover/popover.md)                                                                        | `generic-tooltip` |
| Subir archivos arrastrando                                  | [`generic-file-modal`](lib/file-modal/file-modal.md)                                                               |                   |

### Carga y vacío

| Quiero…                                         | Usá                                                     |
| ----------------------------------------------- | ------------------------------------------------------- |
| Indicar que algo carga, sin saber la forma      | [`generic-spinner`](lib/spinner/spinner.md)             |
| Anticipar la forma del contenido mientras carga | [`generic-skeleton`](lib/skeleton/skeleton.md)          |
| Un avance medible (0–100 %)                     | [`generic-progress`](lib/progress/progress.md)          |
| Una lista o vista sin datos                     | [`generic-empty-state`](lib/empty-state/empty-state.md) |

### Datos

| Quiero…                                                         | Usá                                               |
| --------------------------------------------------------------- | ------------------------------------------------- |
| Una tabla con búsqueda, filtros y orden                         | [`generic-table`](lib/table/table.md)             |
| Editar un registro en su propia vista (con cambios sin guardar) | [`generic-edit-view`](lib/edit-view/edit-view.md) |
| Una celda de tabla de dos líneas (nombre + mail)                | [`generic-cell-name`](lib/cell-name/cell-name.md) |
| Pares etiqueta–valor de un detalle                              | [`generic-data-list`](lib/data-list/data-list.md) |
| Un número destacado (KPI)                                       | [`generic-stat`](lib/stat/stat.md)                |
| Un gráfico de barras, línea o dona                              | [`generic-chart`](lib/chart/chart.md)             |

### Contenido técnico

| Quiero…                  | Usá                                                  |
| ------------------------ | ---------------------------------------------------- |
| Un bloque de código      | [`generic-code-block`](lib/code-block/code-block.md) |
| Una expresión matemática | [`generic-math-block`](lib/math-block/math-block.md) |
| Una conversación         | [`generic-chat`](lib/chat/chat.md)                   |

### Tema y apariencia

| Quiero…                                                      | Usá                                                                                       |
| ------------------------------------------------------------ | ----------------------------------------------------------------------------------------- |
| Claro / oscuro                                               | [`ThemeService`](lib/theme/theme.md)                                                      |
| Arcade / sobrio                                              | [`AppearanceService`](lib/theme/appearance.md)                                            |
| Paleta de acento fija o personalizada                        | [`PaletteService`](lib/theme/palette.md), [`AccentService`](lib/theme/accent.md)          |
| Preferencias de accesibilidad (dislexia, movimiento, tamaño) | [`A11yPreferencesService`](lib/a11y/a11y-preferences.md)                                  |
| Atrapar el foco, saltar al contenido, anunciar a lectores    | [`GenericFocusTrap`, `GenericSkipLink`, `GenericLiveAnnouncer`](lib/a11y/a11y-exports.md) |
| Fuentes del kit                                              | [Tipografía](lib/styles/typography.md)                                                    |
| Un color por tipo o serie                                    | [Colores por categoría](lib/styles/categories.md)                                         |

---

## Componentes de dominio (TPI)

Están pensados para la plataforma de cursos y gamificación del TPI y traen etiquetas o modelos propios. Si tu pantalla no es de ese dominio, usá el genérico de la columna derecha.

| Componente                                                                            | Para                                      | Genérico equivalente                       |
| ------------------------------------------------------------------------------------- | ----------------------------------------- | ------------------------------------------ |
| [`generic-activity-kind-badge`](lib/activity-kind-badge/activity-kind-badge.md)       | Tipo de actividad                         | `generic-badge`                            |
| [`generic-activity-status-badge`](lib/activity-status-badge/activity-status-badge.md) | Estado de una actividad                   | `generic-badge`                            |
| [`generic-course-status-badge`](lib/course-status-badge/course-status-badge.md)       | Estado de publicación de un curso         | `generic-badge`                            |
| [`generic-course-meta-badges`](lib/course-meta-badges/course-meta-badges.md)          | Dificultad, duración y estado de un curso | varios `generic-badge`                     |
| [`generic-grade-badge`](lib/grade-badge/grade-badge.md)                               | Una nota 0–100 coloreada                  | `generic-badge`                            |
| [`generic-level-badge`](lib/level-badge/level-badge.md)                               | Nivel del alumno                          | `generic-badge`                            |
| [`generic-course-card`](lib/course-card/course-card.md)                               | Curso: nivel, avance y vidas (opcionales) | `generic-icon`                             |
| [`generic-course-header`](lib/course-header/course-header.md)                         | Encabezado del curso para docentes        | `generic-page-header` + `generic-nav-tabs` |
| [`generic-course-modal`](lib/course-modal/course-modal.md)                            | Ficha de un curso                         | `generic-modal`                            |
| [`generic-course-outline`](lib/course-outline/course-outline.md)                      | Módulos y lecciones                       | `generic-disclosure`                       |
| [`generic-lesson-header`](lib/lesson-header/lesson-header.md)                         | Cabecera de lección                       | `generic-title` + `generic-progress`       |
| [`generic-rubric-panel`](lib/rubric-panel/rubric-panel.md)                            | Rúbrica de evaluación                     |                                            |
| [`generic-countdown-timer`](lib/countdown-timer/countdown-timer.md)                   | Tiempo restante de una actividad          |                                            |
| [`generic-market-hero`](lib/market-hero/market-hero.md)                               | Banner destacado de la tienda             |                                            |
| [`generic-xp-bar`](lib/xp-bar/xp-bar.md)                                              | Experiencia del nivel actual              | `generic-progress`                         |
| [`generic-streak-flame`](lib/streak-flame/streak-flame.md)                            | Racha de días                             |                                            |
| [`generic-mascot`](lib/mascot/mascot.md)                                              | Mascota de la organización: robot y otras |                                            |
| [`generic-badge-showcase`](lib/badge-showcase/badge-showcase.md)                      | Galería de logros                         |                                            |
| [`generic-insignia-icon`](lib/insignia-icon/insignia-icon.md)                         | Arte de una insignia                      | `generic-icon`                             |
| [`generic-coin-counter`](lib/coin-counter/coin-counter.md)                            | Saldo de monedas                          |                                            |
| [`generic-wallet`](lib/wallet/wallet.md)                                              | Saldo compacto en barras y tarjetas       | `generic-coin-counter`                     |
| [`generic-coin-delta`](lib/coin-delta/coin-delta.md)                                  | Ingreso o gasto de monedas                |                                            |
| [`generic-offer-card`](lib/offer-card/offer-card.md)                                  | Oferta del mercado                        | `generic-content-card`                     |
| [`generic-item-icon`](lib/item-icon/item-icon.md)                                     | Dibujo de un ítem del juego               | `generic-icon`                             |
| [`generic-ranking-leaderboard`](lib/ranking-leaderboard/ranking-leaderboard.md)       | Ranking con podio y tabla ordenable       | `generic-table`                            |
| [`generic-curriculum-graph`](lib/curriculum-graph/curriculum-graph.md)                | Mapa de unidades con dependencias         | `generic-course-outline`                   |
| [`generic-item-tile`](lib/item-tile/item-tile.md)                                     | Ítem del inventario                       |                                            |
| [`generic-item-slot`](lib/item-slot/item-slot.md)                                     | Ranura de equipamiento                    |                                            |

---

## ¿Cuál elijo?

Algunos componentes se parecen. Esta es la diferencia:

- **Badges.** `generic-badge` es el único genérico: elegís `tone` y texto. Los `*-badge` de dominio solo traducen un valor (estado, tipo, nota) a un tono y una etiqueta en español. `generic-badge-showcase` no es un badge: es una galería de logros.
- **Cards.**
  - `generic-card` es la superficie base.
  - `generic-content-card` es el ítem de listado ya armado (banda de color, título, menú ⋮).
  - `generic-offer-card` es solo para el mercado.
  - `generic-course-card` es la card de un curso con nivel, avance y vidas, todos opcionales (docente y admin la usan sin estadísticas).
  - Para elegir entre opciones grandes usá `generic-option-cards`; `generic-type-card` es la versión anterior.
- **Modales.**
  - `generic-modal` es el diálogo genérico.
  - `generic-file-modal` suma una zona para soltar archivos.
  - `generic-course-modal` es la ficha de curso del TPI.
  - Si el contenido es largo o es una edición lateral, usá `generic-drawer`.
- **Segmented o view-toggle.** `generic-segmented` sirve para cualquier filtro o modo. `generic-view-toggle` es solo el par "tarjetas / grilla".
- **Barras.**
  - `generic-progress` es la barra genérica.
  - `generic-xp-bar` la usa para la experiencia.
  - `generic-stat` muestra un número con una barra opcional, no un progreso.
- **Monedas.** `generic-coin-counter` es el saldo principal. `generic-wallet` es el chip compacto. `generic-coin-delta` es un movimiento (+/−).
- **Select, combobox o dropdown.**
  - `generic-select` es para un campo de formulario.
  - `generic-combobox` es para un filtro compacto en una barra.
  - `generic-dropdown` es un menú de acciones, no elige valores.
- **Tooltip o popover.** El tooltip es solo texto y aparece con hover o foco. El popover acepta botones y links y se abre con click.

## Reusable presentation additions in 0.10.0

- [Page navigation](lib/nav-tabs/nav-tabs.md)
- [Filter chips](lib/filter-chips/filter-chips.md)
- [Section card](lib/section-card/section-card.md)
- [Status label](lib/status-label/status-label.md)
- [Measured page capacity](lib/pagination/fit-page.md)

Offer, wallet, stat, countdown, badge, callout and progress APIs are extended without changing the single public entry point. See the [market migration capability map](../../docs/marketplace-ui-capabilities.md) for the request inventory and consumer examples.

## Behaviour changes in 0.19.0

These are not API removals, but they change what existing consumers see by default.

- **Number inputs show -/+ buttons.** `GenericInput` has a new `stepper` input that defaults to `true`, so every `type="number"` field renders the buttons. Opt out with `stepper="false"`.
- **Page-size pickers offer "Other".** `allowCustomPageSize` now defaults to `true` (it was `false`) in `generic-table` and `generic-pagination`, so a custom-size entry appears next to `pageSizeOptions`. Opt out with `allowCustomPageSize="false"`.
- **Page-size picker markup.** In `generic-pagination` the native `<select>` is replaced by `generic-select`, and the public `sizeOptions` computed is now typed `GenericSelectOption[]` (the `pageSizeOptions` input is still `number[]`). Consumer tests that query the old `<select>` need updating.
- **`GenericTable` sort state.** `sortKey` and `sortDir` are now `model()` signals instead of plain signals: still source-compatible, and they gain `sortKeyChange` / `sortDirChange` outputs. A new `manualSort` input keeps server-ordered rows as received.

## Behaviour changes in 0.20.0

These are not API removals, but they change what existing `generic-app-shell` consumers see by default.

- **No header strip.** The content panel fills the full height, flush with the right and bottom edges (no 12px margin, no rounded "card"). Only the edge shared with the rail is drawn.
- **Floating header actions.** Messages, notifications and the account button float in the panel's top-right corner (56px tall). Pages must leave that corner free. Use `generic-account-menu` with `compact` (avatar only) for the corner.
- **Fold button below the logo.** It stays at the bottom of the brand area in both states instead of moving to the bottom of the expanded panel.
- **Active item side bar.** The current item also shows an accent bar on the rail's outer edge. `.shell-indicator` no longer clips its content (`overflow: hidden` was removed).
- **`GenericShellItem.icon` accepts any string**, for use with the new `genericShellItemIcon` template; without the template it must still be a `GenericIconName`.
