import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import {
  GenericBackLink,
  GenericBadge,
  GenericButton,
  GenericCellName,
  GenericChart,
  GenericChartPoint,
  GenericCountdownTimer,
  GenericDataList,
  GenericDataItem,
  GenericDataValue,
  GenericEditView,
  GenericFilter,
  GenericFilterGroup,
  GenericFilterSelection,
  GenericInput,
  GenericSelect,
  GenericStarRating,
  GenericTable,
  GenericTableCell,
  GenericTableRow,
  GenericTableRowDetail,
  GenericTableSeparator,
  GenericTextarea,
  Tone,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Datos. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

interface Submission extends GenericTableRow {
  id: string;
  student: string;
  status: string;
  submitted: string;
  attempt: number;
  grade: string;
  tests: number;
  feedback: string;
  /** Earlier attempts, one per line, e.g. "Intento 1: 6 de 12 pruebas · 13/10". */
  history: string;
}

@Component({
  selector: 'tpi-showcase-data',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    GenericBackLink,
    GenericBadge,
    GenericButton,
    KitUses,
    GenericCellName,
    GenericChart,
    GenericCountdownTimer,
    GenericDataList,
    GenericDataValue,
    GenericEditView,
    GenericFilter,
    GenericInput,
    GenericSelect,
    GenericStarRating,
    GenericTable,
    GenericTableCell,
    GenericTableRowDetail,
    GenericTableSeparator,
    GenericTextarea,
  ],
  templateUrl: './data.page.html',
})
export class DataPage {
  private readonly injector = inject(Injector);
  readonly dataEvent = signal('');
  readonly statusOptions = [
    { value: 'Por corregir', label: 'Por corregir' },
    { value: 'Corregida', label: 'Corregida' },
    { value: 'Reentrega', label: 'Reentrega' },
  ];

  readonly submissions = signal<Submission[]>([
    {
      id: 's1',
      student: 'Ana Torres',
      status: 'Por corregir',
      submitted: '14/10 18:32',
      attempt: 2,
      grade: '',
      tests: 12,
      feedback: '',
      history: 'Intento 1: 6 de 12 pruebas · 13/10',
    },
    {
      id: 's2',
      student: 'Bruno Díaz',
      status: 'Corregida',
      submitted: '13/10 21:05',
      attempt: 1,
      grade: '8',
      tests: 10,
      feedback: 'Bien resuelto; faltó el caso n = 0.',
      history: '',
    },
    {
      id: 's3',
      student: 'Carla Ruiz',
      status: 'Por corregir',
      submitted: '15/10 09:14',
      attempt: 1,
      grade: '',
      tests: 7,
      feedback: '',
      history: '',
    },
    {
      id: 's4',
      student: 'Diego Paz',
      status: 'Reentrega',
      submitted: '12/10 23:58',
      attempt: 3,
      grade: '4',
      tests: 5,
      feedback: 'Desborda la pila con n grandes.',
      history: `Intento 1: 3 de 12 pruebas · 10/10
Intento 2: 4 de 12 pruebas · 11/10`,
    },
    {
      id: 's5',
      student: 'Elena Soto',
      status: 'Por corregir',
      submitted: '15/10 11:40',
      attempt: 1,
      grade: '',
      tests: 11,
      feedback: '',
      history: '',
    },
  ]);

  /** Submission open in the edit view; `null` shows the table. */
  readonly editingId = signal<string | null>(null);
  /** Rows with their detail open (one at a time). */
  readonly openRows = signal<string[]>([]);
  /** Edited values of the open submission. */
  readonly draft = signal({ status: '', grade: '', feedback: '' });

  readonly editing = computed(() => this.byId(this.editingId()));
  readonly dirty = computed(() => {
    const row = this.editing();
    const draft = this.draft();
    return (
      !!row &&
      (draft.status !== row.status || draft.grade !== row.grade || draft.feedback !== row.feedback)
    );
  });

  /** What the row detail adds to the columns: tests, file, earlier attempts and the feedback. */
  detailItems(row: GenericTableRow): GenericDataItem[] {
    const items: GenericDataItem[] = [
      { label: 'Pruebas', key: 'tests', value: `${row['tests']} de 12 pasan` },
      { label: 'Archivo', key: 'file', value: 'fibonacci.py · 2 KB' },
      { label: 'Intentos anteriores', value: String(row['history'] || 'Ninguno') },
    ];
    if (row['feedback'])
      items.push({ label: 'Devolución', value: String(row['feedback']), wide: true });
    return items;
  }

  statusTone(status: unknown): Tone {
    return status === 'Corregida' ? 'success' : status === 'Reentrega' ? 'danger' : 'gold';
  }

