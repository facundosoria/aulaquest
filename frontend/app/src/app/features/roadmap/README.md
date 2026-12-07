# Feature `roadmap` (el equipo del módulo)

Todo el código del roadmap vive en esta carpeta (`src/app/features/roadmap/`). La única pieza que la app
conoce es `roadmap.routes.ts` (`ROADMAP_ROUTES`), que se monta bajo `/roadmap`.

## Estructura

```text
roadmap/
├── roadmap.routes.ts        Rutas (relativas a /roadmap). El padre trae el layout y los providers.
├── roadmap.providers.ts     Puertos de datos -> adaptadores. Es lo único que cambia en la Fase 3.
├── pages/                   Componentes contenedor (uno por ruta): <nombre>-page/<nombre>-page.component.ts
├── ui/                      Componentes de presentación y sus datos visuales (íconos, etiquetas)
├── data-access/             Estado y acceso a datos, por concepto
│   ├── roadmap/             Puerto, adaptador en memoria, modelos, store y biomas
│   ├── badges/  bank/  avatar/
│   ├── session/  theme/  feedback/   Servicios de apoyo (rol de vista sobre el AuthService del core, tema, avisos)
│   └── mocks/               Semillas de datos de desarrollo (se borran con los adaptadores en memoria)
├── domain/                  Reglas puras, sin Angular: geometría iso, generación de mundos, quiz
└── engine/                  Motores three.js (mundo 3D, archipiélago, avatar modular, tienda)
```

Los assets estáticos están en `src/assets/roadmap/` (se sirven en `/assets/roadmap/...`):
`world-3d/` (avatar: vista previa en iframe, personaje modular y cosméticos; barcos y animales del hub de islas),
`world/` (modelos hexagonales) e `img/`.

El alumno entra por el hub de islas (`/roadmap/play/:id`) y de ahí al mapa hexagonal de cada sección
(`/roadmap/play/:id/:sectionId`). El mundo 3D viejo de ciudad + islas (`student/course/:id`), el tablero vertical
(`student/section/:id`) y la página de materiales (`student/materials`) se eliminaron; el detalle está en
`docs/roadmap/old-3d-world-removal.md`.

## Convenciones aplicadas

- Todo en inglés salvo el texto que ve el usuario (ver `ui/labels.ts` para las etiquetas de los enums).
- Nombres en kebab-case con sufijo: `*.component.ts`, `*.service.ts`, `*.store.ts`, `*.models.ts`, `*.routes.ts`.
- Los tests están junto a lo que prueban (`*.spec.ts`) y importan `describe/it/expect/vi` de `vitest`,
  para no depender de los tipos globales del runner.
- Los puertos de datos y los servicios que dependen de ellos se proveen en la ruta
  (`roadmap.providers.ts`), no en `app.config.ts`.

## Sesión y roles

`data-access/session/roadmap-role.service.ts` deriva el rol de la sesión real (`AuthService.roles()` del core):
`student` ve la vista de alumno; `teacher` y `admin` ven la de profesor. Ya no hay un selector de vista en pantalla
(el botón Alumno/Profesor era del primer MVP): el rol es siempre el de la sesión, y el back decide la autorización.
Los tests proveen la sesión con `provideSessionRole()` (`roadmap-role.testing.ts`).

## Ranking

El ranking (puerto de datos, adaptador en memoria, reglas, tablas y el gabinete) vive en `features/ranking/`.
`roadmap.providers.ts` incluye `RANKING_PROVIDERS`.

## Racha (HU-73)

La racha se muestra en dos lugares, siempre con el mismo HUD `app-streak`
(`ui/streak/streak.component.ts`), que recibe dos números por `input()`:

- **Pantalla de mundos** (`worlds-page`): junto al `app-level-hud`, con la racha del alumno logueado
  leída del propio `RoadmapStore.progress()` (`currentStreak`/`maxStreak`, la misma carga del
  progreso, sin llamada extra). Es el hogar de la HU-73: reemplaza el `7` fijo de DT-13. El mundo de
  una unidad (`hex-world-page`) no la repite: su barra solo muestra la unidad y su progreso.
- **Detalle del ranking** (`RankingDetailComponent`, feature `ranking`): muestra la racha **solo en la fila
  propia** (`@if (isMe())`). Es la racha del alumno que mira la pantalla; el staff y las filas ajenas o
  anónimas no la ven, y en esos casos la página ni siquiera pide el progreso (ver «Privacidad (HU-73)» más
  abajo).

