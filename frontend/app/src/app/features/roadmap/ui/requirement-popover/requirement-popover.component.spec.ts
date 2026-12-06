import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  RequirementPopoverComponent,
  type RequirementCandidateRow,
} from './requirement-popover.component';

/** Rows as the page sorts them: addable, then already in the rule, then refused. */
const ROWS: RequirementCandidateRow[] = [
  {
    id: 'B',
    name: 'Práctica guiada',
    meta: 'Desafío práctico · Práctica',
    added: false,
    allowed: true,
    reason: '',
  },
  {
    id: 'A',
    name: 'Introducción',
    meta: 'Desafío teórico · Fundamentos',
    added: true,
    allowed: false,
    reason: '',
  },
  {
    id: 'D',
    name: 'Lectura extra',
    meta: 'Teoría · Fundamentos',
    added: false,
    allowed: false,
    reason: 'Es opcional',
  },
];

const UNITS = [
  { value: 'all', label: 'Todas las unidades' },
  { value: 'u1', label: 'Fundamentos' },
  { value: 'u2', label: 'Práctica' },
];

interface Mounted {
  fixture: ComponentFixture<RequirementPopoverComponent>;
  host: HTMLElement;
  events: {
    open: boolean[];
    query: string[];
    unit: string[];
    add: string[];
    createGroup: number;
    done: number;
  };
}