  onSubmissionAction({ row, action }: { row: { id?: unknown }; action: { id: string } }): void {
    const id = String(row.id);
    if (action.id === 'view') this.openRows.update(open => (open.includes(id) ? [] : [id]));
    else this.edit(row);
  }

  /** Opens the edit view for a submission. */
  edit(row: { id?: unknown }): void {
    const found = this.byId(String(row.id));
    if (!found) return;
    this.draft.set({ status: found.status, grade: found.grade, feedback: found.feedback });
    this.openRows.set([]);
    this.editingId.set(found.id);
    this.dataEvent.set(`Corrigiendo la entrega de ${found.student}`);
  }

  change(values: Partial<{ status: string; grade: string; feedback: string }>): void {
    this.draft.update(draft => ({ ...draft, ...values }));
  }

  /** Saves the draft into its row. */
  save(): void {
    const id = this.editingId();
    const draft = this.draft();
    this.submissions.update(rows => rows.map(row => (row.id === id ? { ...row, ...draft } : row)));
    this.dataEvent.set(`Guardaste la corrección de ${this.editing()?.student}`);
  }

  /** Back to the table, with every detail closed and focus on the edited row's ⋮ menu. */
  closeEditor(): void {
    const label = `Acciones: ${this.editing()?.student}`;
    this.editingId.set(null);
    afterNextRender(
      () => document.querySelector<HTMLElement>(`[aria-label="${CSS.escape(label)}"]`)?.focus(),
      { injector: this.injector },
    );
  }

  private byId(id: string | null): Submission | undefined {
    return this.submissions().find(row => row.id === id);
  }

  /** Whole ranking, as a server would hold it; the demo table only receives one page of it. */
  private readonly rankingAll = Array.from({ length: 23 }, (_, i) => ({
    place: i + 1,
    student: `Estudiante ${i + 1}`,
    xp: 2300 - i * 87,
  }));
  readonly rankingPageSize = 8;
  readonly rankingTotal = this.rankingAll.length;
  /** Zero-based page of the ranking, bound with `[(page)]`. */
  readonly rankingPage = signal(0);
  /** Current page plus the P90 cutoff line, which is a separator row and not a data row. */
  readonly rankingRows = computed<GenericTableRow[]>(() => {
    const start = this.rankingPage() * this.rankingPageSize;
    const slice = this.rankingAll.slice(start, start + this.rankingPageSize);
    return slice.flatMap(row =>
      row.place === 3
        ? [{ ...row }, { place: null, student: 'Corte P90', xp: null }]
        : [{ ...row }],
    );
  });
  readonly rankingSeparator = (row: GenericTableRow) => row['place'] === null;
  readonly rankingTone = (row: GenericTableRow) =>
    typeof row['place'] === 'number' && row['place'] <= 2
      ? ('success' as const)
      : row['place'] === this.rankingTotal
        ? ('danger' as const)
        : ('neutral' as const);

  /** Manual sort demo: the "server" is this computed, the table never reorders by itself. */
  readonly serverSortKey = signal('xp');
  readonly serverSortDir = signal<'asc' | 'desc'>('desc');
  readonly serverSortedRows = computed<GenericTableRow[]>(() => {
    const key = this.serverSortKey() as 'student' | 'xp';
    const dir = this.serverSortDir() === 'asc' ? 1 : -1;
    return this.rankingAll
      .slice(0, 5)
      .map(({ student, xp }) => ({ student, xp }))
      .sort((a, b) =>
        key === 'xp' ? (a.xp - b.xp) * dir : a.student.localeCompare(b.student, 'es') * dir,
      );
  });

  /** Highlights unpublished challenges; the table also announces them with a hidden marker. */
  readonly draftTone = (row: Record<string, string | number | boolean | null>) =>
    row['state'] !== 'Publicado' ? ('gold' as const) : null;