El componente recibe dos números por `input()`:

- `current()` va al `generic-streak-flame` de la librería (`[days]` y `[active]`, apagado en 0).
- `max()` se dibuja al lado como contador `.streak-max` (se omite cuando es 0) y se agrega al nombre accesible.

El nombre accesible vive en el propio `generic-streak-flame`: el kit lo expone con `role="status"` y un `aria-label`
que el componente alimenta desde `roadmapShell.streak` y `roadmapShell.streakBest` (`activeLabel`), o
`roadmapShell.streakLost` cuando la racha se perdió. El `label` que trae el kit por defecto es solo en español y no
menciona la racha máxima, así que el componente lo traduce y lo completa (`activeFlameLabel` se recalcula cuando cambia
`i18n.lang()`). El `<span class="streak">` que envuelve el HUD **no repite** el `aria-label`: es un span genérico y
nombrarlo otra vez sería ARIA que el lector ignora o anuncia dos veces (skill `accessibility` §1.3). La racha máxima
también se ve como número (`.streak-max`), así que el dato no depende del color ni de la animación (§2.3).

- **Estilos**: `streak.component.css`, solo con tokens (`--space-1`, `--text-muted`, `--fs-small`); sin estilos inline
  (UI-010 del `ui:review`).
- **Datos**: `GET /api/roadmap/courses/{courseCohortId}/students/{studentId}/progress` devuelve `current_streak` y
  `max_streak`; el interceptor `core/interceptors/case-converter.interceptor` los pasa a camelCase y
  `backendProgressToProgress` (`roadmap-mapper.ts`) los copia al modelo `Progress` (con `?? 0` si el back no los manda,
  para no filtrar `undefined` a la pantalla). El HUD del mundo los lee de
  `RoadmapStore.progress()`; el detalle del ranking los recibe como **input** desde `ranking-page`, que hace el
  `GET` con `RoadmapDataPort.getProgress` vía `rxResource`, solo para la fila propia.
- **Privacidad (HU-73)**: la racha es **del alumno**. En el detalle del ranking solo se muestra en la **fila propia**
  (`@if (isMe())`); el staff y las filas ajenas o anónimas no la ven, y la página ni siquiera pide el progreso en
  esos casos.
- **Degradación**: el detalle del ranking modela tres estados, no un número: mientras carga (`loading`) o si el
  request falla (`error`), la racha es **desconocida** (`data: null`) y la celda muestra «Cargando racha…» o «Racha no
  disponible» en vez de un 0 que anunciaría una racha perdida que no ocurrió (WCAG 3.3.1). En el mundo, mientras el
  progreso no llegó la racha es 0 y la llama queda apagada. Nunca rompe la tabla ni el mundo.
- **Unidad en inglés (deuda del kit)**: `generic-streak-flame` imprime `día`/`días` fijo en español
  (`{{ days() === 1 ? 'día' : 'días' }}`), sin input para localizarlo; el `activeLabel` solo arregla el nombre
  accesible. Con el kit sin esa API, en inglés se ve «días». Va como `TODO(ui-kit#191)` en `streak.component.ts`
  (issue del kit: <https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/issues/191>).
- **Sin flag de racha**: el backend eliminó los feature flags en `414e148d`; `current_streak` y `max_streak` se
  exponen siempre. La HUD del mundo muestra la racha de `daily_activity`; no existe `STREAK_ENABLED` ni una variante
  apagada de la racha. El bloque de racha del Motor (`/engine-challenge/courses/{id}/streaks/me`) es otro sistema y
  depende de los ajustes de racha del curso.
- **Tests**: `ui/streak/streak.component.spec.ts` (flame, contador, i18n es/en, `role="status"` sin duplicar el nombre
  y reactividad a los inputs), `pages/hex-world-page/hex-world-page.component.spec.ts` (racha real en el HUD del
  mundo, llama apagada sin racha y oculto para el staff),
  `features/ranking/ui/ranking-detail/ranking-detail.component.spec.ts` (rinde el HUD en la fila propia, **no** lo
  rinde en una fila ajena, de staff o anónima, y los estados loading/error/«no disponible»),
  `features/ranking/pages/ranking-page/ranking-page.component.spec.ts` (la página pide el progreso solo para la fila
  propia y no para una ajena) y `data-access/roadmap-http/roadmap-mapper.spec.ts` (mapeo de `current_streak`/`max_streak`
  y fallback a 0 si faltan).

