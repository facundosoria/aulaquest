/** What the showcase says about each component, generated from its doc in `projects/tpi-ui/lib`. */
export interface ComponentInfo {
  selector: string;
  /** One line on when to use it (the "Cuándo usarlo" bullet of its doc). */
  when: string;
  /** Link to the component doc on GitHub. */
  doc: string;
  /** Usage example taken from the doc. */
  snippet: string;
}

export const COMPONENTS: Record<string, ComponentInfo> = {
  'generic-nav-tabs': {
    selector: 'generic-nav-tabs',
    when: 'Page navigation with real links.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/nav-tabs/nav-tabs.md',
    snippet: '',
  },
  'generic-filter-chips': {
    selector: 'generic-filter-chips',
    when: 'Single or multiple filters with result counts.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/filter-chips/filter-chips.md',
    snippet: '',
  },
  'generic-filter': {
    selector: 'generic-filter',
    when: 'Filtrar un listado por varios grupos desde un botón de filtro.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/filter/filter.md',
    snippet:
      '<generic-filter #roster label="Filtros" [groups]="groups" [items]="people" [(value)]="filters" />\n@for (person of roster.filtered(); track person.id) {\n  <p>{{ person.name }}</p>\n}',
  },
  'generic-section-card': {
    selector: 'generic-section-card',
    when: 'Titled section with availability text.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/section-card/section-card.md',
    snippet: '',
  },
  'generic-status-label': {
    selector: 'generic-status-label',
    when: 'Compact status text and explanation.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/status-label/status-label.md',
    snippet: '',
  },
  genericFitPage: {
    selector: 'genericFitPage',
    when: 'Measure result capacity with reserved pager space.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/pagination/fit-page.md',
    snippet: '',
  },
  'generic-account-menu': {
    selector: 'generic-account-menu',
    when: 'Menú de cuenta (perfil, salir) en la barra superior.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/account-menu/account-menu.md',
    snippet: '',
  },
  'generic-activity-kind-badge': {
    selector: 'generic-activity-kind-badge',
    when: 'Mostrar el tipo de una actividad del TPI con su etiqueta en español.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/activity-kind-badge/activity-kind-badge.md',
    snippet:
      '<generic-activity-kind-badge kind="video" /> <generic-activity-kind-badge kind="quiz" size="sm" />',
  },
  'generic-activity-status-badge': {
    selector: 'generic-activity-status-badge',
    when: 'Mostrar el estado de una actividad del TPI.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/activity-status-badge/activity-status-badge.md',
    snippet:
      '<generic-activity-status-badge status="in-progress" />\n<generic-activity-status-badge status="overdue" size="sm" />',
  },
  'generic-avatar': {
    selector: 'generic-avatar',
    when: 'Representar a una persona con foto o iniciales.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/avatar/avatar.md',
    snippet:
      '<generic-avatar name="Tamara Leiva" size="lg" ring="gold" [level]="12" />\n<generic-avatar name="Tamara Leiva" size="2xl" ring="primary" />\n<generic-avatar name="Bruno Diaz" src="https://example.com/avatar.png" />',
  },
  'generic-back-link': {
    selector: 'generic-back-link',
    when: 'Volver a la lista desde una pantalla de detalle.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/back-link/back-link.md',
    snippet: '<generic-back-link href="/vitrinas" label="Vitrinas" />',
  },
  'generic-link-card': {
    selector: 'generic-link-card',
    when: 'Tarjeta de navegación a un archivo, línea o comentario, con pista al pasar el mouse.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/link-card/link-card.md',
    snippet:
      '<generic-link-card title="main.ts" meta="Línea 12" hint="Abrir comentario de evaluación" ariaLabel="Abrir comentario en main.ts, línea 12" (activate)="open()" />',
  },
  'generic-page-header': {
    selector: 'generic-page-header',
    when: 'Encabezado de una pantalla: volver, título, subtítulo y acciones.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/page-header/page-header.md',
    snippet:
      '<generic-page-header title="Desafío 3" subtitle="Práctico" backLink="/challenges" backLabel="Desafíos" backPrefix="Volver a">\n  <generic-button actions>Editar</generic-button>\n</generic-page-header>',
  },
  'generic-badge': {
    selector: 'generic-badge',
    when: 'Etiqueta corta de estado o categoría ("Activo", "Borrador").',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/badge/badge.md',
    snippet:
      '<generic-badge tone="success">Activo</generic-badge>\n<generic-badge tone="neutral" appearance="outline">Borrador</generic-badge>\n<generic-badge tone="danger"><generic-icon name="alert" [size]="14" />Vencido</generic-badge>',
  },
  'generic-badge-showcase': {
    selector: 'generic-badge-showcase',
    when: 'Galería de logros obtenidos y pendientes.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/badge-showcase/badge-showcase.md',
    snippet:
      '<generic-badge-showcase [badges]="achievements" (badgeClick)="onBadgeClick($event)" />',
  },
  'generic-breadcrumb': {
    selector: 'generic-breadcrumb',
    when: 'Indicar dónde está la persona en una jerarquía de páginas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/breadcrumb/breadcrumb.md',
    snippet:
      "<generic-breadcrumb\n  [items]=\"[\n    { id: 'courses', label: 'Cursos', href: '/courses' },\n    { id: 'angular', label: 'Angular', href: '/courses/angular' },\n    { id: 'signals', label: 'Signals' }\n  ]\"\n  [showHome]=\"true\"\n  (homeClick)=\"goHome()\"\n  (itemClick)=\"navigate($event)\"\n/>",
  },
  'generic-button': {
    selector: 'generic-button',
    when: 'Cualquier acción: guardar, crear, cancelar, borrar.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/button/button.md',
    snippet:
      '<generic-button variant="primary" (click)="save()">Guardar</generic-button>\n<generic-button variant="ghost" size="sm">Cancelar</generic-button>',
  },
  'generic-callout': {
    selector: 'generic-callout',
    when: 'Aviso fijo dentro de la página: nota, advertencia, éxito o error.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/callout/callout.md',
    snippet:
      '<generic-callout tone="warning">\n  Este endpoint va a dejar de funcionar en la próxima versión.\n</generic-callout>\n\n<generic-callout tone="danger" title="Error de validación">\n  El campo email es obligatorio.\n</generic-callout>',
  },
  'generic-card': {
    selector: 'generic-card',
    when: 'Superficie base para agrupar contenido.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/card/card.md',
    snippet:
      '<generic-card padding="sm">\n  <generic-title [level]="2">Métrica</generic-title>\n</generic-card>\n\n<generic-card emphasis="danger">\n  <generic-title [level]="2">Seguridad y sesión</generic-title>\n  <generic-button tone="danger">Cerrar sesión</generic-button>\n</generic-card>',
  },
  'generic-cell-name': {
    selector: 'generic-cell-name',
    when: 'Celda de tabla con nombre y una línea secundaria.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/cell-name/cell-name.md',
    snippet:
      '<generic-table [columns]="columns" [rows]="rows">\n  <ng-template genericTableCell="name" let-row>\n    <generic-cell-name [name]="row[\'name\']" [sub]="row[\'email\']" />\n  </ng-template>\n</generic-table>',
  },
  'generic-chart': {
    selector: 'generic-chart',
    when: 'Gráfico simple de barras, línea o dona.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/chart/chart.md',
    snippet:
      '<generic-chart\n  type="bar"\n  caption="Entregas por semana"\n  [data]="[{ label: \'Lun\', value: 12 }, { label: \'Mar\', value: 8 }]"\n/>',
  },
  'generic-chat': {
    selector: 'generic-chat',
    when: 'Mostrar una conversación por burbujas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/chat/chat.md',
    snippet:
      "<generic-chat\n  name=\"Tamara Ruiz\"\n  [messages]=\"[\n    { text: '¿Subiste la entrega?', from: 'them' },\n    { text: 'Sí, hace un rato.', from: 'me' }\n  ]\"\n/>",
  },
  'generic-checkbox': {
    selector: 'generic-checkbox',
    when: 'Marcar opciones independientes o aceptar algo antes de enviar.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/checkbox/checkbox.md',
    snippet: '<generic-checkbox label="Acepto el reglamento" [(checked)]="ok" />',
  },
  'generic-code-block': {
    selector: 'generic-code-block',
    when: 'Mostrar código o salida de consola.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/code-block/code-block.md',
    snippet:
      '<generic-code-block\n  language="TypeScript"\n  filename="app.component.ts"\n  code="export class AppComponent {}"\n  (copied)="onCopied()"\n  (copyFailed)="onCopyFailed()"\n/>',
  },
  'generic-coin-counter': {
    selector: 'generic-coin-counter',
    when: 'Saldo principal de monedas del alumno.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/coin-counter/coin-counter.md',
    snippet:
      '<generic-coin-counter [count]="1250" /> <generic-coin-counter [count]="40" size="sm" />',
  },
  'generic-coin-delta': {
    selector: 'generic-coin-delta',
    when: 'Ingreso o gasto de monedas en tablas y movimientos.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/coin-delta/coin-delta.md',
    snippet: '<generic-coin-delta [amount]="20" /> <generic-coin-delta [amount]="-350" />',
  },
  'generic-combobox': {
    selector: 'generic-combobox',
    when: 'Filtro compacto en una barra de herramientas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/combobox/combobox.md',
    snippet:
      "<generic-combobox\n  label=\"Permiso:\"\n  size=\"sm\"\n  [(value)]=\"permission\"\n  [options]=\"[\n    { value: '', label: 'Todos' },\n    { value: 'manager', label: 'Gestor' },\n    { value: 'teacher', label: 'Profesor' }\n  ]\"\n/>",
  },
  'generic-content-card': {
    selector: 'generic-content-card',
    when: 'Ítem de un listado (curso, desafío, archivo) con título y menú.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/content-card/content-card.md',
    snippet:
      '<generic-content-card\n  title="Programación III"\n  subtitle="Comisión A · 1.er cuatrimestre"\n  color="#2563eb"\n  href="/courses/12"\n  [actions]="[{ id: \'copy\', label: \'Copiar código de invitación\' }]"\n  (actionSelect)="run($event)"\n>\n  <generic-progress detail label="Progreso" tone="primary" [value]="40" [showPercent]="true" />\n</generic-content-card>',
  },
  'generic-countdown-timer': {
    selector: 'generic-countdown-timer',
    when: 'Tiempo restante de una actividad cronometrada.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/countdown-timer/countdown-timer.md',
    snippet:
      '<generic-countdown-timer\n  [durationSeconds]="60"\n  [(paused)]="isPaused"\n  (tick)="onTick($event)"\n  (expired)="onExpired()"\n/>',
  },
  'generic-market-hero': {
    selector: 'generic-market-hero',
    when: 'Banner destacado con degradado al abrir una pestaña de la tienda.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/market-hero/market-hero.md',
    snippet:
      '<generic-market-hero tag="Destacado" title="Espada de fuego" tone="gold" [count]="3" [(index)]="i">\n  <span heroValue>1.200 monedas</span>\n  <generic-button heroAction>Comprar</generic-button>\n</generic-market-hero>',
  },
  'generic-course-card': {
    selector: 'generic-course-card',
    when: 'Curso del alumno con nivel, avance y vidas, o curso docente/admin con su estado.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-card/course-card.md',
    snippet:
      '<generic-course-card\n  title="Programación IV"\n  dates="10 mar - 20 jul 2026"\n  [level]="5"\n  [progress]="45"\n  progressLabel="45% · Faltan 550 XP"\n  [lives]="3"\n  [maxLives]="3"\n  href="/courses/12"\n/>',
  },
  'generic-course-header': {
    selector: 'generic-course-header',
    when: 'Encabezado del curso para docentes (estado, fechas, equipo docente y acciones) o alumnos (portada con color de acento, pastilla de nivel y pestañas).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-header/course-header.md',
    snippet:
      '<generic-course-header\n  title="Programación IV"\n  statusLabel="Activo"\n  statusTone="success"\n  meta="29/10/26 — 28/2/27 · Virtual · Equipo docente: Ana Gómez, Bruno Díaz"\n  [tabs]="courseTabs"\n  activeTab="content"\n>\n  <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>\n</generic-course-header>\n\n<generic-course-header\n  variant="student"\n  title="Programación IV"\n  accentColor="#2563eb"\n  [tabs]="studentCourseTabs"\n  activeTab="general"\n>\n  <generic-course-pill aside courseName="Programación IV" [level]="6" [lives]="3" [coins]="120" />\n</generic-course-header>',
  },
  'generic-course-meta-badges': {
    selector: 'generic-course-meta-badges',
    when: 'Dificultad, duración y estado en una tarjeta de curso.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-meta-badges/course-meta-badges.md',
    snippet:
      '<generic-course-meta-badges\n  difficulty="intermediate"\n  durationLabel="4 semanas"\n  status="published"\n/>\n<generic-course-meta-badges status="draft" />',
  },
  'generic-course-modal': {
    selector: 'generic-course-modal',
    when: 'Ficha de un curso del TPI con vidas, monedas y progreso.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-modal/course-modal.md',
    snippet:
      '<generic-course-modal\n  [(open)]="open"\n  kicker="2da Cohorte 2026"\n  title="Progra IV"\n  subtitle="Programación IV"\n  [lives]="3"\n  [maxLives]="3"\n  [coins]="450"\n  [badges]="badges"\n  tone="rosa"\n  [progressValue]="65"\n  actionLabel="Ver curso"\n  (actionClick)="go()"\n/>',
  },
  'generic-course-outline': {
    selector: 'generic-course-outline',
    when: 'Módulos y lecciones de un curso, o las secciones del curso del alumno con estados, subsecciones y acciones.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-outline/course-outline.md',
    snippet:
      '<generic-course-outline\n  [modules]="courseModules"\n  [activeLessonId]="\'l2\'"\n  (lessonClick)="onLessonClick($event)"\n/>\n\n<generic-course-outline\n  [modules]="sections"\n  (markAsRead)="markAsRead($event.lesson)"\n  (start)="start($event.lesson)"\n/>',
  },
  'generic-course-status-badge': {
    selector: 'generic-course-status-badge',
    when: 'Estado de publicación de un curso.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-status-badge/course-status-badge.md',
    snippet:
      '<generic-course-status-badge status="published" />\n<generic-course-status-badge status="draft" size="sm" />',
  },
  'generic-data-list': {
    selector: 'generic-data-list',
    when: 'Datos de un detalle como pares etiqueta–valor.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/data-list/data-list.md',
    snippet:
      "<generic-card>\n  <generic-data-list\n    [items]=\"[\n      { label: 'Cohorte', value: 'MSI 2026 - C1' },\n      { label: 'Modalidad', value: 'Presencial' },\n      { label: 'Horario', value: 'Lun y Mié 18:00' },\n      { label: 'Aula', value: null }\n    ]\"\n  />\n</generic-card>",
  },
  'generic-date-field': {
    selector: 'generic-date-field',
    when: 'Una fecha que siempre se ve como dd/mm/aaaa.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/date-field/date-field.md',
    snippet:
      '<generic-date-field\n  label="Inicio de cursada"\n  min="2026-03-01"\n  max="2026-07-31"\n  [(value)]="start"\n/>',
  },
  'generic-date-time-field': {
    selector: 'generic-date-time-field',
    when: 'Fecha y hora en 24 h.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/date-time-field/date-time-field.md',
    snippet:
      '<generic-date-time-field\n  label="Cierre de entregas"\n  min="2026-03-01T00:00"\n  max="2026-07-31T23:59"\n  [(value)]="dueAt"\n/>',
  },
  'generic-disclosure': {
    selector: 'generic-disclosure',
    when: 'Sección que se abre y se cierra.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/disclosure/disclosure.md',
    snippet:
      '<generic-disclosure\n  title="Programación IV"\n  summary="6 desafíos · 5 publicados"\n  [count]="6"\n  [(open)]="open"\n>\n  <generic-table ... />\n</generic-disclosure>',
  },
  'generic-drawer': {
    selector: 'generic-drawer',
    when: 'Long content or side editing that does not fit an edit view.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/drawer/drawer.md',
    snippet:
      '<generic-drawer\n  [(open)]="isDrawerOpen"\n  [confirmClose]="true"\n  title="Filtros"\n  subtitle="Refiná el listado."\n  (closeRequested)="onCloseRequested()"\n>\n  <p>Contenido del panel lateral.</p>\n  <div footer>\n    <generic-button (click)="isDrawerOpen.set(false)">Aplicar</generic-button>\n  </div>\n</generic-drawer>',
  },
  'generic-dropdown': {
    selector: 'generic-dropdown',
    when: 'Menú de acciones (⋮, "Más acciones").',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/dropdown/dropdown.md',
    snippet:
      "<generic-dropdown\n  label=\"Cuenta\"\n  [items]=\"[{ id: 'profile', label: 'Ver perfil' }, { id: 'out', label: 'Salir', danger: true }]\"\n  (itemSelect)=\"onMenu($event)\"\n/>\n\n<generic-dropdown\n  iconOnly\n  align=\"right\"\n  label=\"Acciones de Ana Torres\"\n  [items]=\"[{ id: 'edit', label: 'Editar' }, { id: 'delete', label: 'Eliminar', danger: true }]\"\n  (itemSelect)=\"onRowAction($event)\"\n/>",
  },
  'generic-edit-view': {
    selector: 'generic-edit-view',
    when: 'Editar un registro de una lista en su propia vista, con cambios sin guardar.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/edit-view/edit-view.md',
    snippet: `<generic-edit-view
  [title]="row.name"
  summary="Entregó el 14/10 18:32 · Intento 2"
  [dirty]="dirty()"
  (cancelled)="close()"
  (save)="save()"
>
  <generic-badge badge tone="gold">Por corregir</generic-badge>
  <generic-input label="Nota" [(value)]="grade" />
</generic-edit-view>`,
  },
  'generic-empty-state': {
    selector: 'generic-empty-state',
    when: 'Lista o vista sin datos, o estado global de página completa (404, sin acceso, organización no disponible, solo escritorio), con una acción opcional.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/empty-state/empty-state.md',
    snippet:
      '<!-- Filtros sin resultados -->\n<generic-empty-state description="Nada coincide con esos filtros.">\n  <svg icon class="tpi-icon" viewBox="0 0 24 24" aria-hidden="true">\n    <circle cx="11" cy="11" r="7" />\n    <path d="m20 20-4-4" />\n  </svg>\n  <generic-button action variant="ghost" size="sm">Limpiar filtros</generic-button>\n</generic-empty-state>\n\n<!-- Vacío con ilustración -->\n<generic-empty-state title="Esta vitrina está vacía." description="Publicá la primera oferta.">\n  <generic-item-icon icon kind="chest" [size]="56" />\n  <generic-button action size="sm">Publicar la primera oferta</generic-button>\n</generic-empty-state>\n\n<!-- Plain: se estira dentro de una card apilada y de altura completa -->\n<generic-card fill stack>\n  <generic-empty-state appearance="plain" title="Sin mensajes." description="Cuando alguien te escriba, lo vas a ver acá.">\n    <generic-icon icon name="inbox" [size]="32" />\n  </generic-empty-state>\n</generic-card>\n\n<!-- Page: estado global de página completa (404); headingLevel y autofocus son opcionales -->\n<generic-empty-state\n  appearance="page"\n  [headingLevel]="1"\n  [autofocus]="true"\n  code="404"\n  title="Página no encontrada"\n  description="La dirección no existe o fue movida."\n>\n  <generic-icon icon name="search" [size]="28" />\n  <generic-button action variant="secondary" size="sm">Volver al inicio</generic-button>\n</generic-empty-state>',
  },
  'generic-file-modal': {
    selector: 'generic-file-modal',
    when: 'Subir archivos arrastrando y soltando.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/file-modal/file-modal.md',
    snippet:
      '<generic-file-modal [(open)]="open" accept=".pdf,.png" (filesChange)="queue = $event">\n  <div footer>\n    <generic-button (click)="upload(queue)">Subir</generic-button>\n  </div>\n</generic-file-modal>',
  },
  'generic-grade-badge': {
    selector: 'generic-grade-badge',
    when: 'Nota 0–100 coloreada según el umbral de aprobación.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/grade-badge/grade-badge.md',
    snippet:
      '<generic-grade-badge [score]="85" />\n<generic-grade-badge [score]="45" [passingThreshold]="70" size="sm" />',
  },
  'generic-icon': {
    selector: 'generic-icon',
    when: 'Cualquier ícono del kit dentro de un botón, badge o texto.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/icon/icon.md',
    snippet: '<generic-icon name="trophy" [size]="24" label="Logro" />',
  },
  'generic-import-button': {
    selector: 'generic-import-button',
    when: 'Abrir el selector nativo de archivos.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/import-button/import-button.md',
    snippet:
      '<generic-import-button accept=".csv,.xlsx" [multiple]="true" (filesSelected)="onImport($event)">\n  Importar CSV\n</generic-import-button>',
  },
  'generic-input': {
    selector: 'generic-input',
    when: 'Texto de una línea en un formulario.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/input/input.md',
    snippet: '<generic-input label="Usuario" placeholder="tami" [(value)]="username" />',
  },
  'generic-insignia-icon': {
    selector: 'generic-insignia-icon',
    when: 'Arte pixel de una insignia.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/insignia-icon/insignia-icon.md',
    snippet:
      '<generic-insignia-icon kind="shield" />\n<generic-insignia-icon kind="trophy" color="#b87333" label="Hito de XP · Bronce" />\n<generic-insignia-icon kind="crown" color="var(--accent-gold-fill)" [size]="40" />',
  },
  'generic-item-icon': {
    selector: 'generic-item-icon',
    when: 'Dibujo de un ítem del juego.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/item-icon/item-icon.md',
    snippet:
      '<generic-item-icon kind="shield" [tier]="charges" label="Escudo" />\n<generic-item-icon kind="coin" [size]="18" />',
  },
  'generic-item-slot': {
    selector: 'generic-item-slot',
    when: 'Ranura de equipamiento.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/item-slot/item-slot.md',
    snippet:
      '<generic-item-slot state="filled" label="Escudo rúnico" (removed)="unequip(0)">\n  <generic-item-icon kind="shield" [tier]="2" />\n</generic-item-slot>\n<generic-item-slot\n  [state]="picking ? \'ready\' : \'empty\'"\n  label="Ranura libre de Prácticos"\n  (placed)="equip(1)"\n/>',
  },
  'generic-item-tile': {
    selector: 'generic-item-tile',
    when: 'Ítem del inventario con cantidad.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/item-tile/item-tile.md',
    snippet:
      '<generic-item-tile\n  label="Escudo rúnico"\n  [quantity]="2"\n  scope="practice"\n  [selected]="pick === \'lab\'"\n  (picked)="pick = \'lab\'"\n>\n  <generic-item-icon kind="shield" [tier]="2" />\n</generic-item-tile>',
  },
  'generic-label-info': {
    selector: 'generic-label-info',
    when: 'Ícono de información junto a la etiqueta de un campo, con una explicación corta en un tooltip.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/label-info/label-info.md',
    snippet:
      '<generic-input label="Puntaje" labelInfo="Puntos que suma el desafío al completarse." />',
  },
  'generic-list-item': {
    selector: 'generic-list-item',
    when: 'Fila de lista con ícono, título, datos y algo a la derecha.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/list-item/list-item.md',
    snippet: `<div role="list">
  <generic-list-item title="Documento" meta="PDF · 2 MB" icon="pdf" [href]="url" />
  <generic-list-item title="Acción" icon="upload" clickable (itemClick)="open()">
    <generic-badge trailing tone="gold">Pendiente</generic-badge>
  </generic-list-item>
</div>`,
  },
  'generic-lesson-header': {
    selector: 'generic-lesson-header',
    when: 'Cabecera de una lección o curso con progreso.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/lesson-header/lesson-header.md',
    snippet:
      '<generic-lesson-header\n  title="Introducción a Angular"\n  subtitle="Señales y componentes standalone"\n  badgeLabel="Módulo 3"\n  tone="primary"\n  [progress]="65"\n/>',
  },
  'generic-course-pill': {
    selector: 'generic-course-pill',
    when: 'Pastilla del curso en la barra superior: la del alumno con nivel, vidas y monedas; la del profesor ([level]="null") con solo el curso. Abre el selector de curso.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-pill/course-pill.md',
    snippet:
      '<generic-course-pill courseName="Programación 5" [level]="6" [lives]="2" [coins]="120" [expanded]="open()" (menuToggle)="open.set(!open())" />',
  },
  'generic-level-badge': {
    selector: 'generic-level-badge',
    when: 'Nivel numérico del alumno.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/level-badge/level-badge.md',
    snippet:
      '<generic-level-badge [level]="7" /> <generic-level-badge [level]="12" tone="secondary" size="lg" />',
  },
  'generic-mascot': {
    selector: 'generic-mascot',
    when: 'Mascota decorativa que reacciona sobre una tarjeta: ingreso, compras, tutor.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/mascot/mascot.md',
    snippet: '<generic-mascot />\n<generic-mascot kind="DOCKER" mood="thinking" inline />',
  },
  'generic-markup-view': {
    selector: 'generic-markup-view',
    when: 'Mostrar con formato un texto en Markdown o HTML escrito por usuarios, sin riesgo de XSS.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/markup-view/markup-view.md',
    snippet:
      '<generic-markup-view [source]="post.body" />\n<generic-markup-view [source]="statement" format="html" [topHeadingLevel]="3" />',
  },
  'generic-math-block': {
    selector: 'generic-math-block',
    when: 'Mostrar una expresión matemática como texto.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/math-block/math-block.md',
    snippet:
      '<generic-math-block expression="E = mc^2" />\n<p>\n  La fórmula <generic-math-block expression="a^2 + b^2 = c^2" display="inline" /> es el teorema de\n  Pitágoras.\n</p>',
  },
  'generic-modal': {
    selector: 'generic-modal',
    when: 'Diálogo centrado: confirmar, formulario corto.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/modal/modal.md',
    snippet:
      '<generic-modal [(open)]="show" title="Confirmar">\n  <generic-text>¿Borrás este registro?</generic-text>\n  <div footer>\n    <generic-button variant="ghost" (click)="show = false">No</generic-button>\n    <generic-button (click)="confirm()">Sí</generic-button>\n  </div>\n</generic-modal>',
  },
  'generic-multiple-choice': {
    selector: 'generic-multiple-choice',
    when: 'Pregunta tipo quiz con respuesta única.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/multiple-choice/multiple-choice.md',
    snippet:
      "<generic-multiple-choice\n  [question]=\"'¿Cuál es la capital de Francia?'\"\n  [options]=\"[\n    { id: 'a', label: 'Madrid' },\n    { id: 'b', label: 'París' },\n    { id: 'c', label: 'Roma' }\n  ]\"\n  [(value)]=\"selected\"\n  [showResult]=\"revealed\"\n  correctOptionId=\"b\"\n/>",
  },
  'generic-navbar': {
    selector: 'generic-navbar',
    when: 'Deprecado: usá generic-sidebar y generic-topbar. Barra superior con marca y links.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/navbar/navbar.md',
    snippet:
      '<generic-navbar\n  brandLabel="PiposLibrary"\n  [items]="[\n    { id: \'home\', label: \'Inicio\' },\n    { id: \'courses\', label: \'Cursos\' }\n  ]"\n  activeId="home"\n  (itemClick)="navigate($event)"\n>\n  <button account type="button">412349</button>\n</generic-navbar>',
  },
  'generic-auction-card': {
    selector: 'generic-auction-card',
    when: 'Tarjeta de la tienda del alumno para una subasta: etapa, modo de puja, oferta líder, tu oferta y el tiempo que queda.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/auction-card/auction-card.md',
    snippet:
      '<generic-auction-card name="Escudo reforzado" kind="shield" [tier]="2" stage="closing" [leadingBid]="380" [winning]="true" [startsAt]="start" [endsAt]="end">\n  <generic-button actions size="sm">Ver subasta</generic-button>\n</generic-auction-card>',
  },
  'generic-goal-card': {
    selector: 'generic-goal-card',
    when: 'Tarjeta de la tienda del alumno para una meta colaborativa: lo recaudado sobre el objetivo, tu aporte y el tiempo que queda.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/goal-card/goal-card.md',
    snippet:
      '<generic-goal-card name="Sala de estudio" [raised]="280" [target]="400" progressLabel="70% · Faltan 120 monedas" [myContribution]="40" [endsAt]="end">\n  <generic-button actions size="sm">Ver meta</generic-button>\n</generic-goal-card>',
  },
  'generic-offer-card': {
    selector: 'generic-offer-card',
    when: 'Oferta del mercado con precio y stock.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/offer-card/offer-card.md',
    snippet:
      '<generic-offer-card\n  name="Escudo rúnico"\n  typeLabel="Escudo"\n  effect="Absorbe 2 fallos"\n  [price]="350"\n  [facts]="[\'10 de 10 disponibles\']"\n>\n  <generic-item-icon art kind="shield" [tier]="2" [size]="44" />\n  <generic-button actions size="sm">Comprar</generic-button>\n</generic-offer-card>',
  },
  'generic-option-cards': {
    selector: 'generic-option-cards',
    when: 'Elegir una opción entre pocas que necesitan explicación.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/option-cards/option-cards.md',
    snippet:
      "<generic-option-cards\n  name=\"challenge-type\"\n  label=\"Tipo de desafío\"\n  [(value)]=\"type\"\n  [options]=\"[\n    { value: 'practice', title: 'Desafío práctico', description: 'Código corregido con pruebas automáticas.', icon: 'scroll' },\n    { value: 'quiz', title: 'Cuestionario teórico', description: 'Preguntas con puntaje.', icon: 'quiz' },\n    { value: 'llm', title: 'Con LLM', description: 'Corrección asistida.', icon: 'scroll', disabled: true, disabledReason: 'No disponible' }\n  ]\"\n/>",
  },
  'generic-otp-input': {
    selector: 'generic-otp-input',
    when: 'Código numérico de verificación.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/otp-input/otp-input.md',
    snippet:
      '<generic-otp-input\n  label="Código de verificación"\n  [length]="6"\n  [(value)]="code"\n  [disabled]="submitting"\n  [error]="codeError"\n  [success]="verified"\n  (completed)="onCodeComplete($event)"\n/>',
  },
  'generic-pagination': {
    selector: 'generic-pagination',
    when: 'Paginar una lista o tabla.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/pagination/pagination.md',
    snippet: '<generic-pagination [(page)]="page" [total]="38" [pageSize]="8" noun="desafíos" />',
  },
  'generic-popover': {
    selector: 'generic-popover',
    when: 'Contenido interactivo flotante junto a un botón.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/popover/popover.md',
    snippet:
      '<generic-popover triggerLabel="Abrir perfil de Ana" placement="right" alignment="start">\n  <generic-avatar popoverTrigger name="Ana Torres" />\n\n  <article class="profile-card">\n    <h2>Ana Torres</h2>\n    <p>&#64;ana</p>\n    <a href="/profile/public/123">Ver perfil</a>\n  </article>\n</generic-popover>',
  },
  'generic-qr-code': {
    selector: 'generic-qr-code',
    when: 'Un enlace o una clave para escanear con el celular, como el alta en una app de autenticación.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/qr-code/qr-code.md',
    snippet:
      '<generic-qr-code [value]="otpauthUrl" label="Código para agregar la cuenta a la app" size="md" />',
  },
  'generic-progress': {
    selector: 'generic-progress',
    when: 'Avance medible de 0 a 100 %.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/progress/progress.md',
    snippet:
      '<generic-progress [value]="xp" [max]="12000" label="XP" [showValue]="true" tone="gold" />\n<generic-progress [value]="72" label="Avance" [showPercent]="true" />\n<generic-progress [value]="3" [max]="5" label="Vidas" [hearts]="true" />',
  },
  'generic-radio-group': {
    selector: 'generic-radio-group',
    when: 'Una opción entre pocas en un formulario.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/radio-group/radio-group.md',
    snippet:
      "<generic-radio-group\n  name=\"plan\"\n  label=\"Elegí tu plan\"\n  [options]=\"[\n    { value: 'free', label: 'Gratis' },\n    { value: 'pro', label: 'Pro', description: 'Acceso completo' },\n    { value: 'team', label: 'Equipo', disabled: true }\n  ]\"\n  [(value)]=\"selectedPlan\"\n/>",
  },
  'generic-rubric-panel': {
    selector: 'generic-rubric-panel',
    when: 'Rúbrica de evaluación por criterios.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/rubric-panel/rubric-panel.md',
    snippet:
      '<generic-rubric-panel\n  [criteria]="rubricCriteria"\n  [readonly]="false"\n  (levelSelect)="onLevelSelect($event)"\n/>',
  },
  'generic-search-field': {
    selector: 'generic-search-field',
    when: 'Buscar dentro de una lista.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/search-field/search-field.md',
    snippet:
      '<generic-search-field [(value)]="query" placeholder="Buscá por nombre o efecto" shortcut="⌘K" />',
  },
  'generic-segmented': {
    selector: 'generic-segmented',
    when: 'Filtro o modo chico con pocas opciones visibles.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/segmented/segmented.md',
    snippet:
      "<generic-segmented\n  label=\"Estado de la oferta\"\n  [(value)]=\"status\"\n  [options]=\"[{ value: 'all', label: 'Todas' }, { value: 'on', label: 'Activas' }]\"\n/>",
  },
  'generic-carousel': {
    selector: 'generic-carousel',
    when: 'Un nivel entre muchos, en una sola línea (dificultad).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/carousel/carousel.md',
    snippet:
      "<generic-carousel\n  label=\"Dificultad\"\n  [(value)]=\"difficulty\"\n  [options]=\"[{ value: 'easy', label: 'Fácil' }, { value: 'hard', label: 'Difícil' }]\"\n/>",
  },
  'generic-steps-carousel': {
    selector: 'generic-steps-carousel',
    when: 'Guía de ayuda paso a paso, con capturas, progreso y visor de pantalla completa.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/steps-carousel/steps-carousel.md',
    snippet:
      '<generic-steps-carousel\n  [guide]="guide"\n  showHelpCenterLink\n  (suggestionSelected)="search($event)"\n  (openScreen)="goTo($event)"\n  (viewInHelpCenter)="openHelpCenter()"\n/>',
  },
  'generic-step-viewer': {
    selector: 'generic-step-viewer',
    when: 'Ampliar una captura de la guía a pantalla completa, con sus zonas destacadas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/steps-carousel/step-viewer.md',
    snippet:
      '<generic-step-viewer\n  [steps]="steps"\n  [(open)]="viewerOpen"\n  [(startIndex)]="viewerIndex"\n  (closed)="onViewerClosed()"\n/>',
  },
  'generic-chip-select': {
    selector: 'generic-chip-select',
    when: 'Elegir un valor en una fila densa (por ejemplo un encabezado) sin el aspecto de campo completo.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/chip-select/chip-select.md',
    snippet: '<generic-chip-select ariaLabel="Bioma" [options]="biomes" [(value)]="biome" />',
  },
  'generic-select': {
    selector: 'generic-select',
    when: 'Elegir un valor de una lista en un formulario.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/select/select.md',
    snippet:
      '<generic-select label="Curso" placeholder="Elegí uno" [options]="courses" [(value)]="courseId" />',
  },
  'generic-app-shell': {
    selector: 'generic-app-shell',
    when: 'Marco de la app: riel lateral plegable, encabezado con cuenta y panel de contenido.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/app-shell/app-shell.md',
    snippet:
      '<generic-app-shell [items]="items" [activeId]="current()" [(expanded)]="open" accountInitials="NA">\n  <img shellBrand src="logo.svg" alt="TUP" />\n  <router-outlet />\n</generic-app-shell>',
  },
  'generic-sidebar': {
    selector: 'generic-sidebar',
    when: 'Navegación principal de la app: riel lateral (barra inferior en celular).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/sidebar/sidebar.md',
    snippet:
      "<generic-sidebar\n  [items]=\"[\n    { id: 'home', path: '/inicio', label: 'Inicio', icon: 'home' },\n    { id: 'courses', path: '/cursos', label: 'Cursos', icon: 'book' }\n  ]\"\n  [activeId]=\"current()\"\n  [nativeNavigation]=\"false\"\n  (itemClick)=\"navigate($event)\"\n/>",
  },
  'generic-skeleton': {
    selector: 'generic-skeleton',
    when: 'Anticipar la forma del contenido mientras carga.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/skeleton/skeleton.md',
    snippet: '<generic-skeleton variant="card" /> <generic-skeleton [lines]="3" />',
  },
  'generic-form-skeleton': {
    selector: 'generic-form-skeleton',
    when: 'Esqueleto completo para pantallas de carga de formularios y editores.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/form-skeleton/form-skeleton.md',
    snippet:
      '<generic-form-skeleton layout="split" label="Cargando formulario" showSteps showActions />',
  },
  'generic-steps-skeleton': {
    selector: 'generic-steps-skeleton',
    when: 'Esqueleto de la tira de pasos en el encabezado mientras carga un alta.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/form-skeleton/form-skeleton.md',
    snippet: '<generic-steps-skeleton [count]="3" />',
  },
  'generic-spinner': {
    selector: 'generic-spinner',
    when: 'Indicar que algo carga sin conocer la forma ni el avance.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/spinner/spinner.md',
    snippet: '<generic-spinner size="lg" label="Guardando cambios" />',
  },
  'generic-star-rating': {
    selector: 'generic-star-rating',
    when: 'Calificar o mostrar una calificación con estrellas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/star-rating/star-rating.md',
    snippet:
      '<generic-star-rating [(value)]="rating" max="5" label="Calificación del curso" />\n<generic-star-rating [value]="4" readonly size="sm" label="Calificación promedio" />',
  },
  'generic-stat': {
    selector: 'generic-stat',
    when: 'Un número destacado (KPI).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/stat/stat.md',
    snippet:
      '<generic-stat label="Alumnos" [value]="128" hint="+12 esta semana" icon="user" tone="primary" />',
  },
  'generic-status-icon': {
    selector: 'generic-status-icon',
    when: 'Para marcar un estado (info, éxito, aviso, error) junto a un texto propio, fuera de un callout o un toast.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/status-icon/status-icon.md',
    snippet: '<generic-status-icon tone="warning" [size]="18" /> Faltan 2 entregas',
  },
  'generic-stepper': {
    selector: 'generic-stepper',
    when: 'Pasos de un flujo (alta, onboarding).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/stepper/stepper.md',
    snippet:
      "<generic-stepper\n  [steps]=\"[{ id: 'a', label: 'Datos' }, { id: 'b', label: 'Pago' }]\"\n  [currentIndex]=\"1\"\n  (stepClick)=\"go($event.index)\"\n/>",
  },
  'generic-streak-flame': {
    selector: 'generic-streak-flame',
    when: 'Racha de días consecutivos.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/streak-flame/streak-flame.md',
    snippet:
      '<generic-streak-flame [days]="12" /> <generic-streak-flame [days]="0" [active]="false" />',
  },
  'generic-subtitle': {
    selector: 'generic-subtitle',
    when: 'Línea secundaria debajo de un título.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/subtitle/subtitle.md',
    snippet: '<generic-subtitle>Resumen de actividad de los 12 grupos</generic-subtitle>',
  },
  'generic-survey': {
    selector: 'generic-survey',
    when: 'Encuesta de varias preguntas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/survey/survey.md',
    snippet:
      '<generic-survey\n  title="Feedback de la unidad"\n  [questions]="questions"\n  [(value)]="answers"\n  (submitted)="save($event)"\n/>',
  },
  'generic-switch': {
    selector: 'generic-switch',
    when: 'Sí/no que se aplica al instante (tema, preferencias).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/switch/switch.md',
    snippet: '<generic-switch label="Tema oscuro" [(checked)]="dark" />',
  },
  'generic-table': {
    selector: 'generic-table',
    when: 'Muchas filas comparables con búsqueda, filtros y orden.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/table/table.md',
    snippet:
      '<generic-table\n  [columns]="[\n    { key: \'name\', header: \'Nombre\', sortable: true },\n    { key: \'role\', header: \'Rol\', filterable: true },\n    { key: \'xp\', header: \'XP\', sortable: true, align: \'right\' }\n  ]"\n  [rows]="students"\n  (rowClick)="open($event)"\n/>\n\n<generic-table\n  [columns]="columns"\n  [rows]="students"\n  actionsMode="menu"\n  [rowTone]="tone"\n  [separatorRow]="isCutoff"\n  [total]="total()"\n  [(page)]="page"\n>\n  <ng-template genericTableSeparator let-row>{{ row.label }}</ng-template>\n</generic-table>\n…',
  },
  'generic-tabs': {
    selector: 'generic-tabs',
    when: 'Cambiar entre vistas de la misma página.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/tabs/tabs.md',
    snippet:
      '<generic-tabs\n  idPrefix="account"\n  [tabs]="[{ id: \'overview\', label: \'Resumen\' }, { id: \'stats\', label: \'Estadísticas\', icon: \'trophy\' }]"\n  [(activeId)]="activeTab"\n  (tabChange)="onTabChange($event)"\n/>\n<section\n  id="account-panel-overview"\n  role="tabpanel"\n  aria-labelledby="account-tab-overview"\n  tabindex="0"\n>\n  Contenido del panel\n</section>',
  },
  'generic-text': {
    selector: 'generic-text',
    when: 'Párrafos de cuerpo, ayudas y copy largo.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/text/text.md',
    snippet:
      '<generic-text>El ranking se actualiza cada noche.</generic-text>\n<generic-text [muted]="true" size="sm">Sin datos todavía.</generic-text>',
  },
  'generic-textarea': {
    selector: 'generic-textarea',
    when: 'Texto largo en un formulario.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/textarea/textarea.md',
    snippet:
      '<generic-textarea\n  label="Comentario"\n  placeholder="Escribí tu opinión..."\n  [showCount]="true"\n  [maxLength]="280"\n  [(value)]="comment"\n/>',
  },
  'generic-time-field': {
    selector: 'generic-time-field',
    when: 'Hora del día en 24 h.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/time-field/time-field.md',
    snippet: '<generic-time-field label="Hora de inicio" [minuteStep]="15" [(value)]="start" />',
  },
  'generic-title': {
    selector: 'generic-title',
    when: 'Título de página o sección.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/title/title.md',
    snippet:
      '<generic-title>Panel principal</generic-title>\n<generic-title [level]="2" tone="secondary">Sección</generic-title>',
  },
  'generic-topbar': {
    selector: 'generic-topbar',
    when: 'Fila fina sobre la página, junto al sidebar: recorrido a la izquierda; campana, mensajes y cuenta a la derecha.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/topbar/topbar.md',
    snippet:
      '<generic-topbar [notifications]="3" [messages]="0" (notificationsClick)="openInbox()">\n  <generic-breadcrumb [items]="trail" />\n  <generic-account-menu end compact [user]="user">…</generic-account-menu>\n</generic-topbar>',
  },
  'generic-tooltip': {
    selector: 'generic-tooltip',
    when: 'Ayuda corta de texto al pasar el mouse o con foco.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/tooltip/tooltip.md',
    snippet:
      '<generic-tooltip text="Guarda los cambios" position="bottom">\n  <generic-button>Guardar</generic-button>\n</generic-tooltip>',
  },
  'generic-type-card': {
    selector: 'generic-type-card',
    when: 'Versión anterior de las tarjetas de opción.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/type-card/type-card.md',
    snippet:
      '<div class="tpi-type-pick">\n  <generic-type-card\n    title="Desafío práctico"\n    description="Código corregido con pruebas automáticas."\n    [selected]="type() === \'practice\'"\n    (picked)="type.set(\'practice\')"\n  >\n    <svg icon class="tpi-icon" viewBox="0 0 24 24" aria-hidden="true">\n      <path d="m16 18 6-6-6-6" />\n      <path d="m8 6-6 6 6 6" />\n    </svg>\n  </generic-type-card>\n</div>',
  },
  'generic-view-toggle': {
    selector: 'generic-view-toggle',
    when: 'Alternar una lista entre tarjetas y grilla.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/view-toggle/view-toggle.md',
    snippet: '<generic-view-toggle [(mode)]="view" />',
  },
  'generic-wallet': {
    selector: 'generic-wallet',
    when: 'Chip compacto de saldo en barras y tarjetas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/wallet/wallet.md',
    snippet:
      '<generic-wallet [amount]="balance()" /> <generic-wallet amount="1.240" unit="puntos" />',
  },
  'generic-xp-bar': {
    selector: 'generic-xp-bar',
    when: 'Experiencia del nivel actual.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/xp-bar/xp-bar.md',
    snippet:
      '<generic-xp-bar [currentXp]="320" [levelXp]="500" [level]="4" />\n<generic-xp-bar [currentXp]="80" [levelXp]="100" tone="primary" />',
  },
  'generic-color-field': {
    selector: 'generic-color-field',
    when: 'Elegir un color hexadecimal con muestra visual y selector nativo.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/color-field/color-field.md',
    snippet:
      '<generic-color-field label="Color de la sección" swatchLabel="Elegir color" [(value)]="color" />',
  },
  'generic-confirm-modal': {
    selector: 'generic-confirm-modal',
    when: 'Confirmar o cancelar una acción puntual o destructiva en un diálogo.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/confirm-modal/confirm-modal.md',
    snippet:
      '<generic-confirm-modal [(open)]="open" title="Eliminar entrega" message="No se puede deshacer." confirmLabel="Eliminar" destructive (confirmed)="remove()" />',
  },
  'generic-icon-picker': {
    selector: 'generic-icon-picker',
    when: 'Elegir un ícono, sprite o ilustración entre un conjunto cerrado con vista previa grande.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/icon-picker/icon-picker.md',
    snippet:
      '<generic-icon-picker label="Ícono del desafío" [options]="icons" [(value)]="icon">\\n  <ng-template genericIconPickerPreview let-option>\\n    <generic-item-icon [kind]="option.value" [size]="40" />\\n  </ng-template>\\n</generic-icon-picker>',
  },
  'generic-tag-input': {
    selector: 'generic-tag-input',
    when: 'Cargar varias etiquetas cortas con sugerencias y límite opcional.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/tag-input/tag-input.md',
    snippet:
      '<generic-tag-input label="Etiquetas" [maxTags]="5" [suggestions]="suggestions" [(value)]="tags" (query)="onQuery($event)" />',
  },
  'generic-markdown-editor': {
    selector: 'generic-markdown-editor',
    when: 'Escribir un enunciado o texto largo en Markdown con barra de formato y vista previa.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/markdown-editor/markdown-editor.md',
    snippet:
      '<generic-markdown-editor label="Enunciado" [(value)]="markdown" [(mode)]="editorMode">\n  <ng-template genericMarkdownPreview let-markdown>\n    <generic-markup-view [source]="markdown" />\n  </ng-template>\n</generic-markdown-editor>\n\n<generic-markdown-editor label="Respuesta" variant="wysiwyg" [(value)]="answer" />',
  },
  'generic-mention-input': {
    selector: 'generic-mention-input',
    when: 'Escribir un mensaje o comentario sugiriendo personas o entidades al tipear @.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/mention-input/mention-input.md',
    snippet:
      '<generic-mention-input label="Mensaje" listLabel="Integrantes" [options]="matches" [(value)]="message" (query)="search($event)" />',
  },
  'generic-ranking-leaderboard': {
    selector: 'generic-ranking-leaderboard',
    when: 'Tabla de posiciones del curso con podio opcional, XP, avance y vidas perdidas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/ranking-leaderboard/ranking-leaderboard.md',
    snippet:
      '<generic-ranking-leaderboard caption="Ranking del curso" [items]="rows" currentUserId="u2" />',
  },
  'generic-curriculum-graph': {
    selector: 'generic-curriculum-graph',
    when: 'Mapa 2D interactivo de unidades y correlatividades con zoom, minimapa y modo conexión.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/curriculum-graph/curriculum-graph.md',
    snippet:
      '<generic-curriculum-graph caption="Mapa del curso" [nodes]="nodes" [edges]="edges" [connectMode]="connecting" (connect)="addEdge($event)" />',
  },
  genericIconButton: {
    selector: 'genericIconButton',
    when: 'Botón cuadrado con solo un ícono y sin variante de color.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/icon-button/icon-button.md',
    snippet:
      '<button genericIconButton type="button" aria-label="Descargar">\n  <svg class="tpi-icon tpi-icon-sm" viewBox="0 0 24 24" aria-hidden="true">\n    <path d="M12 15V3" />\n  </svg>\n</button>',
  },
  'generic-copy-button': {
    selector: 'generic-copy-button',
    when: 'Copiar un texto al portapapeles con confirmación accesible.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/copy-button/copy-button.md',
    snippet: '<generic-copy-button [value]="walletAddress" />',
  },
  'generic-data-diff': {
    selector: 'generic-data-diff',
    when: 'Mostrar qué cambió entre dos versiones de un registro.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/data-diff/data-diff.md',
    snippet: '<generic-data-diff [before]="previous" [after]="current" caption="Cambios" />',
  },
  'generic-citation-list': {
    selector: 'generic-citation-list',
    when: 'Listar las fuentes que respaldan una respuesta.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/citation-list/citation-list.md',
    snippet: '<generic-citation-list [citations]="sources" mode="popover" />',
  },
  'generic-file-tree': {
    selector: 'generic-file-tree',
    when: 'Explorar archivos y carpetas con teclado.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/file-tree/file-tree.md',
    snippet: '<generic-file-tree [nodes]="files" ariaLabel="Archivos del proyecto" />',
  },
  'generic-palette-picker': {
    selector: 'generic-palette-picker',
    when: 'Elegir un color entre preajustes o a medida.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/palette-picker/palette-picker.md',
    snippet:
      '<generic-palette-picker [(value)]="color" [presets]="presets" ariaLabel="Color del curso" />',
  },
  'generic-reorder-list': {
    selector: 'generic-reorder-list',
    when: 'Reordenar una lista con teclado o arrastrando.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/reorder-list/reorder-list.md',
    snippet:
      '<generic-reorder-list [items]="sections" ariaLabel="Secciones" (reordered)="onReorder($event)" />',
  },
  'generic-widget': {
    selector: 'generic-widget',
    when: 'Contenedor de un widget del home: título, menú ⋮ para cambiar tamaño o quitar, y pie opcional.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/widget/widget.md',
    snippet:
      '<generic-widget title="Calificaciones" size="mini" (sizeChange)="size.set($event)" (removed)="remove()">…</generic-widget>',
  },
  'generic-at-risk-students-widget': {
    selector: 'generic-at-risk-students-widget',
    when: 'Widget del home docente con los alumnos en riesgo alto o medio de todos los cursos, ordenados por urgencia.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/at-risk-students-widget/at-risk-students-widget.md',
    snippet:
      '<generic-at-risk-students-widget [items]="students" size="large" (notify)="remind($event)" />',
  },
  'generic-today-class-widget': {
    selector: 'generic-today-class-widget',
    when: 'Widget del home docente para tomar asistencia de las clases del día y seguir en vivo la clase abierta.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/today-class-widget/today-class-widget.md',
    snippet:
      '<generic-today-class-widget [classes]="classes" [openClass]="openClass" size="medium" (take)="start($event)" (closeClass)="confirmClose($event)" />',
  },
  'generic-to-resolve-widget': {
    selector: 'generic-to-resolve-widget',
    when: 'Widget del home docente con las apelaciones y las solicitudes de inscripción pendientes de todos los cursos.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/to-resolve-widget/to-resolve-widget.md',
    snippet:
      '<generic-to-resolve-widget [appeals]="appeals" [requests]="requests" size="large" (resolveAppeal)="open($event)" (reviewRequests)="review($event)" />',
  },
  'generic-course-attendance-widget': {
    selector: 'generic-course-attendance-widget',
    when: 'Widget del home docente con la asistencia promedio de cada curso contra el mínimo para regularizar y, en grande, los alumnos bajo el mínimo.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/course-attendance-widget/course-attendance-widget.md',
    snippet:
      '<generic-course-attendance-widget [courses]="courses" [students]="belowMinimum" [minimum]="70" size="large" (emptyActionClicked)="take()" />',
  },
  'generic-attendance-widget': {
    selector: 'generic-attendance-widget',
    when: 'Widget del home con la asistencia por materia: porcentaje y una barra con el color de la materia.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/attendance-widget/attendance-widget.md',
    snippet:
      '<generic-attendance-widget [items]="attendance" size="large" (actionClicked)="openAttendance()" />',
  },
  'generic-backpack-widget': {
    selector: 'generic-backpack-widget',
    when: 'Widget del home con la mochila: el dibujo de la mochila y los ítems agrupados por materia.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/backpack-widget/backpack-widget.md',
    snippet:
      '<generic-backpack-widget [groups]="backpack" size="large" (actionClicked)="openBackpack()" />',
  },
  'generic-calendar-widget': {
    selector: 'generic-calendar-widget',
    when: 'Widget del home con el calendario del mes y las fechas de cierre próximas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/calendar-widget/calendar-widget.md',
    snippet: '<generic-calendar-widget [events]="events" [(month)]="visibleMonth" size="medium" />',
  },
  'generic-graded-work-widget': {
    selector: 'generic-graded-work-widget',
    when: 'Widget del home con calificaciones o últimas entregas (mismo componente, otro título).',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/graded-work-widget/graded-work-widget.md',
    snippet:
      '<generic-graded-work-widget [items]="grades" size="medium" (actionClicked)="openGrades()" />',
  },
  'generic-pending-challenges-widget': {
    selector: 'generic-pending-challenges-widget',
    when: 'Widget del home con los desafíos abiertos: uno destacado y el resto por fecha de cierre.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/pending-challenges-widget/pending-challenges-widget.md',
    snippet:
      '<generic-pending-challenges-widget [items]="challenges" size="large" (start)="open($event)" />',
  },
  'generic-pending-corrections-widget': {
    selector: 'generic-pending-corrections-widget',
    when: 'Widget del home docente con las entregas para corregir, agrupadas por desafío y ordenadas por vencimiento.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/pending-corrections-widget/pending-corrections-widget.md',
    snippet:
      '<generic-pending-corrections-widget [items]="corrections" size="large" (correct)="open($event)" />',
  },
  'generic-pending-surveys-widget': {
    selector: 'generic-pending-surveys-widget',
    when: 'Widget del home con las encuestas que faltan responder, con su estado «Pendiente».',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/pending-surveys-widget/pending-surveys-widget.md',
    snippet:
      '<generic-pending-surveys-widget [items]="surveys" size="large" (actionClicked)="openSurveys()" />',
  },
  'generic-widget-grid': {
    selector: 'generic-widget-grid',
    when: 'Grilla de 4 columnas del home: mini ocupa 1, medio 2 y grande la fila; vacía muestra la caja para agregar.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/widget-grid/widget-grid.md',
    snippet:
      '<generic-widget-grid [empty]="widgets.length === 0" (addRequested)="openPicker()">…</generic-widget-grid>',
  },
  'generic-widget-picker': {
    selector: 'generic-widget-picker',
    when: 'Contenido del drawer «Agregar widgets»: filas que se abren para elegir tamaño, ver vista previa y agregar.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/widget-picker/widget-picker.md',
    snippet:
      '<generic-widget-picker [options]="available" [preview]="preview" (add)="addWidget($event)" />',
  },
  'generic-widget-row': {
    selector: 'generic-widget-row',
    when: 'Fila de una lista dentro de un widget: título, subtítulo y un valor a la derecha.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/widget-row/widget-row.md',
    snippet:
      '<generic-widget-row title="Parcial" subtitle="BASE DE DATOS I · 5 nov" value="95 / 100" tone="success" />',
  },
  'generic-timeline': {
    selector: 'generic-timeline',
    when: 'Mostrar eventos en orden cronológico.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/timeline/timeline.md',
    snippet: '<generic-timeline [items]="events" ariaLabel="Evidencias" />',
  },
  'generic-profile-header': {
    selector: 'generic-profile-header',
    when: 'Portada de la página de perfil: banner, foto, nombre con rol, correo, descripción y pestañas.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/profile-header/profile-header.md',
    snippet:
      '<generic-profile-header name="Alumno2 Tpi" roleLabel="Alumno" memberSinceLabel="Miembro desde 29/10/26" [tabs]="tabs" [editable]="true" (changePhoto)="openPhotoPicker()" />',
  },
  'generic-user-mini-profile': {
    selector: 'generic-user-mini-profile',
    when: 'Resumir a una persona con su nivel y racha.',
    doc: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/blob/develop/projects/tpi-ui/lib/user-mini-profile/user-mini-profile.md',
    snippet: '<generic-user-mini-profile [user]="user" mode="card" />',
  },
};
