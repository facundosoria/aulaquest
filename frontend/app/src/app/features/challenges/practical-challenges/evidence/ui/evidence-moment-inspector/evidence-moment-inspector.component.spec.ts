import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { evidenceFlagReasons } from '../../data-access/evidence-flag-reasons';
import type { EvidenceMoment, EvidencePhase } from '../../data-access/evidence-moments.models';
import type { EvidenceFlag, EvidenceGap, TimelineItem } from '../../evidence-panel.models';
import { EvidenceEventDetailComponent } from '../evidence-event-detail/evidence-event-detail.component';
import { EvidenceGapBlockComponent } from '../evidence-gap-block/evidence-gap-block.component';
import { EvidenceLinkedEventsComponent } from '../evidence-linked-events/evidence-linked-events.component';
import {
  TEST_START_MS,
  testItem,
  testMoment,
  testPhase,
} from '../evidence-moment-list/evidence-moment-fixtures.testing';
import type { EvidenceReference } from '../evidence-timeline/evidence-timeline.component';
import { EvidenceMomentInspectorComponent } from './evidence-moment-inspector.component';

const LIST = 'evidencePanel.explorer.list';
const INSPECTOR = 'evidencePanel.explorer.inspector';
const FLAG: EvidenceFlag = {
  code: 'EXTERNAL_PASTE',
  severity: 'WARN',
  evidenceEventIds: ['m1'],
  detail: null,
};
const [FLAG_REASON] = evidenceFlagReasons([FLAG]);
const DICTIONARY: Record<string, string> = {
  [`${LIST}.phases.start`]: 'Inicio de la sesión',
  [`${LIST}.phases.turn`]: 'Pedido {{ n }} al agente',
  [`${LIST}.desc.start`]: 'Consentimiento y código inicial.',
  [`${LIST}.kinds.turn`]: 'Pedido {{ n }} al agente',
  [`${LIST}.kinds.agentEdit`]: 'Edición del agente',
  [`${LIST}.kinds.focusAway`]: 'Foco de la app',
  [`${LIST}.titles.focusAway`]: 'Fuera de la aplicación · {{ duration }}',
  [`${LIST}.actors.student`]: 'Alumno',
  [`${LIST}.actors.agent`]: 'Agente IA',
  [`${LIST}.badges.accepted`]: 'Aceptada',
  [`${INSPECTOR}.summary.viewPhase`]: 'Ver este tramo',
  [`${INSPECTOR}.cite`]: 'Citar en una marca',
  [`${INSPECTOR}.cited`]: 'Citado',
  [`${INSPECTOR}.close`]: 'Cerrar el detalle',
  [`${INSPECTOR}.why.title`]: 'Por qué se marcó este momento',
  [`${INSPECTOR}.why.limit`]: 'Qué no prueba: {{ text }}',
  [`${INSPECTOR}.turn.did`]: 'Qué hizo el agente',
  [`${INSPECTOR}.turn.view`]: 'Ver el pedido {{ n }}',
  [`${INSPECTOR}.meanwhile.title`]: 'Qué se registró mientras tanto',
  [`${INSPECTOR}.meanwhile.editsOne`]: '1 edición del agente',
  [`${INSPECTOR}.meanwhile.turnsOne`]: '1 pedido al agente',
  [`${INSPECTOR}.meanwhile.none`]: 'No hay otra actividad registrada durante este intervalo.',
  [`${INSPECTOR}.position`]: '{{ position }} de {{ total }} momentos',
  [`${INSPECTOR}.outOfFilter`]: 'Fuera del filtro actual',
  [`${INSPECTOR}.facts.decision`]: 'Decisión',
  [`${INSPECTOR}.facts.proposedChange`]: 'Cambio propuesto',
  [`${INSPECTOR}.facts.timeAway`]: 'Tiempo fuera',
  [`${INSPECTOR}.evidence.title`]: 'Evidencia registrada',
  [`${INSPECTOR}.facts.status`]: 'Estado',
  'evidencePanel.catalog.values.gap.reconciled': 'Recepción reconciliada',
  'evidencePanel.catalog.values.gap.unexplained': 'Sin explicación registrada',
  'evidencePanel.timeline.inspector.openHint':
    'El contenido de este evento se carga solo cuando lo pedís.',
  'evidencePanel.timeline.inspector.unavailable': 'Este registro no guarda contenido para mostrar.',
  'evidencePanel.detail.titleAvailable': 'Ver detalle',
  'common.actions.previous': 'Anterior',
  'common.actions.next': 'Siguiente',
  [FLAG_REASON.titleKey]: 'Pegado grande desde afuera del editor',
  [FLAG_REASON.whyKey]: 'El código que llega desde otro lugar merece una mirada.',
  [FLAG_REASON.limitKey]: 'Por sí sola no indica copia.',
};