## Animación de desbloqueo (unidades y nodos)

Cuando una unidad de la comisión activa se desbloquea, el archipiélago
(`pages/worlds-page`) lleva la cámara a su isla y dibuja un aro dorado en la base. Cuando se
desbloquea un nodo de la unidad abierta, el mundo hex (`pages/hex-world-page`) hace lo mismo, nodo
por nodo y **en cola**. En los dos casos aparece un cartel legible con «Unidad desbloqueada» o
«Nodo desbloqueado», el nombre y la unidad (o la materia, si es una unidad).

- **Detección (`domain/unlock-celebration.ts`)**: al entrar se toma un snapshot de bloqueados y
  disponibles (`takeUnlockSnapshot`); con el progreso nuevo (store o canal de sincronización) el
  runner calcula el diff `bloqueado → disponible` (`unlockedSince`). Solo se anima lo que estaba
  **bloqueado** y pasó a disponible: nada de lo que ya estaba abierto al cargar, y nada que apareció
  después sin haber estado bloqueado a la vista.
- **Contexto**: la unidad y el nodo pertenecen a un `UnlockContext` (roadmap, comisión y — para
  nodos — unidad abierta). Un roadmap, una comisión o una unidad distintos no solo se ignoran: el
  runner descarta la cola y reinicia la base, así que un evento de otra pestaña en otro contexto
  tampoco mueve la cámara.
- **Volver a la vista de unidades**: el último estado que vio cada pantalla se guarda en
  `UnlockBaselineStore` (en memoria, por tipo de pantalla y contexto). Al volver desde una unidad,
  lo que se abrió mientras tanto sí se celebra; en una carga nueva no hay base y no se anima nada.
  Con la pestaña oculta la cola se retiene y arranca al volver (`suspend`/`resume`).
- **Cola y cancelación (`UnlockCelebrationRunner`)**: una celebración por vez. `Escape` cancela la
  actual y descarta el resto; cambiar de unidad, de roadmap o de comisión también.
- **Motor**: `World3dService.celebrateUnlockNode` y `Archipelago3dService.celebrateUnlockUnit`
  hacen el viaje de cámara (`CameraController.focusOn`), y al llegar crean el aro con
  `engine/unlock-ring.ts` (pulso de 2,6 s). `unlockBannerAnchor()` proyecta el objetivo a píxeles
  para anclar el cartel. El aro y la cámara se liberan al terminar o al cancelar.
- **Accesibilidad**: el cartel es `app-unlock-banner` (`ui/unlock-banner`), con `role="status"` y
  `aria-live="polite"`; el texto dice siempre qué se desbloqueó y cómo se llama, así que el color y
  el pulso son decorativos. Con `prefers-reduced-motion: reduce` no hay viaje de cámara: se muestran
  el aro y el cartel, y el pulso del cartel se apaga por CSS.
- **Textos**: `unlockCelebration.*` en `src/assets/i18n/{es,en}.json`.
- **Tests**: `domain/unlock-celebration.spec.ts` (diff, filtro por contexto, cola y cancelación,
  base guardada entre visitas) y `engine/camera-controller.spec.ts` (viaje, llegada, retención y
  cancelación). `ui/unlock-banner/unlock-banner.component.spec.ts` cubre el anuncio y el cierre.

## Catálogo de insignias del curso (HU-20, T-30.2)

`pages/badges-catalog-page` lista las insignias que ve el alumno en la materia: las del
sistema (fijas) y las que arma el profesor. El profesor dueño puede **crear**, **editar** y
**dar de baja** las suyas; las del sistema (DEC-006) no muestran ninguna acción.

- **Lectura**: `HttpBadgesAdapter.getCatalog(courseCohortId)` (`GET /roadmap/courses/:id/badges`),
  leído por `load()` en la página; el catálogo se recarga tras cada alta/edición/baja.
- **Alta / edición**: `create`/`update` (`POST`/`PUT`), con el formulario en un modal. Un nombre
  repetido responde 409 y el formulario queda abierto con el motivo.
