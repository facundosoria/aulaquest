import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RelationInspectorComponent, type RelationFlowView } from './relation-inspector.component';

/** The A → E requirement as the page projects it: the dependent on top. */
const REQUIRES_VIEW: RelationFlowView = {
  top: 'Entrega final',
  bottom: 'Introducción',
  verb: 'Requiere',
  arrow: '↓',
  hidden: false,
};

/** The informational A → B «Recomienda». */
const INFO_VIEW: RelationFlowView = {
  top: 'Introducción',
  bottom: 'Práctica guiada',
  verb: 'Recomienda',
  arrow: '↓',
  hidden: false,
};

type EventName = 'back' | 'save' | 'remove' | 'editRule' | 'label' | 'visible';

interface Mounted {
  fixture: ComponentFixture<RelationInspectorComponent>;
  host: HTMLElement;
  /** Every output, in the order it was emitted, with its value when it has one. */
  events: (EventName | `label:${string}` | `visible:${boolean}`)[];
}

function mount(inputs: Record<string, unknown> = {}): Mounted {
  TestBed.configureTestingModule({
    imports: [RelationInspectorComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(RelationInspectorComponent);
  fixture.componentRef.setInput('kind', 'requires');
  fixture.componentRef.setInput('text', 'Entrega final requiere Introducción');
  fixture.componentRef.setInput('view', REQUIRES_VIEW);
  fixture.componentRef.setInput('labelMax', 80);
  Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
  const events: Mounted['events'] = [];
  const view = fixture.componentInstance;
  view.back.subscribe(() => events.push('back'));
  view.save.subscribe(() => events.push('save'));
  view.remove.subscribe(() => events.push('remove'));
  view.editRule.subscribe(() => events.push('editRule'));
  view.labelChange.subscribe(label => events.push(`label:${label}`));
  view.visibleChange.subscribe(visible => events.push(`visible:${visible}`));
  fixture.detectChanges();
  return { fixture, host: fixture.nativeElement as HTMLElement, events };
}

/** Text of an element with its whitespace collapsed, as the teacher reads it. */
function textOf(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/** A button by its visible text (the inner button of a kit button). */
function buttonByText(host: HTMLElement, text: string): HTMLButtonElement {
  const button = [...host.querySelectorAll('button')].find(candidate => textOf(candidate) === text);
  if (!button) throw new Error(`button "${text}" not found`);
  return button;
}

/** Visible texts of every action button, in order. */
function actionsOf(host: HTMLElement): string[] {
  return [...host.querySelectorAll('.actions button')].map(textOf);
}

describe('RelationInspectorComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  /*
   * Rule: the relation is a flow, ORIGEN, the type on a line with an arrow, DESTINO; the heading
   * carries the whole sentence for screen readers and the flow is hidden from them.
   * Source: docs/roadmap/learning-map-inspector.md, Relation view.
   * Given the A → E requirement, projected as «Entrega final ↓ Requiere Introducción»
   * When the view renders
   * Then the ends read Origen / Destino with their names in a tooltip, the badge «Requiere», and
   *   the heading `#graph-panel-title` is named by the sentence
   */
  it('renders the relation as origin, type and destination under a named heading', () => {
    const { host } = mount();
    const heading = host.querySelector('h3');

    expect(heading?.id).toBe('graph-panel-title');
    expect(textOf(heading)).toBe('Relación');
    expect(heading?.getAttribute('aria-label')).toBe('Entrega final requiere Introducción');
    expect(host.querySelector('.edge-editor')?.getAttribute('aria-labelledby')).toBe(
      'graph-panel-title',
    );
    const ends = [...host.querySelectorAll('.edge-end')].map(end => [
      textOf(end.querySelector('.edge-role')),
      textOf(end.querySelector('.edge-name')),
      end.querySelector('.edge-name')?.getAttribute('title'),
    ]);
    expect(ends).toEqual([
      ['Origen', 'Entrega final', 'Entrega final'],
      ['Destino', 'Introducción', 'Introducción'],
    ]);
    const link = host.querySelector('.edge-link');
    expect(link?.getAttribute('aria-hidden')).toBe('true');
    expect(textOf(link?.querySelector('.edge-badge'))).toBe('Requiere');
    expect(textOf(link?.querySelector('.edge-arrow'))).toBe('↓');
    expect(host.querySelector('.edge-flow')?.getAttribute('data-kind')).toBe('requires');
  });

  it('opens the owning rule instead of offering an unsaveable draft removal', () => {
    const { host, events } = mount();
    expect(actionsOf(host)).toEqual(['Editar regla']);
    buttonByText(host, 'Editar regla').click();
    expect(events).toEqual(['editRule']);
  });

  /*
   * Rule: an informational relation is saved at once: its own label and visibility, «Guardar»
   * only while something changed, and «Eliminar relación», which the page confirms first.
   * Source: docs/roadmap/learning-map-inspector.md, Relation view (Informational).
   * Given A → B «Recomienda» with the label «Ver antes» and visible
   * When it renders clean, and then dirty
   * Then the explanation, label and checkbox show; «Guardar» is disabled, then enabled
   */
  it('renders the label, the visibility and «Guardar» of an informational relation', () => {
    const { fixture, host } = mount({
      kind: 'info',
      view: INFO_VIEW,
      label: 'Ver antes',
      visible: true,
    });

    expect(textOf(host.querySelector('.hint'))).toBe('Relación informativa: no bloquea el acceso.');
    const label = host.querySelector<HTMLInputElement>('input[type="text"]');
    expect(label?.value).toBe('Ver antes');
    expect(label?.getAttribute('maxlength')).toBe('80');
    expect(host.querySelector<HTMLInputElement>('input[type="checkbox"]')?.checked).toBe(true);
    expect(actionsOf(host)).toEqual(['Eliminar relación', 'Guardar']);
    expect(buttonByText(host, 'Guardar').disabled).toBe(true);

    fixture.componentRef.setInput('dirty', true);
    fixture.detectChanges();

    expect(buttonByText(host, 'Guardar').disabled).toBe(false);
  });

  /*
   * Rule: the page owns what is typed; the view reports every change and the two commands.
   * Source: RelationInspectorComponent outputs (the page's `edgeLabel`, `edgeVisible`,
   *   `saveRelation` and `requestRemoveRelation`).
   * Given A → B «Recomienda», dirty
   * When the teacher types a label, unticks the visibility, saves and asks to remove it
   * Then the label, the visibility, `save` and `remove` are emitted in that order
   */
  it('emits the typed label, the visibility, «Guardar» and «Eliminar relación»', () => {
    const { host, events } = mount({ kind: 'info', view: INFO_VIEW, dirty: true });
    const label = host.querySelector<HTMLInputElement>('input[type="text"]');
    const visible = host.querySelector<HTMLInputElement>('input[type="checkbox"]');
    if (!label || !visible) throw new Error('label or visibility missing');

    label.value = 'Lectura previa';
    label.dispatchEvent(new Event('input'));
    visible.click();
    buttonByText(host, 'Guardar').click();
    buttonByText(host, 'Eliminar relación').click();

    expect(events).toEqual(['label:Lectura previa', 'visible:false', 'save', 'remove']);
  });

  /*
   * Rule: while a save or removal of an informational relation is in flight, its fields and
   * buttons are disabled, and a failure is announced as an alert.
   * Source: docs/roadmap/learning-map-inspector.md, Relation view (Informational).
   * Given A → B «Recomienda», dirty, saving, with the last failure
   * When the view renders
   * Then the label, the checkbox and both buttons are disabled and the error is an alert
   */
  it('disables the informational relation while saving and announces a failure', () => {
    const { host } = mount({
      kind: 'info',
      view: INFO_VIEW,
      dirty: true,
      saving: true,
      error: 'La relación no se guardó.',
    });

    expect(host.querySelector<HTMLInputElement>('input[type="text"]')?.disabled).toBe(true);
    expect(host.querySelector<HTMLInputElement>('input[type="checkbox"]')?.disabled).toBe(true);
    expect(buttonByText(host, 'Guardar').disabled).toBe(true);
    expect(buttonByText(host, 'Eliminar relación').disabled).toBe(true);
    expect(textOf(host.querySelector('[role="alert"]'))).toBe('La relación no se guardó.');
  });

  /*
   * Rule: the back arrow and Escape go back to the node's tabs, except that Escape belongs to the
   * removal confirmation while it is open; other keys do nothing.
   * Source: docs/roadmap/learning-map-inspector.md, Views (secondary views start with a back
   *   arrow); the page's `closeEdgeEditor`.
   * Given the view, then the view with the removal confirmation open
   * When the teacher presses the back arrow, Enter, Escape, and then Escape again
   * Then `back` is emitted for the arrow and the first Escape only, and that Escape is consumed
   */
  it('goes back with the arrow and with Escape, unless the confirmation is open', () => {
    const { fixture, host, events } = mount();
    const editor = host.querySelector('.edge-editor');
    if (!editor) throw new Error('relation view missing');

    host.querySelector<HTMLButtonElement>('.view-head button')?.click();
    editor.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    const escape = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    editor.dispatchEvent(escape);
    expect(escape.defaultPrevented).toBe(true);
    expect(events).toEqual(['back', 'back']);

    fixture.componentRef.setInput('confirmingRemoval', true);
    fixture.detectChanges();
    const ignored = new KeyboardEvent('keydown', {
      key: 'Escape',
      bubbles: true,
      cancelable: true,
    });
    editor.dispatchEvent(ignored);

    expect(ignored.defaultPrevented).toBe(false);
    expect(events).toEqual(['back', 'back']);
    expect(host.querySelector('.view-head button')?.getAttribute('aria-label')).toBe('Volver');
  });
});