const PHASES: readonly EvidencePhase[] = [
  testPhase('p0', 'start', 0, 2),
  testPhase('p1', 'turn', 2, 10, 1),
];

describe('EvidenceMomentInspectorComponent', () => {
  let fixture: ComponentFixture<EvidenceMomentInspectorComponent>;
  let root: HTMLElement;

  const turn = testMoment('m1', 3, {
    kind: 'turn',
    category: 'ai',
    actor: 'student',
    subject: 'haceme un front',
    turnNumber: 1,
    phaseId: 'p1',
    reviewFlagCodes: ['EXTERNAL_PASTE'],
    flagCodes: ['EXTERNAL_PASTE'],
    facts: { steps: 6 },
  });
  const edit = testMoment('m2', 4, {
    kind: 'agentEdit',
    category: 'files',
    actor: 'agent',
    subject: 'src/app/Student.java',
    turnNumber: 1,
    child: true,
    phaseId: 'p1',
    facts: { addedLines: 18, removedLines: 0, resolution: 'ACCEPTED' },
  });
  const away = testMoment('m3', 2, {
    kind: 'focusAway',
    category: 'focus',
    actor: 'student',
    endMs: TEST_START_MS + 8 * 60_000,
    phaseId: 'p1',
  });
  const all: readonly EvidenceMoment[] = [turn, edit, away];

  function create(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n(DICTIONARY)],
    });
    fixture = TestBed.createComponent(EvidenceMomentInspectorComponent);
    fixture.componentRef.setInput('phases', PHASES);
    fixture.componentRef.setInput('allMoments', all);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    root = fixture.nativeElement as HTMLElement;
  }

  function render(): void {
    fixture.detectChanges();
  }

  const buttonWith = (text: string): HTMLButtonElement | undefined =>
    [...root.querySelectorAll('button')].find(button => button.textContent?.includes(text));

  it('shows the summary of the stretches while no moment is open', () => {
    create();
    render();
    expect(root.textContent).toContain('Inicio de la sesión');
    expect(root.textContent).toContain('Pedido 1 al agente');
    const picked: string[] = [];
    fixture.componentInstance.phaseRequested.subscribe(id => picked.push(id));
    root.querySelectorAll<HTMLButtonElement>('.phases-item button')[1].click();
    expect(picked).toEqual(['p1']);
    expect(root.querySelector('footer')).toBeNull();
  });

  it('shows the header of the open moment and lets the professor cite it', () => {
    create({ moment: edit, cited: false });
    render();
    expect(root.querySelector('.head-kind')?.textContent).toContain('Edición del agente');
    expect(root.querySelector('.head-title')?.textContent?.trim()).toBe('Student.java');
    expect(root.querySelector('.head-folder')?.textContent?.trim()).toBe('src/app/');
    expect(root.querySelector('generic-badge')?.textContent).toContain('Agente IA');
    let toggled = 0;
    fixture.componentInstance.citeToggled.subscribe(() => toggled++);
    buttonWith('Citar en una marca')?.click();
    expect(toggled).toBe(1);
    fixture.componentRef.setInput('cited', true);
    render();
    expect(buttonWith('Citado')).toBeDefined();
  });

  it('hides the cite button for a gap and for a record of the web tutor', () => {
    create({
      moment: testMoment('g1', 5, {
        kind: 'gap',
        primary: null,
        gap: {
          kind: 'HEARTBEAT_GAP',
          from: 1,
          to: 2,
          fromAt: null,
          toAt: null,
          status: 'UNEXPLAINED',
        },
      }),
    });
    render();
    expect(buttonWith('Citar en una marca')).toBeUndefined();
    expect(fixture.debugElement.query(By.directive(EvidenceGapBlockComponent))).not.toBeNull();
    expect(fixture.debugElement.query(By.directive(EvidenceEventDetailComponent))).toBeNull();

    const tutor = testMoment('tu', 6, {
      primary: testItem('tu', { recordKind: 'TUTOR_INTERACTION' }),
    });
    fixture.componentRef.setInput('moment', tutor);
    render();
    expect(buttonWith('Citar en una marca')).toBeUndefined();
  });

  it('tells the status of a gap with its translated text, not a raw key', () => {
    const gapMoment = (status: EvidenceGap['status']): EvidenceMoment =>
      testMoment('g1', 5, {
        kind: 'gap',
        primary: null,
        gap: { kind: 'HEARTBEAT_GAP', from: 1, to: 2, fromAt: null, toAt: null, status },
      });
    create({ moment: gapMoment('UNEXPLAINED') });
    render();
    const grid = root.querySelector('.facts')?.textContent ?? '';
    expect(grid).toContain('Estado');
    expect(grid).toContain('Sin explicación registrada');
    expect(grid).not.toContain('evidencePanel.confidence.gap');
    expect(grid).not.toContain('evidencePanel.catalog.values');

    fixture.componentRef.setInput('moment', gapMoment('RECONCILED'));
    render();
    expect(root.querySelector('.facts')?.textContent).toContain('Recepción reconciliada');
  });

  it('says why the moment was marked with the signals that cite its events', () => {
    create({
      moment: turn,
      flags: [FLAG, { ...FLAG, code: 'LARGE_INSERTION', evidenceEventIds: ['other'] }],
    });
    render();
    const why = root.querySelector('generic-callout')?.textContent ?? '';
    expect(why).toContain('Pegado grande desde afuera del editor');
    expect(why).toContain('El código que llega desde otro lugar merece una mirada.');
    expect(why).toContain('Qué no prueba: Por sí sola no indica copia.');
    expect(root.querySelectorAll('.why-item').length).toBe(1);
  });

  it('shows no signal block when the moment has no review signals', () => {
    create({ moment: edit, flags: [FLAG] });
    render();
    expect(root.querySelector('generic-callout')).toBeNull();
  });

  it('draws the facts of the moment only', () => {
    create({ moment: edit });
    render();
    const grid = root.querySelector('.facts')?.textContent ?? '';
    expect(grid).toContain('Cambio propuesto');
    expect(grid).toContain('+18');
    expect(grid).toContain('Decisión');
    expect(grid).toContain('Aceptada');
  });

  it('offers to read the content instead of loading it, and emits the primary event', () => {
    create({ moment: edit });
    render();
    expect(root.textContent).toContain(
      'El contenido de este evento se carga solo cuando lo pedís.',
    );
    expect(fixture.debugElement.query(By.directive(EvidenceEventDetailComponent))).toBeNull();
    const requested: TimelineItem[] = [];
    fixture.componentInstance.detailRequested.subscribe(item => requested.push(item));
    buttonWith('Ver detalle')?.click();
    expect(requested.map(item => item.eventId)).toEqual(['m2']);
  });

  it('says there is no content when the record keeps none', () => {
    create({
      moment: testMoment('np', 4, { primary: testItem('np', { payloadAvailable: false }) }),
    });
    render();
    expect(root.textContent).toContain('Este registro no guarda contenido para mostrar.');
    expect(buttonWith('Ver detalle')).toBeUndefined();
  });

  it('embeds the content the page is reading and forwards what it asks for', () => {
    create({
      moment: edit,
      selectedItem: edit.primary,
      detailState: 'loading',
      attemptId: 'attempt-1',
    });
    render();
    const detail = fixture.debugElement.query(By.directive(EvidenceEventDetailComponent));
    expect(detail).not.toBeNull();
    expect(root.textContent).not.toContain(
      'El contenido de este evento se carga solo cuando lo pedís.',
    );
    const component = detail.componentInstance as EvidenceEventDetailComponent;
    expect(component.embedded()).toBe(true);
    const references: EvidenceReference[] = [];
    let closed = 0;
    let retried = 0;
    fixture.componentInstance.referenceRequested.subscribe(reference => references.push(reference));
    fixture.componentInstance.detailClosed.subscribe(() => closed++);
    fixture.componentInstance.detailRetry.subscribe(() => retried++);
    component.eventSelected.emit('e9');
    component.outputRequested.emit('cmd-1');
    component.retry.emit();
    component.closed.emit();
    expect(references).toEqual([{ eventId: 'e9' }, { eventId: 'cmd-1', output: true }]);
    expect(retried).toBe(1);
    expect(closed).toBe(1);
  });

  it('ignores a content that belongs to another moment', () => {
    create({ moment: edit, selectedItem: testItem('unrelated') });
    render();
    expect(fixture.debugElement.query(By.directive(EvidenceEventDetailComponent))).toBeNull();
  });

  it('asks for the content of a turn by itself, once, and not for the other kinds', () => {
    create({ moment: turn });
    const requested: string[] = [];
    fixture.componentInstance.detailRequested.subscribe(item => requested.push(item.eventId));
    render();
    expect(requested).toEqual(['m1']);
    fixture.componentRef.setInput('allMoments', [...all]);
    render();
    expect(requested).toEqual(['m1']);
    fixture.componentRef.setInput('moment', edit);
    render();
    expect(requested).toEqual(['m1']);
  });

  it('does not ask again for a turn whose content is already open', () => {
    create({ moment: turn, selectedItem: turn.primary });
    const requested: string[] = [];
    fixture.componentInstance.detailRequested.subscribe(item => requested.push(item.eventId));
    render();
    expect(requested).toEqual([]);
  });

  it('lists what a turn did and the turn a child belongs to, as links to other moments', () => {
    create({ moment: turn });
    render();
    const requested: string[] = [];
    fixture.componentInstance.momentRequested.subscribe(id => requested.push(id));
    expect(root.textContent).toContain('Qué hizo el agente');
    buttonWith('Student.java')?.click();
    expect(requested).toEqual(['m2']);
    fixture.componentRef.setInput('moment', edit);
    render();
    buttonWith('Ver el pedido 1')?.click();
    expect(requested).toEqual(['m2', 'm1']);
  });

  it('tells what was recorded while the app was away, with links to those moments', () => {
    create({ moment: away });
    render();
    const text = root.textContent ?? '';
    expect(text).toContain('Qué se registró mientras tanto');
    expect(text).toContain('1 pedido al agente · 1 edición del agente.');
    const requested: string[] = [];
    fixture.componentInstance.momentRequested.subscribe(id => requested.push(id));
    [...root.querySelectorAll<HTMLButtonElement>('.links button')].at(-1)?.click();
    expect(requested.length).toBe(1);
  });

  it('says nothing else was recorded when the interval is empty', () => {
    create({ moment: away, allMoments: [away] });
    render();
    expect(root.textContent).toContain('No hay otra actividad registrada durante este intervalo.');
  });

  it('lists the recorded events and opens one of them', () => {
    const extra = testItem('x2', { type: 'FILE_CHANGED' });
    create({
      moment: testMoment('m5', 6, { events: [testItem('m5'), extra] }),
    });
    render();
    expect(root.textContent).toContain('Evidencia registrada');
    const linked = fixture.debugElement.query(By.directive(EvidenceLinkedEventsComponent));
    const requested: string[] = [];
    fixture.componentInstance.detailRequested.subscribe(item => requested.push(item.eventId));
    (linked.componentInstance as EvidenceLinkedEventsComponent).eventSelected.emit('x2');
    expect(requested).toEqual(['x2']);
  });

  it('shows the position and steps through the listed moments', () => {
    create({ moment: edit, position: { index: 2, total: 5 } });
    render();
    expect(root.textContent).toContain('3 de 5 momentos');
    const steps: (1 | -1)[] = [];
    fixture.componentInstance.stepRequested.subscribe(step => steps.push(step));
    buttonWith('Anterior')?.click();
    buttonWith('Siguiente')?.click();
    expect(steps).toEqual([-1, 1]);
  });

  it('disables the steps at the ends and says when the moment is outside the filter', () => {
    create({ moment: edit, position: { index: 0, total: 1 } });
    render();
    expect(buttonWith('Anterior')?.disabled).toBe(true);
    expect(buttonWith('Siguiente')?.disabled).toBe(true);
    fixture.componentRef.setInput('position', null);
    render();
    expect(root.textContent).toContain('Fuera del filtro actual');
  });

  it('closes with Escape and with the close button, and focuses its region', () => {
    create({ moment: edit });
    render();
    let closed = 0;
    fixture.componentInstance.closed.subscribe(() => closed++);
    const region = root.querySelector<HTMLElement>('section[role="region"]')!;
    expect(region.getAttribute('tabindex')).toBe('-1');
    fixture.componentInstance.focus();
    expect(document.activeElement).toBe(region);
    region.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    root.querySelector<HTMLButtonElement>('button[aria-label="Cerrar el detalle"]')?.click();
    expect(closed).toBe(2);
  });

  it('does not emit closed while there is no moment', () => {
    create();
    render();
    let closed = 0;
    fixture.componentInstance.closed.subscribe(() => closed++);
    root
      .querySelector<HTMLElement>('section[role="region"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(closed).toBe(0);
  });
});