- **Baja (T-30.2)**: `remove` (`DELETE /roadmap/courses/:id/badges/:badgeId`) dispara una
  **baja lógica** (DEC-005): la insignia deja de ofrecerse, pero el alumno que ya la ganó la
  sigue viendo en su perfil. La confirmación usa `GenericConfirmModal` con `destructive`; un
  403 muestra el mensaje de permisos, un 404 (la insignia ya no está) recarga el catálogo y un
  fallo inesperado el genérico de baja. La baja no depende de la regla: una insignia que no se
  puede editar (le falta el criterio) se puede igual dar de baja. El detalle del back (endpoint,
  baja lógica y por qué sobrevive la ya otorgada) está en
  `tpi-roadmap/docs/T-30-2-BAJA-INSIGNIA.md`.

## Estilos

No hay Tailwind ni daisyUI: los componentes de la librería (`@2026-p4-fe/ui`: `generic-button`, `generic-badge`,
`generic-card`, `generic-modal`) se usan para botones, insignias, tarjetas y diálogos, y el resto es CSS propio de cada
componente con los tokens de la librería (`--bg-surface`, `--accent-primary`, `--border-subtle`, ...), así que el
modo claro/oscuro de la navbar aplica solo.

- `pages/roadmap-shell/roadmap-shell.component.css` (sin encapsulación de vista) define los alias de tokens de la
  feature (`--rk-*`, `--color-*`), las fuentes (`.title-font`, `.ui-font`), el bloque `.rm-bar` de las páginas
  y `.rm-dark`, que aplica los tokens del tema oscuro a las escenas sobre fondos 3D.
- Varios componentes pasan los 2 kB (aviso, no error, del build de producción); el límite duro es 4 kB.

## Nodos editados desde Cursos (HU-37)

Las unidades (secciones) son de Cursos, y sus nodos se editan donde vive la sección: «Contenido del curso»
(`/courses/:cohortId/general`). La página de Cursos usa los componentes de `embeds/` (API pública en
`embeds/index.ts`, proveedores con `provideRoadmapEditor()`):

- `RoadmapCourseStatusComponent` abre la materia una vez por página y, después de leer el roadmap, la sincroniza
  sola con Cursos (`POST /roadmap/courses/:cohortId/sections/sync`, HU-36, T-37.2; ya no hay botón). Con Cursos
  caído (503) ofrece «Reintentar»; con el curso archivado (409) o sin permiso (403) solo lo explica, y un 404
  (sincronización apagada o sin unidades en Cursos) no muestra nada. Si la sincronización saca una unidad con
  nodos, avisa con su nombre y cuántos nodos tenía (T-37.3) hasta que el profesor lo cierra con «Entendido».
- `RoadmapSectionNodesComponent` es la lista «Nodos» de una sección: la unidad o zona es la que tiene su
  `courseSectionId` y, si el back no lo manda, la que se llama como la sección
  (`RoadmapStore.unitOfCourseSection`). Los recursos de la sección son sus nodos de lectura (un archivo
  por `contentId`, un link por su URL); uno sin nodo se crea al editarlo o darle reglas. Arriba, «Bioma de la
  unidad» cambia solo el bioma (el nombre y el orden son de Cursos). Los diálogos se dibujan en un contenedor
  propio al final del `body`, fuera del contexto de apilado de la tarjeta.

### Reemplazar un material (tpi-course #300)

«Editar» de cada fila con un archivo, un link, un video o un texto abre el asistente de recursos en modo
edición (`ResourceWizardHostComponent` con `edit`, `ui/resource-wizard`): el mismo stepper que el alta, con un
solo recurso y «Guardar cambios». Guarda solo lo que cambió: título y descripción con `PATCH
/course-contents/{id}` (`If-Match` con la revisión leída; un 409 avisa que alguien guardó antes), el contenido
con el reemplazo de abajo, y el nodo (nombre, disponibilidad y requisito). «Eliminar recurso» pide la
confirmación de la lista. Los repositorios de GitHub se actualizan con su refresh y no tienen asistente.

- **Mismo id**: el reemplazo lo hace el asistente (`CourseContentService.replaceFile` y `replaceExternal`) y llama a
  `POST /api/course/course-contents/{id}/replace`. El material conserva su `course_content_id`, así que los
  nodos que lo leen y su lugar en el roadmap no cambian, y el back suma una versión (`material_version`).