  readonly challenges = [
    {
      id: 'd1',
      name: 'Hola mundo con pruebas',
      state: 'Publicado',
      course: 'MSI',
      xp: 40,
      closes: '20/10',
    },
    {
      id: 'd2',
      name: 'Recursión de Fibonacci',
      state: 'Publicado',
      course: 'MSI',
      xp: 60,
      closes: '30/10',
    },
    {
      id: 'd3',
      name: 'Sockets: chat concurrente',
      state: 'Borrador',
      course: 'Prog IV',
      xp: 90,
      closes: '05/11',
    },
    {
      id: 'd4',
      name: 'Spec de un guard funcional',
      state: 'Publicado',
      course: 'Prog IV',
      xp: 120,
      closes: '12/11',
    },
    {
      id: 'd5',
      name: 'Búsqueda binaria recursiva',
      state: 'Borrador',
      course: 'MSI',
      xp: 60,
      closes: '19/11',
    },
  ];
  readonly courseOptions = ['MSI', 'Prog IV'].map(value => ({ value, label: value }));
  readonly stateOptions = ['Borrador', 'Publicado'].map(value => ({ value, label: value }));
  readonly levelOptions = ['Fácil', 'Media', 'Difícil'].map(value => ({ value, label: value }));
  readonly languageOptions = ['Python', 'Java', 'TypeScript'].map(value => ({
    value,
    label: value,
  }));
  readonly statement = [
    'Escribí una función recursiva fib(n) que devuelva el n-ésimo número de Fibonacci, con fib(0) = 0 y fib(1) = 1.',
    'Después agregá una versión con memoización y compará cuántas llamadas hace cada una para n = 30. Explicá en un comentario por qué la diferencia crece tan rápido.',
    'No uses bucles en la versión recursiva. Las entradas negativas tienen que lanzar ValueError con un mensaje claro.',
    'Entregá un único archivo .py. Las pruebas ocultas usan valores grandes de n, así que la versión memoizada tiene que responder en menos de un segundo.',
  ].join(`

`);
  readonly tests = [
    'fib_cero',
    'fib_uno',
    'fib_cinco',
    'fib_diez',
    'fib_veinte',
    'negativo_lanza_error',
    'tipo_invalido',
    'memo_mismo_resultado',
    'memo_menos_llamadas',
    'n_grande_rapido',
    'sin_bucles',
    'docstring',
  ].map((name, i) => ({ name, hidden: i >= 9 }));

  /** Challenge open in the edit screen; `null` shows the list. */
  readonly challengeId = signal<string | null>(null);
  readonly challenge = computed(() => this.challenges.find(row => row.id === this.challengeId()));

  /** Opens the edit screen and moves focus to its heading, as a route change would. */
  openChallenge(row: { id?: unknown }): void {
    this.challengeId.set(String(row.id));
    this.dataEvent.set(`Editando ${this.challenge()?.name}`);
    afterNextRender(() => document.getElementById('edit-title')?.focus(), {
      injector: this.injector,
    });
  }

  /** Back to the list, with focus on the challenge that was open. */
  closeChallenge(): void {
    const id = this.challengeId();
    this.challengeId.set(null);
    afterNextRender(
      () => document.querySelector<HTMLElement>(`[data-challenge="${id}"]`)?.focus(),
      { injector: this.injector },
    );
  }

  readonly costByDay = Array.from({ length: 60 }, (_, i) => ({
    label: `${String((i % 30) + 1).padStart(2, '0')}/${i < 30 ? '09' : '10'}`,
    value: Math.round((2 + Math.abs(Math.sin(i / 4)) * 5 + (i % 5) * 0.3) * 100) / 100,
  }));

  readonly costByWeek = Array.from({ length: 12 }, (_, i) => ({
    label: `Semana ${i + 1}`,
    value: Math.round((15 + Math.abs(Math.cos(i / 2)) * 25) * 100) / 100,
  }));

  readonly formatUsd = (value: number): string => `US$ ${value.toFixed(2)}`;

  /** Points per week; the last week is still open, so it is lighter and says so. */
  readonly activityByWeek: GenericChartPoint[] = [
    { label: 'S1', value: 120 },
    { label: 'S2', value: 180 },
    { label: 'S3', value: 90 },
    { label: 'S4', value: 260 },
    { label: 'S5', value: 470 },
    { label: 'S6', value: 210 },
    { label: 'S7', value: 300 },
    { label: 'S8', value: 150 },
    { label: 'S9', value: 430 },
    { label: 'S10', value: 220 },
    { label: 'S11', value: 340 },
    { label: 'S12', value: 140, tone: 'muted', sublabel: 'en curso' },
  ];

  readonly rating = signal(3);

  readonly rosterFilters = signal<GenericFilterSelection>({});
  readonly rosterGroups: readonly GenericFilterGroup[] = [
    {
      key: 'course',
      label: 'Curso',
      options: [
        { value: 'Prog IV', label: 'Programación IV' },
        { value: 'MSI', label: 'MSI' },
      ],
    },
    {
      key: 'status',
      label: 'Estado',
      options: [
        { value: 'Por corregir', label: 'Por corregir' },
        { value: 'Corregida', label: 'Corregida' },
      ],
    },
  ];
  readonly rosterPeople = [
    { id: 'ana', name: 'Ana Torres', course: 'Prog IV', status: 'Por corregir' },
    { id: 'bruno', name: 'Bruno Díaz', course: 'MSI', status: 'Corregida' },
    { id: 'camila', name: 'Camila Ruiz', course: 'Prog IV', status: 'Corregida' },
    { id: 'diego', name: 'Diego Paz', course: 'MSI', status: 'Por corregir' },
  ];
}
