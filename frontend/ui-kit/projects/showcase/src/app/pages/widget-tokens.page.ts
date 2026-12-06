import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import {
  AppearanceService,
  COURSE_COLOR_NAMES,
  CourseColorName,
  GenericAtRiskStudent,
  GenericAttendanceCourse,
  GenericAttendanceWidget,
  GenericBackpackCourse,
  GenericBackpackShortcutWidget,
  GenericButtonStyle,
  GenericCalendarEvent,
  GenericCalendarLocale,
  GenericCalendarWidget,
  GenericCourseCard,
  GenericCourseDot,
  GenericCourseStrip,
  GenericDashboardGrid,
  GenericDashboardItem,
  GenericDashboardLayoutItem,
  GenericDrawer,
  GenericGradeEntry,
  GenericGradesCourse,
  GenericGradesWidget,
  GenericHomeRole,
  GenericHomeWidgetId,
  GenericIcon,
  GenericMoreLink,
  GenericPendingAppeal,
  GenericPendingChallenge,
  GenericPendingChallengesWidget,
  GenericPendingCorrection,
  GenericPendingEnrollmentGroup,
  GenericPendingSurvey,
  GenericSegmented,
  GenericSegmentedOption,
  GenericStatNumber,
  GenericStatusLabel,
  GenericStoryBars,
  GenericStudentsAtRiskWidget,
  GenericSubtitle,
  GenericSurveysWidget,
  GenericTitle,
  GenericTodayClass,
  GenericTodayClassCourse,
  GenericTodayClassWidget,
  GenericToGradeWidget,
  GenericToResolveWidget,
  GenericWidgetActionRow,
  GenericWidgetCard,
  GenericWidgetLayout,
  GenericWidgetPicker,
  GenericWidgetPickerSelection,
  PROFESSOR_WIDGET_PICKER_OPTIONS,
  STUDENT_WIDGET_PICKER_OPTIONS,
  ThemeService,
  WIDGET_ACCENT_NAMES,
  WidgetAccentService,
} from '@2026-p4-fe/ui/public-api';

interface TokenEntry {
  readonly name: string;
  readonly role: string;
}

interface CourseSwatch {
  readonly id: CourseColorName;
  readonly label: string;
  readonly sample: string;
  readonly progress: number;
}

/** Showcase page: Aula Quest design tokens with live accent, theme, and style selectors. */
@Component({
  selector: 'tpi-showcase-widget-tokens',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericAttendanceWidget,
    GenericBackpackShortcutWidget,
    GenericButtonStyle,
    GenericCalendarWidget,
    GenericCourseCard,
    GenericCourseDot,
    GenericCourseStrip,
    GenericDashboardGrid,
    GenericDashboardItem,
    GenericDrawer,
    GenericGradesWidget,
    GenericIcon,
    GenericMoreLink,
    GenericPendingChallengesWidget,
    GenericSegmented,
    GenericStatNumber,
    GenericStatusLabel,
    GenericStoryBars,
    GenericStudentsAtRiskWidget,
    GenericSubtitle,
    GenericSurveysWidget,
    GenericTitle,
    GenericTodayClassWidget,
    GenericToGradeWidget,
    GenericToResolveWidget,
    GenericWidgetActionRow,
    GenericWidgetCard,
    GenericWidgetPicker,
  ],
  templateUrl: './widget-tokens.page.html',
  styleUrl: './widget-tokens.page.css',
})
export class WidgetTokensPage {
  readonly theme = inject(ThemeService);
  readonly appearance = inject(AppearanceService);
  readonly widgetAccent = inject(WidgetAccentService);
  readonly autoSlide = signal(0);
  readonly manualSlide = signal(1);
  readonly loadingDemo = signal(false);
  readonly emptyDemo = signal(false);
  readonly lastAction = signal('');
  readonly challengeMode = signal<'3' | '1' | '0'>('3');

  readonly challengeModeOptions: GenericSegmentedOption[] = [
    { value: '3', label: '3 desafíos' },
    { value: '1', label: '1 desafío' },
    { value: '0', label: '0 (vacío)' },
  ];

