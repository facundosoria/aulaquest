import { ComponentFixture, TestBed } from '@angular/core/testing';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import type { EvidenceMoment, EvidencePhase } from '../../data-access/evidence-moments.models';
import { EvidenceMomentListComponent } from './evidence-moment-list.component';
import { TEST_START_MS, testItem, testMoment, testPhase } from './evidence-moment-fixtures.testing';

const LIST = 'evidencePanel.explorer.list';
const DICTIONARY: Record<string, string> = {
  [`${LIST}.phases.start`]: 'Inicio de la sesión',
  [`${LIST}.phases.turn`]: 'Pedido {{ n }} al agente',
  [`${LIST}.desc.start`]: 'Consentimiento y código inicial.',
  [`${LIST}.kinds.turn`]: 'Pedido {{ n }} al agente',
  [`${LIST}.kinds.agentEdit`]: 'Edición del agente',
  [`${LIST}.kinds.heartbeats`]: 'Señal del equipo',
  [`${LIST}.actors.agent`]: 'Agente IA',
  [`${LIST}.actors.student`]: 'Alumno',
  [`${LIST}.badges.accepted`]: 'Aceptada',
  [`${LIST}.badges.error`]: 'Terminó con error',
  [`${LIST}.badges.signalOne`]: '1 señal',
  [`${LIST}.badges.signalMany`]: '{{ count }} señales',
  [`${LIST}.row.signalsAriaOne`]: '1 señal para revisar',
  [`${LIST}.meta.stepsMany`]: '{{ count }} pasos',
  [`${LIST}.meta.actionsMany`]: '{{ count }} acciones',
  [`${LIST}.footer.summaryOne`]: '1 momento · resumen de {{ events }} de {{ total }} registros',
  [`${LIST}.footer.summaryMany`]:
    '{{ count }} momentos · resumen de {{ events }} de {{ total }} registros',
  [`${LIST}.empty.title`]: 'Ningún momento coincide',
  [`${LIST}.empty.clear`]: 'Limpiar filtros',
  [`${LIST}.failed.title`]: 'No se pudo cargar el recorrido',
  'common.actions.retry': 'Reintentar',
};

const PHASES: readonly EvidencePhase[] = [
  testPhase('p0', 'start', 0, 2),
  testPhase('p1', 'turn', 2, 10, 1),
];

function sampleMoments(): readonly EvidenceMoment[] {
  return [
    testMoment('m0', 0, { kind: 'heartbeats', technical: false, facts: { count: 3 } }),
    testMoment('m1', 3, {
      kind: 'turn',
      category: 'ai',
      actor: 'student',
      subject: 'haceme un front',
      turnNumber: 1,
      phaseId: 'p1',
      facts: { steps: 6, toolCalls: 9, turnReason: 'error' },
      reviewFlagCodes: ['LARGE_PASTE'],
    }),
    testMoment('m2', 4, {
      kind: 'agentEdit',
      category: 'files',
      actor: 'agent',
      subject: 'src/app/Student.java',
      turnNumber: 1,
      child: true,
      phaseId: 'p1',
      facts: { addedLines: 18, removedLines: 0, resolution: 'ACCEPTED' },
    }),
  ];
}

