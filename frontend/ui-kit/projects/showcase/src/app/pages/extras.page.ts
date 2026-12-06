import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import {
  analyzeBentoGrid,
  fromBentoLayout,
  GENERIC_BENTO_LAYOUTS,
  packBentoLayout,
  GenericButton,
  GenericDrawer,
  GenericCitation,
  GenericCitationList,
  GenericColorPreset,
  GenericCopyButton,
  GenericDataDiff,
  GenericDropdown,
  GenericFileTree,
  GenericPalettePicker,
  GenericProgress,
  GenericReorderItem,
  GenericReorderItemActions,
  GenericReorderList,
  GenericSectionCard,
  GenericStep,
  GenericStepper,
  GenericTimeline,
  GenericTimelineItem,
  GenericTreeNode,
  GenericUserMiniProfile,
  GenericUserProfileData,
  GenericNavTabItem,
  GenericProfileHeader,
  GenericAttendanceCourse,
  GenericAttendanceWidget,
  GenericBackpackCourse,
  GenericAtRiskStudent,
  GenericAtRiskStudentsWidget,
  GenericBackpackWidget,
  GenericCalendarEvent,
  GenericCalendarWidget,
  GenericAttendanceStudent,
  GenericCourseAttendance,
  GenericCourseAttendanceWidget,
  GenericGradeEntry,
  GenericGradedWorkWidget,
  GenericGradesCourse,
  GenericPendingChallenge,
  GenericPendingChallengesWidget,
  GenericPendingCorrection,
  GenericPendingCorrectionsWidget,
  GenericPendingSurvey,
  GenericPendingSurveysWidget,
  GenericTodayClass,
  GenericTodayClassWidget,
  GenericPendingAppeal,
  GenericPendingEnrollmentGroup,
  GenericToResolveWidget,
  GenericWidgetLayout,
  GenericWidgetSize,
  GenericWidgetGrid,
  GenericWidgetGridReorder,
  GenericWidgetSlot,
  GenericWidgetPicker,
  GenericWidgetPickerOption,
  GenericWidgetPickerSelection,
} from '@2026-p4-fe/ui/public-api';
import { KitUses } from '../kit-uses';

/** Showcase page: Colaboración y datos. */
/** A widget of the reorderable demo grid. */
interface HomeWidget {
  readonly id: string;
  readonly layout: GenericWidgetLayout;
}

const DEFAULT_HOME_WIDGETS: readonly HomeWidget[] = [
  { id: 'grades', layout: '2x2' },
  { id: 'attendance', layout: '1x1' },
  { id: 'surveys', layout: '1x1' },
  { id: 'challenges', layout: '2x1' },
  { id: 'calendar', layout: '2x1' },
  { id: 'backpack', layout: '2x1' },
];

@Component({
  selector: 'tpi-showcase-extras',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericReorderItemActions,
    GenericDropdown,
    KitUses,
    GenericButton,
    GenericDrawer,
    GenericWidgetGrid,
    GenericWidgetSlot,
    GenericWidgetPicker,
    GenericCitationList,
    GenericCopyButton,
    GenericDataDiff,
    GenericFileTree,
    GenericPalettePicker,
    GenericProgress,
    GenericReorderList,
    GenericSectionCard,
    GenericStepper,
    GenericTimeline,
    GenericUserMiniProfile,
    GenericProfileHeader,
    GenericAtRiskStudentsWidget,
    GenericAttendanceWidget,
    GenericBackpackWidget,
    GenericCalendarWidget,
    GenericCourseAttendanceWidget,
    GenericGradedWorkWidget,
    GenericPendingChallengesWidget,
    GenericPendingCorrectionsWidget,
    GenericPendingSurveysWidget,
    GenericTodayClassWidget,
    GenericToResolveWidget,
  ],
  templateUrl: './extras.page.html',
})
export class ExtrasPage {
  private readonly router = inject(Router);