  readonly sampleChallenges: readonly GenericPendingChallenge[] = [
    {
      id: 'ch-1',
      title: 'Consultas con JOIN y subconsultas',
      course: 'Base de Datos I',
      courseColor: 'petroleo',
      closesAt: new Date(2026, 10, 23, 23, 59),
      daysLeft: 2,
      urgent: true,
    },
    {
      id: 'ch-2',
      title: 'Recursividad en listas',
      course: 'Programación IV',
      courseColor: 'lila',
      closesAt: new Date(2026, 10, 25, 23, 59),
      daysLeft: 4,
      urgent: false,
    },
    {
      id: 'ch-3',
      title: 'Árboles binarios de búsqueda',
      course: 'Algoritmos',
      courseColor: 'menta',
      closesAt: new Date(2026, 10, 28, 23, 59),
      daysLeft: 7,
      urgent: false,
    },
  ];

  // Mis cursos demo (3, 5 y 8 cursos + nombre largo)
  readonly myCoursesCount = signal<'3' | '5' | '8'>('5');
  readonly allMyCourses: readonly {
    readonly id: string;
    readonly title: string;
    readonly dates: string;
    readonly level: number;
    readonly progress: number;
    readonly progressLabel: string;
    readonly lives: number;
    readonly maxLives: number;
    readonly color: CourseColorName;
  }[] = [
    {
      id: 'mc-1',
      title: 'Base de Datos I',
      dates: '10 mar - 20 jul 2026',
      level: 4,
      progress: 65,
      progressLabel: '65% · Faltan 120 XP',
      lives: 3,
      maxLives: 3,
      color: 'lila',
    },
    {
      id: 'mc-2',
      title: 'Programación IV',
      dates: '10 mar - 20 jul 2026',
      level: 5,
      progress: 30,
      progressLabel: '30% · Faltan 175 XP',
      lives: 3,
      maxLives: 3,
      color: 'petroleo',
    },
    {
      id: 'mc-3',
      title: 'Metodología de Sistemas II 2026',
      dates: '12 mar - 24 jul 2026',
      level: 3,
      progress: 48,
      progressLabel: '48% · Faltan 210 XP',
      lives: 2,
      maxLives: 3,
      color: 'rosa',
    },
    {
      id: 'mc-4',
      title: 'Análisis Matemático I',
      dates: '10 mar - 18 jul 2026',
      level: 2,
      progress: 80,
      progressLabel: '80% · Faltan 60 XP',
      lives: 1,
      maxLives: 3,
      color: 'menta',
    },
    {
      id: 'mc-5',
      title: 'Sistemas Operativos',
      dates: '14 mar - 22 jul 2026',
      level: 4,
      progress: 22,
      progressLabel: '22% · Faltan 310 XP',
      lives: 3,
      maxLives: 3,
      color: 'lima',
    },
    {
      id: 'mc-6',
      title: 'Arquitectura de Computadoras',
      dates: '11 mar - 20 jul 2026',
      level: 3,
      progress: 55,
      progressLabel: '55% · Faltan 140 XP',
      lives: 3,
      maxLives: 3,
      color: 'pizarra',
    },
    {
      id: 'mc-7',
      title: 'Física I',
      dates: '10 mar - 18 jul 2026',
      level: 2,
      progress: 40,
      progressLabel: '40% · Faltan 190 XP',
      lives: 2,
      maxLives: 3,
      color: 'lila',
    },
    {
      id: 'mc-8',
      title: 'Redes de Datos',
      dates: '15 mar - 25 jul 2026',
      level: 6,
      progress: 90,
      progressLabel: '90% · Faltan 35 XP',
      lives: 3,
      maxLives: 3,
      color: 'petroleo',
    },
  ];

  readonly visibleMyCourses = computed(() =>
    this.allMyCourses.slice(0, Number(this.myCoursesCount())),
  );

  // Fase 5 · Grilla "Mi resumen" (GridStack vía GenericDashboardGrid) + Selector de widgets
  readonly homeRole = signal<GenericHomeRole>('student');
  readonly homeCustomizing = signal(false);
  readonly homePickerOpen = signal(false);
  readonly boardVersion = signal(0);