- **Archivo**: tres pasos con barra de avance y anuncio `role="status"`: pedir la URL firmada, `PUT` directo al
  storage y `POST .../confirm` (`CourseContentService.replaceFileWithProgress`). Hasta el confirm los alumnos
  siguen viendo la versión anterior, y si la subida falla no se borra nada. Mismo tope (20 MB) y tipos que al
  publicar (`validateContentFile`).
- **Link o video**: un solo `POST .../replace` con `external_url`; la dirección cambia al instante.
- **Editor del nodo**: el lápiz del recurso usa el mismo endpoint cuando el tipo no cambia (archivo por
  archivo, link por link, video por video, Markdown). Si cambia (un link que pasa a ser archivo), publica uno
  nuevo y re-enlaza los nodos (`CourseContentService.republishAs`), porque `/replace` no cambia el tipo.
- **Errores**: los muestra el propio diálogo (`GenericCallout`), no el toast global. El éxito es un toast y la
  página vuelve a leer los materiales (`resourceUploaded`).

### Reglas de unidad (HU-58, T-58.3)

«Reglas de la unidad» (menú ⋮ de la sección) abre `RulesWizardComponent` en modo `unit`: qué unidades tiene que
completar el alumno antes, «todos / cualquiera», un **XP mínimo opcional** y el atajo «Elegir todas las anteriores»
(marca las unidades anteriores y guarda un AND). El XP es un entero de 0 o más; vacío es «sin mínimo» y 0 es un
mínimo explícito.

- **Guardado**: `RoadmapStore.saveUnitRules`. Una regla con XP viaja como `{ rule }` con `minXp` en el grupo raíz
  (`min_xp` en el cable, por el interceptor de case-converter) por `updateSectionRuleTree`; una plana sin XP sigue
  con `mode` + `prerequisiteSectionIds` (`updateSectionRules`). Raíz vacía y sin XP quita las reglas.
- **Lectura**: `Section.rule` solo existe cuando dice más que modo + unidades (hoy, el XP). Si el back manda solo
  `rule`, el modo y las unidades se arman con sus hojas (`backendSectionToSection`).
- **Código**: el árbol y sus validaciones están en `domain/rule-tree.ts` (`needsRuleTree`, `parseMinXp`,
  `validateRule`); el texto de la regla, en `describeUnitRule`. Una regla de unidad con grupos se muestra pero
  no se reescribe: el editor de unidad no arma grupos.
- **Pendiente — back**: `develop` de tpi-roadmap rechaza `min_xp` con 400 `rule.min-xp-not-enforced` hasta que se
  mergee la PR 268 (T-58.1 + T-20.2). El motivo de bloqueo para el alumno es de T-58.4.

### Subsecciones y zonas (HU-58)

Una subsección del roadmap se llama **zona**: una `Section` con `parentSectionId` que vive dentro de una unidad o de
otra zona, hasta 5 niveles como el back (`SubsectionGuard.MAX_DEPTH`).

- **Modelo**: el back manda las zonas anidadas en `subsections`. `withSubsections` aplana el árbol,
  `sectionPath` da el camino desde la unidad («Condicionales › Bosque › Claro») y `unitWithZoneNodes` suma los
  nodos de sus zonas a la cuenta y la completitud de una sección: está completa solo con todas sus zonas. Todo está en `data-access/roadmap/roadmap.models.ts`.
- **Zonas que vienen de General**: el sync con Cursos crea una zona por cada subsección de General y la
  respuesta lleva `course_section_id`. Con ese id se emparejan la sección de Cursos y su zona
  (`unitOfCourseSection`, a cualquier profundidad; si no hay id, por nombre y solo si es único). En un roadmap
  OWN, la tarjeta usa el id de su unidad (`roadmapUnitId`). Los materiales son los de todo el curso para cada
  unidad y zona (`loadMaterials` incluye las zonas). En el mapa, una zona con
  `courseSectionId` se renombra y se borra en General (`managedInCourses`), porque el próximo sync desharía el
  cambio. Las zonas propias del roadmap se editan desde el mapa.
- **Mapa del profe**: cada zona es una caja dentro de su sección, con «+ Zona», «+ Desafío» y «Reglas». El panel
  de una sección lista sus subsecciones; tocar una abre su panel con volver, «+ Nodo», reglas, renombrar y borrar
  (no se ofrece si tiene zonas adentro, igual que en el back).