  /**
   * Real router links: the header marks the current tab from the URL (`?perfil=…`). The
   * `#perfil-demo` fragment keeps the page on the demo instead of scrolling back to the top.
   */
  readonly profileTabs: GenericNavTabItem[] = (
    [
      ['account', 'Mi cuenta'],
      ['appearance', 'Apariencia y color'],
      ['security', 'Seguridad y sesión'],
      ['connections', 'Conexiones'],
    ] as const
  ).map(([id, label]) => {
    const link = this.router.createUrlTree(['/extras'], {
      queryParams: id === 'account' ? {} : { perfil: id },
      fragment: 'perfil-demo',
    });
    return { id, label, link, href: this.router.serializeUrl(link) };
  });
  readonly profileAction = signal('ninguna');

  readonly before = { initialLives: 3, maxLives: 5, theme: 'arcade' };
  readonly after = { initialLives: 5, maxLives: 5, mode: 'hard' };
  readonly diffLabels = { initialLives: 'Vidas iniciales', maxLives: 'Vidas máximas' };

  readonly citations: GenericCitation[] = [
    {
      id: 'c1',
      title: 'Guía de Angular: señales',
      excerpt: 'Las señales notifican a los consumidores cuando su valor cambia.',
      url: 'https://angular.dev/guide/signals',
      documentType: 'web',
    },
    { id: 'c2', title: 'Apunte de la unidad 3', pageNumber: 14 },
  ];

  readonly files: GenericTreeNode[] = [
    {
      id: 'src',
      label: 'src',
      kind: 'folder',
      children: [
        { id: 'main', label: 'main.ts', kind: 'file' },
        { id: 'app', label: 'app.ts', kind: 'file', badge: 'nuevo' },
      ],
    },
    { id: 'pkg', label: 'package.json', kind: 'file' },
  ];
  readonly selectedFile = signal<string | null>('main');
  readonly expanded = new Set(['src']);

  readonly color = signal('#6366f1');
  readonly presets: GenericColorPreset[] = [
    { id: 'indigo', hex: '#6366f1', label: 'Índigo' },
    { id: 'emerald', hex: '#10b981', label: 'Esmeralda' },
    { id: 'amber', hex: '#f59e0b', label: 'Ámbar' },
  ];

  readonly sections = signal<GenericReorderItem[]>([
    { id: 's1', label: 'Introducción', description: 'Qué se va a aprender' },
    { id: 's2', label: 'Práctica guiada' },
    { id: 's3', label: 'Evaluación' },
  ]);

  readonly actionSections = signal<GenericReorderItem[]>([
    { id: 'a1', label: 'Foro general' },
    { id: 'a2', label: 'Consultas' },
    { id: 'a3', label: 'Anuncios' },
  ]);

  readonly lastSectionAction = signal('');

  readonly events: GenericTimelineItem[] = [
    {
      id: 't1',
      title: 'Desafío iniciado',
      timestamp: '2026-11-01T10:00:00Z',
      tone: 'primary',
      statusText: 'Iniciado',
    },
    {
      id: 't2',
      title: 'Tests ejecutados',
      timestamp: '2026-11-01T10:15:00Z',
      description: 'Falló la autenticación.',
      tone: 'danger',
      statusText: 'Fallido',
    },
  ];

  readonly user: GenericUserProfileData = {
    id: 'u1',
    name: 'Ana Torres',
    username: 'anatorres',
    role: 'Estudiante',
    level: 3,
    streak: 7,
  };

  readonly steps: GenericStep[] = [
    { id: 'ask', label: 'Pedir' },
    { id: 'review', label: 'Revisar' },
    { id: 'add', label: 'Añadir al banco' },
  ];

  readonly levels = [
    { value: 6, tone: 'success' as const, label: 'Fácil' },
    { value: 3, tone: 'gold' as const, label: 'Media' },
    { value: 1, tone: 'danger' as const, label: 'Difícil' },
  ];