  private defaultDashboardFor(role: GenericHomeRole): GenericDashboardLayoutItem[] {
    if (role === 'professor') {
      return [
        { id: 'today-class', x: 0, y: 0, w: 2, h: 1, minW: 2, maxW: 2, minH: 1, maxH: 1 },
        { id: 'to-grade', x: 0, y: 1, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 1 },
        { id: 'calendar', x: 2, y: 0, w: 2, h: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 },
        { id: 'at-risk', x: 0, y: 2, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 1 },
        { id: 'to-resolve', x: 2, y: 2, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 1 },
      ];
    }
    return [
      { id: 'challenges', x: 0, y: 0, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 2 },
      { id: 'surveys', x: 0, y: 1, w: 1, h: 1, minW: 1, maxW: 1, minH: 1, maxH: 1 },
      { id: 'backpack', x: 1, y: 1, w: 1, h: 1, minW: 1, maxW: 1, minH: 1, maxH: 1 },
      { id: 'calendar', x: 2, y: 0, w: 2, h: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 },
      { id: 'grades', x: 0, y: 2, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 1 },
      { id: 'attendance', x: 2, y: 2, w: 2, h: 1, minW: 1, maxW: 4, minH: 1, maxH: 1 },
    ];
  }

  readonly studentDashboard = signal<readonly GenericDashboardLayoutItem[]>(
    this.defaultDashboardFor('student'),
  );
  readonly professorDashboard = signal<readonly GenericDashboardLayoutItem[]>(
    this.defaultDashboardFor('professor'),
  );

  readonly activeDashboard = computed(() =>
    this.homeRole() === 'professor' ? this.professorDashboard() : this.studentDashboard(),
  );

  readonly availableHomePickerOptions = computed(() => {
    const present = new Set(this.activeDashboard().map(w => w.id));
    const catalog =
      this.homeRole() === 'professor'
        ? PROFESSOR_WIDGET_PICKER_OPTIONS
        : STUDENT_WIDGET_PICKER_OPTIONS;
    const missing = catalog.filter(opt => !present.has(opt.id as GenericHomeWidgetId));
    return missing.length > 0 ? missing : catalog;
  });

  sizeFromCoords(item: GenericDashboardLayoutItem): GenericWidgetLayout {
    if (item.w >= 4) return '4x1';
    if (item.w >= 2 && item.h >= 2) return '2x2';
    if (item.w >= 2) return '2x1';
    if (item.h >= 2) return '1x2';
    return '1x1';
  }

  onDashboardLayoutChange(next: readonly GenericDashboardLayoutItem[]): void {
    if (this.homeRole() === 'professor') {
      this.professorDashboard.set(next);
    } else {
      this.studentDashboard.set(next);
    }
  }

  onHomeRoleChange(role: GenericHomeRole): void {
    this.homeRole.set(role);
    this.boardVersion.update(v => v + 1);
  }

  removeDashboardWidget(id: string): void {
    const target =
      this.homeRole() === 'professor' ? this.professorDashboard : this.studentDashboard;
    target.update(list => list.filter(w => w.id !== id));
    this.lastAction.set('Quitar widget: ' + id);
  }

  onHomePickerDragStart(): void {
    // Close the drawer on the next tick so the browser captures the drag ghost image first.
    setTimeout(() => this.homePickerOpen.set(false), 0);
  }

  addDashboardWidget(selection: GenericWidgetPickerSelection): void {
    const [wStr, hStr] = selection.size.split('x');
    const w = Number(wStr) || 1;
    const h = Number(hStr) || 1;
    const defaults = this.defaultDashboardFor(this.homeRole());
    const tpl = defaults.find(d => d.id === selection.id);
    const target =
      this.homeRole() === 'professor' ? this.professorDashboard : this.studentDashboard;

    this.homePickerOpen.set(false);
    target.update(list => {
      if (list.some(item => item.id === selection.id)) {
        return list.map(item => (item.id === selection.id ? { ...item, w, h } : item));
      }
      return [
        ...list,
        {
          id: selection.id,
          x: 0,
          y: 0,
          w,
          h,
          minW: tpl?.minW ?? 1,
          maxW: tpl?.maxW ?? 2,
          minH: tpl?.minH ?? 1,
          maxH: tpl?.maxH ?? 1,
        },
      ];
    });
    this.boardVersion.update(v => v + 1);
    this.lastAction.set(`Agregado ${selection.id} (${selection.size})`);
  }

  resetDashboard(): void {
    const role = this.homeRole();
    if (role === 'professor') {
      this.professorDashboard.set(this.defaultDashboardFor('professor'));
    } else {
      this.studentDashboard.set(this.defaultDashboardFor('student'));
    }
    this.boardVersion.update(v => v + 1);
    this.lastAction.set(
      'Layout restablecido (' + (role === 'professor' ? 'Profesor' : 'Alumno') + ')',
    );
  }