- **Archipiélago**: cada zona de primer nivel es una isla chica al lado de la de su unidad
  (`engine/zone-island.ts`). La isla de la unidad tiene un portal por zona y cada zona uno de vuelta
  (`engine/zone-portal.ts`), abierto, bloqueado por reglas o completo. Las zonas más profundas se alcanzan por los
  portales de su zona.
- **Barco**: el piloto automático usa `engine/sea-route.ts`, un A* sobre una grilla del mar con los mismos
  colliders de las islas, para rodearlas en vez de chocar con la isla de la unidad. Si no hay forma de rodearlas,
  vuelve a la línea recta y la física lo frena.
- **Reglas**: el selector de una zona no ofrece las secciones que la contienen ni las que tiene adentro, y nombra
  cada opción con su camino completo.

### Selector de prerrequisitos (pantalla nueva)

`/roadmap/teacher/course/:id/requirements?owner=node|section&id=…&returnUrl=…` (`RequirementsPickerPageComponent`)
es una pantalla simple para elegir los prerrequisitos de un nodo o de una unidad. Se abre desde el panel lateral del
mapa, que muestra el resumen de la regla guardada y el enlace «Elegir prerrequisitos».

- **Lienzo**: `RequirementsCanvasComponent` dibuja cada unidad como una forma grande de color con sus nodos adentro,
  sin las aristas ni el zoom del mapa grande. Solo son elegibles los elementos con índice menor: los nodos anteriores
  de la misma unidad, o las unidades anteriores. El propio elemento y los posteriores se ven, pero no se pueden marcar
  (lo dicen en palabras, no solo con color). Teclado: flechas, `Home`/`End`, `Enter`/`Space`; cada cambio se anuncia
  en una región `aria-live`.
- **Constructor**: los marcados se agrupan con «Agrupar en Y» / «Agrupar en O»; marcar un grupo permite anidarlo
  dentro de otro. Cada grupo (y la raíz) tiene su **XP mínimo** opcional. «Quitar grupo» lo disuelve y deja sus
  elementos, así que no se pierde nada.
- **Resumen en texto**: «A y (B o C) · 200 XP».
- **Guardado**: `RoadmapStore.saveRules` / `saveUnitRules`, que ya eligen `{ mode, prerequisite_node_ids }` /
  `{ mode, prerequisite_section_ids }` para las reglas planas y `{ rule }` con el árbol cuando hay grupos o XP.
  Raíz vacía y sin XP borra la regla. Al guardar se vuelve al `returnUrl` (solo rutas internas) con
  `?requirementsUpdated=<id>`; el mapa vuelve a leer la regla del store y muestra el resumen.
- **Código**: la lógica pura —orden, armado del árbol, validación del XP y resumen— está en
  `domain/requirement-picker.ts` y sus pruebas en `requirement-picker.spec.ts`.

### Selector de prerrequisitos dentro del editor del nodo

La pestaña «Reglas» de `EntityEditorDialogComponent` (que abre el editor de nodos de `RoadmapSectionNodesComponent`)
usa `PrerequisitePickerComponent` y elige con el mismo modelo que el grafo del mapa:

- **Candidatos**: `domain/prerequisite-options.ts` arma el árbol desde `store.sections()` con `withSubsections`: todos
  los nodos obligatorios del curso —sin importar la unidad ni el orden, PR #1424— y, además, cada unidad y
  subsección como elemento propio. Quedan afuera el nodo dueño de la regla, los nodos opcionales y los boundary.
  Un candidato que cerraría un ciclo `requires` se muestra deshabilitado con el motivo, salvo que ya estuviera
  guardado, para poder quitarlo.
- **Modo selección**: la pestaña tiene un botón «Elegir prerrequisitos»; mientras está activo el drawer no se cierra
  con un clic afuera (`dismissable` en `false`) y `Esc` sale del modo sin descartar lo elegido. Un clic simple en
  una unidad o subsección la abre o cierra; `Ctrl`/`Cmd` + clic suma o quita cualquier elemento (nodo, unidad o
  subsección), igual que `Enter`/`Espacio` en la fila enfocada; un clic simple en un nodo también lo suma o quita.
  «Terminar selección» vuelve al modo normal conservando lo elegido. Fuera del modo la lista es de solo lectura:
  todas las secciones abiertas y ningún clic cambia nada.