  readonly homeCustomizing = signal(false);
  readonly homeWidgets = signal<HomeWidget[]>([...DEFAULT_HOME_WIDGETS]);
  readonly homeAnalysis = computed(() => analyzeBentoGrid(this.homeWidgets(), 4));

  sizeOf(layout: GenericWidgetLayout): GenericWidgetSize {
    return fromBentoLayout(layout).size;
  }

  reorderHome(grid: GenericWidgetGrid, move: GenericWidgetGridReorder): void {
    grid.runTransition(() => {
      this.homeWidgets.update(list => {
        const next = [...list];
        const [moved] = next.splice(move.previousIndex, 1);
        next.splice(move.currentIndex, 0, moved);
        return next;
      });
    });
  }

  resizeHome(grid: GenericWidgetGrid, id: string, layout: GenericWidgetLayout): void {
    grid.runTransition(() => {
      this.homeWidgets.update(list => list.map(w => (w.id === id ? { ...w, layout } : w)));
    });
  }

  removeHome(grid: GenericWidgetGrid, id: string): void {
    grid.runTransition(() => {
      this.homeWidgets.update(list => list.filter(w => w.id !== id));
    });
  }

  packHome(grid: GenericWidgetGrid): void {
    grid.runTransition(() => {
      this.homeWidgets.update(list => packBentoLayout(list, 4));
    });
  }

  simulateGapHome(grid: GenericWidgetGrid): void {
    grid.runTransition(() => {
      this.homeWidgets.set([
        { id: 'attendance', layout: '1x1' },
        { id: 'grades', layout: '2x1' },
        { id: 'challenges', layout: '2x1' },
        { id: 'surveys', layout: '1x1' },
        { id: 'calendar', layout: '2x1' },
        { id: 'backpack', layout: '2x1' },
      ]);
    });
  }

  resetHome(grid: GenericWidgetGrid): void {
    grid.runTransition(() => {
      this.homeWidgets.set([...DEFAULT_HOME_WIDGETS]);
    });
  }

  readonly widgetSizes: readonly GenericWidgetSize[] = ['mini', 'medium', 'large'];
  readonly bentoLayouts: readonly GenericWidgetLayout[] = GENERIC_BENTO_LAYOUTS;
  readonly lastWidgetAction = signal('');
  readonly pickerOpen = signal(false);
  readonly pickerOptions: GenericWidgetPickerOption[] = [
    { id: 'challenges', title: 'Desafíos pendientes', description: 'Próximos cierres por curso' },
    { id: 'grades', title: 'Calificaciones', description: 'Tus últimas notas' },
    { id: 'deliveries', title: 'Últimas entregas', description: 'Lo último que entregaste' },
    { id: 'attendance', title: 'Asistencia', description: 'Tu asistencia por materia' },
    { id: 'backpack', title: 'Mochila', description: 'Tus ítems por materia' },
    { id: 'surveys', title: 'Encuestas pendientes', description: 'Encuestas por responder' },
    {
      id: 'calendar',
      title: 'Calendario',
      description: 'Fechas de cierre del mes',
      sizes: ['medium', 'large'],
    },
  ];

  addFromPicker(selection: GenericWidgetPickerSelection): void {
    this.lastWidgetAction.set(`Agregar: ${selection.id} (${selection.size})`);
    this.pickerOpen.set(false);
  }

  readonly gradesCourseId = signal('c1');

  readonly gradesCourses: GenericGradesCourse[] = [
    { id: 'c1', name: 'Base de Datos I', average: 88 },
    { id: 'c2', name: 'Programación IV', average: 92 },
    { id: 'c3', name: 'Arquitectura', average: null },
  ];

  readonly grades: GenericGradeEntry[] = [
    { id: 'g1', title: 'Parcial 1 · Modelo ER', score: 91, max: 100, date: new Date(2026, 9, 15) },
    {
      id: 'g2',
      title: 'Parcial 2 · Normalización',
      score: 85,
      max: 100,
      date: new Date(2026, 10, 5),
    },
  ];