describe('EvidenceMomentListComponent', () => {
  let fixture: ComponentFixture<EvidenceMomentListComponent>;
  let root: HTMLElement;

  function setup(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(DICTIONARY)] });
    fixture = TestBed.createComponent(EvidenceMomentListComponent);
    fixture.componentRef.setInput('phases', PHASES);
    fixture.componentRef.setInput('moments', sampleMoments());
    fixture.componentRef.setInput('totalEvents', 40);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  const row = (id: string): HTMLButtonElement =>
    root.querySelector<HTMLButtonElement>(`button[data-moment-id="${id}"]`)!;
  const heads = (): HTMLButtonElement[] => [
    ...root.querySelectorAll<HTMLButtonElement>('.phase-head'),
  ];

  it('groups the rows under their stretch, with the range and the count of each', () => {
    setup();
    const format = TestBed.inject(RegionalFormatService);
    expect(heads().length).toBe(2);
    expect(heads()[0].textContent).toContain('Inicio de la sesión');
    expect(heads()[0].textContent).toContain(
      `${format.time(TEST_START_MS)}–${format.time(TEST_START_MS + 2 * 60_000)} · 1`,
    );
    expect(heads()[1].textContent).toContain('Pedido 1 al agente');
    expect(heads()[1].textContent).toContain('· 2');
    expect(root.querySelectorAll('button[data-moment-id]').length).toBe(3);
  });

  it('tells each kind its own way: the question of a turn, the file of an edit, the folder apart', () => {
    setup();
    expect(row('m1').querySelector('.row-title')?.textContent?.trim()).toBe('“haceme un front”');
    expect(row('m1').textContent).toContain('6 pasos');
    expect(row('m1').textContent).toContain('9 acciones');
    expect(row('m1').textContent).toContain('Terminó con error');
    const edit = row('m2');
    expect(edit.querySelector('.row-title')?.textContent?.trim()).toBe('Student.java');
    expect(edit.querySelector('.row-folder')?.textContent?.trim()).toBe('src/app/');
    expect(edit.textContent).toContain('+18');
    expect(edit.textContent).toContain('−0');
    expect(edit.textContent).toContain('Aceptada');
    expect(edit.classList).toContain('row-child');
    expect(row('m0').classList).not.toContain('row-child');
  });

  it('badges a signal only when the moment has review signals', () => {
    setup();
    expect(row('m1').textContent).toContain('1 señal');
    expect(row('m2').textContent).not.toContain('señal');
    expect(row('m1').getAttribute('aria-label')).toContain('1 señal para revisar');
  });

  it('marks the selected row with aria-current and the cited ones with an icon', () => {
    setup({ selectedId: 'm2', citedIds: new Set(['m1']) });
    expect(row('m2').getAttribute('aria-current')).toBe('true');
    expect(row('m1').getAttribute('aria-current')).toBeNull();
    expect(row('m1').querySelector('.row-cited')).not.toBeNull();
    expect(row('m2').querySelector('.row-cited')).toBeNull();
  });

  it('emits the id of the row that was pressed', () => {
    setup();
    const picked: string[] = [];
    fixture.componentInstance.momentSelected.subscribe(id => picked.push(id));
    row('m2').click();
    expect(picked).toEqual(['m2']);
  });

  it('highlights the search text in the title and the folder', () => {
    setup({ query: 'Student' });
    const marks = [...row('m2').querySelectorAll('mark')].map(mark => mark.textContent);
    expect(marks).toEqual(['Student']);
    expect(row('m2').querySelector('.row-title')?.textContent).toContain('.java');
  });

  it('folds and unfolds a stretch, and unfolds it when a hidden moment gets selected', async () => {
    setup();
    heads()[1].click();
    fixture.detectChanges();
    expect(heads()[1].getAttribute('aria-expanded')).toBe('false');
    expect(row('m1')).toBeNull();
    fixture.componentRef.setInput('selectedId', 'm1');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(heads()[1].getAttribute('aria-expanded')).toBe('true');
    expect(row('m1')).not.toBeNull();
  });

  it('moves the focus between rows with ArrowDown and ArrowUp', () => {
    setup();
    row('m1').focus();
    row('m1').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    expect(document.activeElement).toBe(row('m2'));
    row('m2').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
    expect(document.activeElement).toBe(row('m1'));
  });

  it('opens a folded stretch when asked to scroll to one of its moments', async () => {
    setup();
    heads()[1].click();
    fixture.detectChanges();
    fixture.componentInstance.scrollToMoment('m2');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(heads()[1].getAttribute('aria-expanded')).toBe('true');
  });

  it('summarises the listed moments against the total of records', () => {
    setup();
    const status = root.querySelector('[role="status"]');
    expect(status?.textContent).toContain('3 momentos · resumen de 3 de 40 registros');
  });

  it('offers to clear the filters when nothing matches', () => {
    setup({ moments: [] });
    expect(root.textContent).toContain('Ningún momento coincide');
    let cleared = 0;
    fixture.componentInstance.filtersCleared.subscribe(() => cleared++);
    [...root.querySelectorAll('button')]
      .find(button => button.textContent?.includes('Limpiar filtros'))
      ?.click();
    expect(cleared).toBe(1);
  });

  it('shows a spinner while loading and no rows', () => {
    setup({ loading: true });
    expect(root.querySelector('generic-spinner')).not.toBeNull();
    expect(root.querySelector('button[data-moment-id]')).toBeNull();
  });

  it('tells a failure and lets the professor retry', () => {
    setup({ failed: true });
    expect(root.querySelector('generic-callout')?.textContent).toContain(
      'No se pudo cargar el recorrido',
    );
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
    [...root.querySelectorAll('button')]
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();
    expect(retried).toBe(1);
  });

  it('keeps technical moments apart with a dashed tile', () => {
    setup({
      moments: [
        testMoment('t0', 0, { kind: 'heartbeats', technical: true }),
        testMoment('t1', 1, { primary: testItem('t1') }),
      ],
    });
    expect(row('t0').querySelector('.tile-technical')).not.toBeNull();
    expect(row('t1').querySelector('.tile-technical')).toBeNull();
  });
});