async function mount(inputs: Record<string, unknown> = {}): Promise<Mounted> {
  TestBed.configureTestingModule({
    imports: [RequirementPopoverComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(RequirementPopoverComponent);
  fixture.componentRef.setInput('unitOptions', UNITS);
  fixture.componentRef.setInput('unitFilter', 'all');
  fixture.componentRef.setInput('results', ROWS);
  fixture.componentRef.setInput('total', ROWS.length);
  Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
  const events: Mounted['events'] = {
    open: [],
    query: [],
    unit: [],
    add: [],
    createGroup: 0,
    done: 0,
  };
  const popover = fixture.componentInstance;
  popover.openChange.subscribe(open => events.open.push(open));
  popover.queryChange.subscribe(query => events.query.push(query));
  popover.unitFilterChange.subscribe(unit => events.unit.push(unit));
  popover.add.subscribe(id => events.add.push(id));
  popover.createGroup.subscribe(() => events.createGroup++);
  popover.done.subscribe(() => events.done++);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  return { fixture, host: fixture.nativeElement as HTMLElement, events };
}

/** The floating panel, rendered by the overlay at the end of the document. */
function panel(): HTMLElement | null {
  return document.querySelector<HTMLElement>('.cdk-overlay-container [role="dialog"]');
}

/** The open panel, or a failure when it did not open. */
function openPanel(): HTMLElement {
  const element = panel();
  if (!element) throw new Error('popover panel not open');
  return element;
}

/** Text of an element with its whitespace collapsed, as the teacher reads it. */
function textOf(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/** A button of the panel by its visible text. */
function buttonByText(scope: HTMLElement, text: string): HTMLButtonElement {
  const button = [...scope.querySelectorAll('button')].find(
    candidate => textOf(candidate) === text,
  );
  if (!button) throw new Error(`button "${text}" not found`);
  return button;
}

describe('RequirementPopoverComponent', () => {
  afterEach(() => {
    document.querySelector('.cdk-overlay-container')?.replaceChildren();
    TestBed.resetTestingModule();
  });

  /*
   * Rule: closed, the popover is only its «+ Agregar» trigger, named «Agregar requisito», so the
   * inspector never grows with the search.
   * Source: docs/roadmap/learning-map-inspector.md, Add requirement popover.
   * Given the popover closed
   * When it renders
   * Then the trigger reads «+ Agregar», is named «Agregar requisito», and no panel is open
   */
  it('renders only the named trigger while closed', async () => {
    const { host } = await mount();
    const trigger = host.querySelector<HTMLButtonElement>('generic-popover button');

    expect(textOf(trigger)).toBe('+ Agregar');
    expect(trigger?.getAttribute('aria-label')).toBe('Agregar requisito');
    expect(trigger?.getAttribute('aria-expanded')).toBe('false');
    expect(panel()).toBeNull();
  });

  /*
   * Rule: the page owns the open state; the trigger only asks for it.
   * Source: RequirementPopoverComponent `openChange` (the page closes it on «Listo», «+ Crear
   * grupo», «Automático», «Descartar» and on selecting another node).
   * Given the popover closed
   * When the trigger is pressed
   * Then `openChange` emits `true`
   */
  it('asks the page to open through openChange', async () => {
    const { host, events } = await mount();

    host.querySelector<HTMLButtonElement>('generic-popover button')?.click();

    expect(events.open).toEqual([true]);
  });

  /*
   * Rule: open, the panel searches first and filters by unit; each row reads «name / Tipo ·
   * Unidad», an added row says «Ya está en la regla» and is pressed, a refused row gives the
   * policy's reason, and only addable rows are enabled.
   * Source: docs/roadmap/learning-map-inspector.md, Add requirement popover (Results).
   * Given three rows (addable, added, refused), the search «prac» and the unit «Práctica»
   * When the popover renders open
   * Then the head, the filter, the count and the three rows read as the teacher sees them
   */
  it('renders the search, the unit filter and each candidate with its state', async () => {
    await mount({ open: true, query: 'prac', unitFilter: 'u2' });
    const dialog = openPanel();

    expect(dialog.getAttribute('aria-label')).toBe('Agregar requisito');
    expect(textOf(dialog.querySelector('.picker-title'))).toBe('Agregar requisito');
    expect(textOf(dialog.querySelector('.picker-subtitle'))).toBe(
      'Buscá y elegí un nodo como requisito.',
    );
    expect(dialog.querySelector<HTMLInputElement>('input[type="search"]')?.value).toBe('prac');
    const select = dialog.querySelector<HTMLSelectElement>('select');
    expect([...(select?.options ?? [])].map(option => option.text.trim())).toEqual([
      'Todas las unidades',
      'Fundamentos',
      'Práctica',
    ]);
    expect(textOf(dialog.querySelector('#graph-picker-results'))).toBe('Resultados 3');

    const rows = [...dialog.querySelectorAll<HTMLButtonElement>('.picker-row')].map(row => ({
      name: textOf(row.querySelector('.picker-name')),
      meta: textOf(row.querySelector('.picker-meta')),
      disabled: row.disabled,
      pressed: row.getAttribute('aria-pressed'),
      added: row.classList.contains('is-added'),
    }));
    expect(rows).toEqual([
      {
        name: 'Práctica guiada',
        meta: 'Desafío práctico · Práctica',
        disabled: false,
        pressed: 'false',
        added: false,
      },
      {
        name: 'Introducción',
        meta: '✓ Ya está en la regla',
        disabled: true,
        pressed: 'true',
        added: true,
      },
      {
        name: 'Lectura extra',
        meta: 'Es opcional',
        disabled: true,
        pressed: 'false',
        added: false,
      },
    ]);
    expect(dialog.querySelector('.hint')).toBeNull();
  });

  /*
   * Rule: the list is short on purpose; past the cap it asks to refine the search, and with no
   * match it says so instead of an empty list.
   * Source: docs/roadmap/learning-map-inspector.md, Add requirement popover («refiná la búsqueda»).
   * Given 3 rows shown out of 45 matches, and then no rows at all
   * When the popover renders open
   * Then it reads «Mostrando 3 de 45. Refiná la búsqueda.», and then the no-results text
   */
  it('asks to refine past the cap and says when nothing matches', async () => {
    const { fixture } = await mount({ open: true, total: 45 });

    expect(textOf(openPanel().querySelector('.hint'))).toBe(
      'Mostrando 3 de 45. Refiná la búsqueda.',
    );

    fixture.componentRef.setInput('results', []);
    fixture.componentRef.setInput('total', 0);
    fixture.detectChanges();

    expect(openPanel().querySelector('.picker-results')).toBeNull();
    expect(textOf(openPanel().querySelector('.picker-empty'))).toBe(
      'No encontramos nodos con esos filtros.',
    );
    expect(textOf(openPanel().querySelector('#graph-picker-results'))).toBe('Resultados 0');
  });

  /*
   * Rule: one click on an addable row adds that node; the page keeps the popover open to add
   * more, so the component emits and never closes itself.
   * Source: docs/roadmap/learning-map-inspector.md, Add requirement popover (Click on a row).
   * Given the popover open with an addable and a refused row
   * When the teacher presses both
   * Then only the addable row's id is emitted and no close is asked for
   */
  it('emits the id of an addable row and ignores a refused one', async () => {
    const { events } = await mount({ open: true });
    const rows = [...openPanel().querySelectorAll<HTMLButtonElement>('.picker-row')];

    rows[0].click();
    rows[2].click();

    expect(events.add).toEqual(['B']);
    expect(events.open).toEqual([]);
  });

  /*
   * Rule: the search text and the unit filter live in the page (they reset with the selected
   * node), so typing and picking a unit only report the new value.
   * Source: RequirementPopoverComponent `queryChange` and `unitFilterChange`.
   * Given the popover open
   * When the teacher types «intro» and picks «Fundamentos»
   * Then `queryChange` emits «intro» and `unitFilterChange` emits «u1»
   */
  it('reports the typed search and the picked unit', async () => {
    const { events } = await mount({ open: true });
    const search = openPanel().querySelector<HTMLInputElement>('input[type="search"]');
    const select = openPanel().querySelector<HTMLSelectElement>('select');
    if (!search || !select) throw new Error('search or unit filter missing');

    search.value = 'intro';
    search.dispatchEvent(new Event('input'));
    select.value = 'u1';
    select.dispatchEvent(new Event('change'));

    expect(events.query).toEqual(['intro']);
    expect(events.unit).toEqual(['u1']);
  });

  /*
   * Rule: the footer offers «+ Crear grupo» (an empty «Cualquiera» subgroup) and «Listo».
   * Source: docs/roadmap/learning-map-inspector.md, Add requirement popover (Footer).
   * Given the popover open
   * When the teacher presses «+ Crear grupo» and then «Listo»
   * Then `createGroup` and `done` are emitted once each
   */
  it('emits «+ Crear grupo» and «Listo» from its footer', async () => {
    const { events } = await mount({ open: true });
    const foot = openPanel().querySelector<HTMLElement>('.picker-foot');
    if (!foot) throw new Error('footer missing');

    buttonByText(foot, '+ Crear grupo').click();
    buttonByText(foot, 'Listo').click();

    expect(events.createGroup).toBe(1);
    expect(events.done).toBe(1);
  });
});