  readonly deliveries: GenericGradeEntry[] = [
    { id: 'd1', title: 'TP 1 · Consultas SQL', score: 95, max: 100, date: new Date(2026, 9, 20) },
    { id: 'd2', title: 'TP 2 · Índices', score: 78, max: 100, date: new Date(2026, 10, 3) },
  ];

  readonly calendarEvents: GenericCalendarEvent[] = [
    {
      date: new Date(2026, 10, 3),
      type: 'class',
      title: 'Base de Datos I',
      detail: '14:30 · Aula 304',
    },
    {
      date: new Date(2026, 10, 12),
      type: 'close',
      title: 'Consultas con JOIN',
      detail: 'Base de Datos I',
    },
    {
      date: new Date(2026, 10, 18),
      type: 'close',
      title: 'API con validaciones',
      detail: 'Programación V',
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
      date: new Date(2026, 10, 26),
      type: 'ai',
      title: 'IA corrige TP 3',
      detail: 'Base de Datos I',
    },
  ];

  readonly backpackCourseId = signal('b1');

  readonly backpack: GenericBackpackCourse[] = [
    { id: 'b1', name: 'Base de Datos I', items: 3 },
    { id: 'b2', name: 'Programación IV', items: 2 },
    { id: 'b3', name: 'Arquitectura', items: 0 },
  ];

  readonly attendance: GenericAttendanceCourse[] = [
    {
      id: 'm1',
      name: 'Análisis Matemático I',
      percent: 67,
      absences: 4,
      classes: 12,
      status: 'alert',
    },
    { id: 'm2', name: 'Física I', percent: 75, absences: 2, classes: 8, status: 'near' },
    { id: 'm3', name: 'Programación 5', percent: 83, absences: 2, classes: 12, status: 'ok' },
    { id: 'm4', name: 'Base de Datos I', percent: 92, absences: 1, classes: 12, status: 'ok' },
    { id: 'm5', name: 'Sistemas Operativos', percent: 90, absences: 1, classes: 10, status: 'ok' },
  ];

  readonly surveys: GenericPendingSurvey[] = [
    {
      id: 'e1',
      course: 'Análisis Matemático I',
      closesAt: new Date(2026, 10, 23, 23, 59),
      daysLeft: 2,
      anonymous: true,
    },
    {
      id: 'e2',
      course: 'Base de Datos I',
      closesAt: new Date(2026, 10, 27, 23, 59),
      daysLeft: 6,
      anonymous: true,
    },
    {
      id: 'e3',
      course: 'Programación IV',
      closesAt: new Date(2026, 11, 2, 23, 59),
      daysLeft: 11,
      anonymous: false,
    },
  ];

  readonly todayClasses: GenericTodayClass[] = [
    {
      id: 't1',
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
      id: 't2',
      course: 'Programación IV',
      commission: 'K2052',
      room: 'Laboratorio 3',
      start: '18:30',
      end: '22:00',
      live: false,
      studentsCount: 24,
    },
  ];

  readonly pendingAppeals: GenericPendingAppeal[] = [
    {
      id: 'ap1',
      statement: '¿Qué devuelve un LEFT JOIN cuando no hay coincidencia?',
      course: 'Base de Datos I',
      points: 60,
      max: 100,
      createdAt: new Date(Date.now() - 3 * 86_400_000),
    },
    {
      id: 'ap2',
      statement: 'Diferencia entre Observable y Promise',
      course: 'Programación IV',
      points: 45,
      max: 100,
      createdAt: new Date(Date.now() - 86_400_000),
    },
    {
      id: 'ap3',
      statement: 'Normalización hasta la tercera forma normal',
      course: 'Base de Datos I',
      points: 70,
      max: 100,
      createdAt: new Date(),
    },
    {
      id: 'ap4',
      statement: 'Pruebas unitarias con dobles de prueba',
      course: 'Programación 5',
      points: 50,
      max: 100,
      createdAt: new Date(),
    },
  ];