- **Estado visible**: los elegidos llevan contorno de acento, número de orden y `aria-pressed`; nunca depende solo
  del color.
- **Panel y acción final**: `RequirementsRulePanelComponent` lista lo elegido con su ×, el selector Y/O con dos o
  más y la acción «Crear regla» / «Crear grupo de reglas» (operadores mezclados). El contorno es transitorio:
  confirmar, terminar, descartar o cerrar el drawer lo apagan; lo elegido queda en la regla hasta «Guardar», y
  descartar o cerrar además la devuelven a lo que el nodo tenía guardado. El árbol `RuleGroup` se usa cuando hay
  grupos, XP mínimo o cuando la regla nombra una sección (el contrato resuelve el tipo de la hoja `{ elementId }`
  por id).

`/roadmap/teacher/course/:id` queda como el mapa de la materia (sin edición de unidades); las rutas viejas del
editor de lista redirigen ahí.

- **Roadmaps del curso (HU-57, T-57.3)**: la solapa `/roadmap/teacher/course/:id/roadmaps`
  (`CourseRoadmapsPageComponent`) lista los roadmaps del curso y permite habilitar varios, crear, renombrar, elegir
  el principal, el modo de XP (`COURSE`/`ROADMAP`) y archivar. Lee con `httpResource`
  (`CourseRoadmapsService`) y recarga la lista después de cada cambio.
- **Mapa de otro roadmap**: `/roadmap/teacher/course/:id/map?roadmap=<id>` abre un roadmap que no es el
  principal. `RoadmapStore.open(courseId, roadmapId)` lo anota en `RoadmapSelection` y `HttpRoadmapAdapter` lee
  `GET /roadmaps/{id}` y crea unidades con `POST /roadmaps/{id}/sections`. Ese roadmap no se sincroniza con
  Cursos (la sincronización es del principal). Sin el parámetro, todo sigue igual (`GET /courses/{id}`).

- **Pendiente — id de la sección**: sección y unidad se emparejan por nombre. Cuando `Section` traiga
  `course_section_id` (HU-36) el emparejamiento debe ser por id.
- **Pendiente — plantilla**: `RoadmapStore.initFromTemplate` llama a `init-mvp`, que el back ya no tiene; no se
  usa desde la UI y se puede borrar.

## Requerimiento del editor de grafo unificado

La especificación del editor docente está documentada en dos archivos complementarios:

- [Requerimiento de integración](../../../../docs/roadmap/graph-editor-requirements.md): alcance, diferencias con la implementación actual, reglas vigentes y criterios de aceptación específicos del repositorio.
- [Handoff completo de implementación](../../../../docs/roadmap/graph-editor-handoff.md): composición visual, interacciones, casos extremos, modelos propuestos, fixture, pruebas y código de referencia de la visualización.

El requerimiento de integración prevalece sobre las suposiciones históricas del prototipo. Documentar esta pantalla no significa que ya esté implementada ni que su contrato completo esté desplegado en el backend.

## Pendiente para integrarlo en el monolito

- **Datos**: reemplazar los adaptadores `InMemory*` por adaptadores HTTP con `HttpGenericService` y mapear
  los nombres de campo contra el contrato real del back de TPI (los modelos actuales espejan el back viejo).
  Los datos de demostración (`data-access/mocks/`) se van con los adaptadores en memoria.
- **Lint**: `ng lint` no tiene errores. Quedan 75 avisos (`explicit-function-return-type`, configurada como `warn`
  en TPI), sobre todo en funciones auxiliares de `engine/`.
- **Componentes conectados**: algunos componentes de `ui/` inyectan servicios (`ranking-panel`, `ranking-detail`)
  y deberían pasar a recibir datos por `input()` desde su página.

## Menú y experiencia del mapa

La documentación funcional y técnica está en [Menú del mapa](../../../../docs/roadmap/world-menu.md), [Música y efectos](../../../../docs/roadmap/stage-audio.md), [Índice flotante de nodos](../../../../docs/roadmap/floating-node-menu.md) y [Validación](../../../../docs/roadmap/world-menu-validation.md).

## Japan environment

The procedural coastal scene, water-only boat navigation, animation ownership and reproducible
unit/browser checks are documented in [Japan environment](../../../../docs/roadmap/japan-environment.md).