  readonly calendarLocale = signal<GenericCalendarLocale>('es');
  readonly calendarMonth = signal<Date | string | null>(new Date(2026, 10, 1));
  readonly calendarToday = new Date(2026, 10, 21);

  onCalendarMonthChange(next: Date | string | null): void {
    this.calendarMonth.set(next);
    const label = next instanceof Date ? next.toLocaleDateString('es-AR') : String(next ?? '');
    this.lastAction.set('Mes calendario: ' + label);
  }
  readonly sampleCalendarEvents: readonly GenericCalendarEvent[] = [
    {
      date: new Date(2026, 10, 3),
      type: 'class',
      title: 'Base de Datos I',
      detail: '14:30 · Aula 304',
    },
    {
      date: new Date(2026, 10, 10),
      type: 'class',
      title: 'Base de Datos I',
      detail: '14:30 · Aula 304',
    },
    {
      date: new Date(2026, 10, 12),
      type: 'close',
      title: 'TP 2 · Índices',
      detail: 'Base de Datos I',
    },
    {
      date: new Date(2026, 10, 17),
      type: 'class',
      title: 'Programación IV',
      detail: '18:30 · Laboratorio 3',
    },
    {
      date: new Date(2026, 10, 18),
      type: 'close',
      title: 'API con validaciones',
      detail: 'Programación IV',
    },
    {
      date: new Date(2026, 10, 23),
      type: 'close',
      title: 'Consultas con JOIN y subconsultas',
      detail: 'Base de Datos I',
    },
    {
      date: new Date(2026, 10, 23),
      type: 'survey',
      title: 'Encuesta de cursada',
      detail: 'Análisis Matemático I',
    },
    {
      date: new Date(2026, 10, 24),
      type: 'class',
      title: 'Base de Datos I',
      detail: '14:30 · Aula 304',
    },
    {
      date: new Date(2026, 10, 26),
      type: 'ai',
      title: 'IA corrige TP 3 · Normalización',
      detail: 'Base de Datos I',
    },
    {
      date: new Date(2026, 10, 28),
      type: 'close',
      title: 'Parcial 1 · Consultas SQL',
      detail: 'Base de Datos I',
    },
  ];

  readonly todayCourseId = signal<string | null>('c1');
  readonly sampleTodayCourses: readonly GenericTodayClassCourse[] = [
    { id: 'c1', name: 'Base de Datos I', commission: 'K2051' },
    { id: 'c2', name: 'Programación IV', commission: 'K2052' },
    { id: 'c3', name: 'Arquitectura', commission: 'K2053' },
  ];
  readonly sampleTodayClasses = signal<readonly GenericTodayClass[]>([
    {
      id: 'cl-1',
      courseId: 'c1',
      course: 'Base de Datos I',
      commission: 'K2051',
      room: 'Aula 304',
      start: '14:30',
      end: '18:00',
      live: true,
      present: 8,
      total: 12,
      qrValue: 'https://aulaquest.app/attendance/k2051',
    },
    {
      id: 'cl-2',
      courseId: 'c2',
      course: 'Programación IV',
      commission: 'K2052',
      room: 'Laboratorio 3',
      start: '18:30',
      end: '22:00',
      live: false,
      studentsCount: 24,
    },
  ]);

  readonly sampleToGrade: readonly GenericPendingCorrection[] = [
    {
      challengeId: 'tg1',
      title: 'TP 3 · Normalización',
      course: 'Base de Datos I · K2051',
      courseColor: 'lila',
      count: 4,
      aiDueAt: new Date(new Date().setHours(18, 0, 0, 0)),
      practical: false,
    },
    {
      challengeId: 'tg2',
      title: 'Parcial 1 · Consultas SQL',
      course: 'Base de Datos I · K2051',
      courseColor: 'lila',
      count: 3,
      aiDueAt: new Date(Date.now() + 86_400_000),
      practical: false,
    },
    {
      challengeId: 'tg3',
      title: 'TP Práctico · API REST',
      course: 'Programación IV',
      courseColor: 'petroleo',
      count: 3,
      practical: true,
    },
  ];