  readonly enrollmentRequests: GenericPendingEnrollmentGroup[] = [
    {
      courseId: 'p5',
      course: 'Programación 5',
      pending: 3,
      oldestAt: new Date(Date.now() - 2 * 86_400_000),
    },
    { courseId: 'bd1', course: 'Base de Datos I', pending: 2, oldestAt: new Date() },
  ];

  readonly courseAttendance: GenericCourseAttendance[] = [
    { id: 'a1', course: 'Programación 5', average: 88, classes: 9, belowMinimum: 1 },
    { id: 'a2', course: 'Base de Datos I', average: 74, classes: 7, belowMinimum: 2 },
    { id: 'a3', course: 'Programación IV', average: 61, classes: 8, belowMinimum: 3 },
  ];

  readonly studentsBelowMinimum: GenericAttendanceStudent[] = [
    {
      id: 'b1',
      name: 'Lucía Ferreyra',
      course: 'Programación IV',
      average: 38,
      detail: '4 ausencias seguidas',
    },
    { id: 'b2', name: 'Joaquín Paz', course: 'Programación IV', average: 50 },
    { id: 'b3', name: 'Tomás Giménez', course: 'Base de Datos I', average: 57 },
    { id: 'b4', name: 'Camila Benítez', course: 'Programación IV', average: 63 },
  ];

  readonly atRiskStudents: GenericAtRiskStudent[] = [
    {
      id: 'r1',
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
      id: 'r2',
      name: 'Julián Paredes',
      course: 'Programación IV',
      risk: 'high',
      lives: 0,
      maxLives: 3,
      lastActivityAt: new Date(Date.now() - 6 * 86_400_000),
    },
    {
      id: 'r3',
      name: 'Valentina Ruiz',
      course: 'Programación 5',
      risk: 'medium',
      previousRisk: 'high',
      lives: 2,
      maxLives: 3,
      lastActivityAt: new Date(Date.now() - 4 * 86_400_000),
      attendancePercent: 80,
    },
  ];

  readonly corrections: GenericPendingCorrection[] = [
    {
      challengeId: 'c1',
      title: 'TP 3 · Normalización',
      course: 'Base de Datos I · K2051',
      courseColor: 'lila',
      count: 4,
      aiDueAt: new Date(new Date().setHours(18, 0, 0, 0)),
      practical: false,
    },
    {
      challengeId: 'c2',
      title: 'Parcial 1 · Consultas SQL',
      course: 'Base de Datos I · K2051',
      courseColor: 'lila',
      count: 3,
      aiDueAt: new Date(Date.now() + 86_400_000),
      practical: false,
    },
    {
      challengeId: 'c3',
      title: 'TP Práctico · API REST',
      course: 'Programación IV',
      courseColor: 'petroleo',
      count: 3,
      practical: true,
    },
  ];

  readonly challenges: GenericPendingChallenge[] = [
    {
      id: 'p1',
      title: 'Consultas con JOIN y subconsultas',
      course: 'Base de Datos I',
      courseColor: 'petroleo',
      closesAt: new Date(2026, 10, 23, 23, 59),
      daysLeft: 2,
      urgent: true,
    },
    {
      id: 'p2',
      title: 'Recursividad en listas',
      course: 'Programación IV',
      courseColor: 'lila',
      closesAt: new Date(2026, 10, 25, 23, 59),
      daysLeft: 4,
      urgent: false,
    },
    {
      id: 'p3',
      title: 'Árboles binarios de búsqueda',
      course: 'Algoritmos',
      courseColor: 'menta',
      closesAt: new Date(2026, 10, 28, 23, 59),
      daysLeft: 7,
      urgent: false,
    },
  ];
}
