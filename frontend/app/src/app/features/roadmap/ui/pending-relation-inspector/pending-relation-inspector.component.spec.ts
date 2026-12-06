import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  PendingRelationInspectorComponent,
  type PendingRelationChoice,
} from './pending-relation-inspector.component';

/** Every createable type for C → F, «Requiere» refused. */
const TYPE_OPTIONS = [
  { value: 'REQUIRES', label: 'Requiere', disabled: true },
  { value: 'RECOMMENDS', label: 'Recomienda', disabled: false },
  { value: 'RELATED_TO', label: 'Relacionado con', disabled: false },
];

const RECOMMENDS: PendingRelationChoice = { label: 'Recomienda', allowed: true, reason: '' };
const REQUIRES_REFUSED: PendingRelationChoice = {
  label: 'Requiere',
  allowed: false,
  reason: 'Ya forma parte de la regla',
};

interface Mounted {
  fixture: ComponentFixture<PendingRelationInspectorComponent>;
  host: HTMLElement;
  events: { type: string[]; dismiss: number; create: number };
}

function mount(inputs: Record<string, unknown> = {}): Mounted {
  TestBed.configureTestingModule({
    imports: [PendingRelationInspectorComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(PendingRelationInspectorComponent);
  fixture.componentRef.setInput('ends', {
    top: 'Cuestionario',
    bottom: 'Validación final',
    arrow: '↓',
  });
  fixture.componentRef.setInput('typeOptions', TYPE_OPTIONS);
  fixture.componentRef.setInput('type', 'RECOMMENDS');
  fixture.componentRef.setInput('choice', RECOMMENDS);
  Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
  const events: Mounted['events'] = { type: [], dismiss: 0, create: 0 };
  const view = fixture.componentInstance;
  view.typeChange.subscribe(type => events.type.push(type));
  view.dismiss.subscribe(() => events.dismiss++);
  view.create.subscribe(() => events.create++);
  fixture.detectChanges();
  return { fixture, host: fixture.nativeElement as HTMLElement, events };
}

/** Text of an element with its whitespace collapsed, as the teacher reads it. */
function textOf(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/** The inner button of a kit button by its visible text. */
function buttonByText(host: HTMLElement, text: string): HTMLButtonElement {
  const button = [...host.querySelectorAll('button')].find(candidate => textOf(candidate) === text);
  if (!button) throw new Error(`button "${text}" not found`);
  return button;
}

describe('PendingRelationInspectorComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  /*
   * Rule: «Nueva relación» reads like the saved relation view: first end, the arrow with the
   * chosen type, last end, and the heading is the inspector's name and focus target.
   * Source: docs/roadmap/learning-map-inspector.md, Views (New relation).
   * Given C → F with «Recomienda» chosen
   * When the view renders
   * Then the kicker reads «Nueva relación», the heading «Cuestionario ↓ Recomienda Validación
   *   final», it is `#graph-panel-title` and focusable by script
   */
  it('renders both ends with the arrow and the chosen type as the panel heading', () => {
    const { host } = mount();
    const heading = host.querySelector('h3');

    expect(textOf(host.querySelector('.kicker'))).toBe('Nueva relación');
    expect(heading?.id).toBe('graph-panel-title');
    expect(heading?.getAttribute('tabindex')).toBe('-1');
    expect([...(heading?.children ?? [])].map(textOf)).toEqual([
      'Cuestionario',
      '↓ Recomienda',
      'Validación final',
    ]);
  });

  /*
   * Rule: every createable type is offered, the refused ones disabled, so the teacher sees why a
   * type is missing instead of not finding it.
   * Source: docs/roadmap/learning-map-editor.md, quick type picker («Más opciones…»).
   * Given «Requiere» refused for this pair
   * When the type select renders
   * Then it lists the three types, «Requiere» disabled, «Recomienda» selected
   */
  it('lists every type with the refused ones disabled', () => {
    const { host } = mount();
    const select = host.querySelector<HTMLSelectElement>('select');

    expect(
      [...(select?.options ?? [])].map(option => [option.text.trim(), option.disabled]),
    ).toEqual([
      ['Requiere', true],
      ['Recomienda', false],
      ['Relacionado con', false],
    ]);
    expect(textOf(host.querySelector('label'))).toBe('Tipo');
  });

  /*
   * Rule: a refused type says why under the select and cannot be created; a failure of the last
   * attempt is announced as an alert, and «Crear» waits while a save is in flight.
   * Source: docs/roadmap/learning-map-inspector.md, Views (New relation).
   * Given «Requiere» chosen and refused, then an allowed type with an error, then a save in flight
   * When the view renders each time
   * Then the reason shows and «Crear» is disabled; the error is an alert; «Crear» is disabled
   */
  it('explains a refused type, announces a failure and disables «Crear» while busy', () => {
    const { fixture, host } = mount({ type: 'REQUIRES', choice: REQUIRES_REFUSED });

    expect(textOf(host.querySelector('.hint.is-error'))).toBe('Ya forma parte de la regla');
    expect(host.querySelector('[role="alert"]')).toBeNull();
    expect(buttonByText(host, 'Crear').disabled).toBe(true);

    fixture.componentRef.setInput('type', 'RECOMMENDS');
    fixture.componentRef.setInput('choice', RECOMMENDS);
    fixture.componentRef.setInput('error', 'No se pudo conectar los nodos.');
    fixture.detectChanges();

    expect(textOf(host.querySelector('[role="alert"]'))).toBe('No se pudo conectar los nodos.');
    expect(buttonByText(host, 'Crear').disabled).toBe(false);

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(buttonByText(host, 'Crear').disabled).toBe(true);
  });

  /*
   * Rule: the page validates and creates; the view only reports the picked type, «Crear» and
   * «Cancelar».
   * Source: PendingRelationInspectorComponent outputs (the page's `setPendingType`,
   *   `confirmPending` and `cancelPending`).
   * Given the view with an allowed type
   * When the teacher picks «Relacionado con», presses «Crear» and then «Cancelar»
   * Then `typeChange` emits RELATED_TO, and `create` and `dismiss` are emitted once each
   */
  it('emits the picked type, «Crear» and «Cancelar»', () => {
    const { host, events } = mount();
    const select = host.querySelector<HTMLSelectElement>('select');
    if (!select) throw new Error('type select missing');

    select.value = 'RELATED_TO';
    select.dispatchEvent(new Event('change'));
    buttonByText(host, 'Crear').click();
    buttonByText(host, 'Cancelar').click();

    expect(events.type).toEqual(['RELATED_TO']);
    expect(events.create).toBe(1);
    expect(events.dismiss).toBe(1);
  });
});