  readonly sampleAtRisk: readonly GenericAtRiskStudent[] = [
    {
      id: 'st1',
      name: 'Lucas Benítez',
      course: 'Base de Datos I',
      risk: 'high',
      previousRisk: 'medium',
      lives: 0,
      maxLives: 3,
      lastActivityAt: new Date(Date.now() - 9 * 86_400_000),
      attendancePercent: 52,
    },
    {
      id: 'st2',
      name: 'Julián Paredes',
      course: 'Programación IV',
      risk: 'high',
      lives: 0,
      maxLives: 3,
      lastActivityAt: new Date(Date.now() - 6 * 86_400_000),
    },
    {
      id: 'st3',
      name: 'Sofía Méndez',
      course: 'Base de Datos I',
      risk: 'medium',
      previousRisk: 'high',
      lives: 2,
      maxLives: 3,
      lastActivityAt: new Date(Date.now() - 3 * 86_400_000),
    },
  ];

  readonly sampleAppeals: readonly GenericPendingAppeal[] = [
    {
      id: 'ap1',
      statement: 'LEFT JOIN sin coincidencias',
      course: 'Base de Datos I',
      points: 60,
      max: 100,
      createdAt: new Date(Date.now() - 3 * 86_400_000),
    },
    {
      id: 'ap2',
      statement: 'Normalización 3FN',
      course: 'Base de Datos I',
      points: 70,
      max: 100,
      createdAt: new Date(Date.now() - 86_400_000),
    },
    {
      id: 'ap3',
      statement: 'Signals y computed',
      course: 'Programación IV',
      points: 55,
      max: 100,
      createdAt: new Date(),
    },
    {
      id: 'ap4',
      statement: 'Índices compuestos',
      course: 'Base de Datos I',
      points: 50,
      max: 100,
      createdAt: new Date(),
    },
  ];

  readonly sampleEnrollments: readonly GenericPendingEnrollmentGroup[] = [
    {
      courseId: 'c1',
      course: 'Base de Datos I',
      pending: 3,
      oldestAt: new Date(Date.now() - 2 * 86_400_000),
    },
    { courseId: 'c2', course: 'Programación IV', pending: 2, oldestAt: new Date() },
  ];

  readonly sampleAttendance: readonly GenericAttendanceCourse[] = [
    {
      id: 'a1',
      name: 'Análisis Matemático I',
      percent: 67,
      absences: 4,
      classes: 12,
      status: 'alert',
    },
    { id: 'a2', name: 'Física I', percent: 75, absences: 2, classes: 8, status: 'near' },
    { id: 'a3', name: 'Programación 5', percent: 83, absences: 2, classes: 12, status: 'ok' },
    { id: 'a4', name: 'Base de Datos I', percent: 92, absences: 1, classes: 12, status: 'ok' },
    { id: 'a5', name: 'Sistemas Operativos', percent: 90, absences: 1, classes: 10, status: 'ok' },
  ];

  readonly gradesCourseId = signal('c1');
  readonly sampleGradesCourses: readonly GenericGradesCourse[] = [
    { id: 'c1', name: 'Base de Datos I', average: 88 },
    { id: 'c2', name: 'Programación IV', average: 92 },
    { id: 'c3', name: 'Arquitectura', average: null },
  ];
  readonly sampleGradesByCourse: Readonly<Record<string, readonly GenericGradeEntry[]>> = {
    c1: [
      {
        id: 'g1',
        title: 'Parcial 1 · Modelo ER',
        score: 91,
        max: 100,
        date: new Date(2026, 9, 15),
      },
      {
        id: 'g2',
        title: 'Parcial 2 · Normalización',
        score: 85,
        max: 100,
        date: new Date(2026, 10, 5),
      },
    ],
    c2: [
      { id: 'g3', title: 'TP 1 · Signals', score: 96, max: 100, date: new Date(2026, 9, 10) },
      { id: 'g4', title: 'TP 2 · Routing', score: 88, max: 100, date: new Date(2026, 9, 28) },
      { id: 'g5', title: 'Parcial 1 · Angular', score: 92, max: 100, date: new Date(2026, 10, 12) },
    ],
    c3: [],
  };

  activeCourseGrades(): readonly GenericGradeEntry[] {
    return this.sampleGradesByCourse[this.gradesCourseId()] ?? [];
  }

  readonly backpackCourseId = signal('c1');
  readonly sampleBackpackCourses: readonly GenericBackpackCourse[] = [
    { id: 'c1', name: 'Base de Datos I', items: 3 },
    { id: 'c2', name: 'Programación IV', items: 2 },
    { id: 'c3', name: 'Arquitectura', items: 0 },
  ];

  readonly sampleSurveys: readonly GenericPendingSurvey[] = [
    {
      id: 'sv-1',
      course: 'Análisis Matemático I',
      closesAt: new Date(2026, 10, 23, 23, 59),
      daysLeft: 2,
      anonymous: true,
    },
    {
      id: 'sv-2',
      course: 'Base de Datos I',
      closesAt: new Date(2026, 10, 27, 23, 59),
      daysLeft: 6,
      anonymous: true,
    },
    {
      id: 'sv-3',
      course: 'Programación IV',
      closesAt: new Date(2026, 11, 1, 23, 59),
      daysLeft: 10,
      anonymous: false,
    },
  ];

  activeChallenges(): readonly GenericPendingChallenge[] {
    if (this.challengeMode() === '0') return [];
    if (this.challengeMode() === '1') return [this.sampleChallenges[0]];
    return this.sampleChallenges;
  }

  readonly accentOptions: GenericSegmentedOption[] = [
    { value: 'blue', label: 'Azul' },
    { value: 'indigo', label: 'Índigo' },
    { value: 'violet', label: 'Violeta' },
    { value: 'sky', label: 'Celeste' },
    { value: 'teal', label: 'Turquesa' },
  ];

  readonly accentNames = WIDGET_ACCENT_NAMES;

  readonly neutralTokens: readonly TokenEntry[] = [
    { name: '--bg', role: 'Fondo de página' },
    { name: '--card', role: 'Fondo de widgets' },
    { name: '--line', role: 'Divisor 1px' },
    { name: '--ctl', role: 'Bordes de controles (3:1)' },
    { name: '--text', role: 'Texto principal' },
    { name: '--muted', role: 'Metadatos y fechas (4.5:1)' },
    { name: '--btn-border', role: 'Borde botón secundario' },
  ];

  readonly statusTokens: readonly TokenEntry[] = [
    { name: '--warn', role: 'Alerta fija (siempre con ⚠ o texto)' },
    { name: '--warn-soft', role: 'Fondo de etiqueta Urgente' },
    { name: '--danger', role: 'Pérdida definitiva (0 vidas)' },
    { name: '--success', role: 'Al día, en regla, aprobado' },
  ];

  readonly courses: readonly CourseSwatch[] = COURSE_COLOR_NAMES.map((id, index) => {
    const labels: Record<CourseColorName, { label: string; sample: string; progress: number }> = {
      lila: { label: 'Lila', sample: 'Programación IV', progress: 78 },
      petroleo: { label: 'Petróleo', sample: 'Base de Datos I', progress: 64 },
      rosa: { label: 'Rosa', sample: 'Arquitectura', progress: 91 },
      menta: { label: 'Menta', sample: 'Sistemas Operativos', progress: 52 },
      lima: { label: 'Lima', sample: 'Estadística', progress: 84 },
      pizarra: { label: 'Pizarra', sample: 'Legislación', progress: 40 },
    };
    return { id, ...labels[id], progress: labels[id].progress || (index + 1) * 15 };
  });

  readonly typeSamples: readonly { cls: string; label: string; sample: string }[] = [
    { cls: 't-page-title', label: '.t-page-title (24/32 · 700)', sample: '¡Bienvenido, Rafa!' },
    { cls: 't-section-title', label: '.t-section-title (18/24 · 700)', sample: 'Mi resumen' },
    {
      cls: 't-widget-title',
      label: '.t-widget-title (16/22 · 700)',
      sample: 'Desafíos pendientes',
    },
    {
      cls: 't-item-title',
      label: '.t-item-title (16/22 · 600)',
      sample: 'Consultas con JOIN y subconsultas',
    },
    {
      cls: 't-body',
      label: '.t-body (15/22 · 400)',
      sample: 'No hay desafíos abiertos por ahora.',
    },
    {
      cls: 't-meta',
      label: '.t-meta (14/20 · 400)',
      sample: 'Cierra lun 23 nov · Base de Datos I',
    },
    { cls: 't-label', label: '.t-label (13/18 · 500)', sample: 'Urgente · Anónima' },
    { cls: 't-button', label: '.t-button (14/20 · 600)', sample: 'Empezar' },
  ];
}
