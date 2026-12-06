import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { RequirementUnit } from '../../domain/requirement-picker';
import { RequirementsCanvasComponent, type RequirementPick } from './requirements-canvas.component';

const NODE_UNITS: RequirementUnit[] = [
  {
    id: 'u1',
    name: 'Unidad 1',
    order: 0,
    eligible: false,
    reasons: [],
    nodeNames: ['A', 'B', 'Este'],
    items: [
      { id: 'a', name: 'A', eligible: true, self: false, index: 0, reasons: [] },
      { id: 'b', name: 'B', eligible: false, self: false, index: 1, reasons: ['optional'] },
      { id: 'c', name: 'Este', eligible: false, self: true, index: 2, reasons: ['self'] },
    ],
  },
];

const UNIT_UNITS: RequirementUnit[] = [
  {
    id: 'u1',
    name: 'Unidad 1',
    order: 0,
    eligible: true,
    reasons: [],
    nodeNames: ['A', 'B'],
    items: [],
  },
  {
    id: 'u2',
    name: 'Unidad 2',
    order: 1,
    eligible: false,
    reasons: ['containment'],
    nodeNames: ['C'],
    items: [],
  },
];

describe('RequirementsCanvasComponent', () => {
  let fixture: ComponentFixture<RequirementsCanvasComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  function open(
    mode: 'node' | 'section',
    units: RequirementUnit[],
    selected: string[] = [],
  ): RequirementsCanvasComponent {
    fixture = TestBed.createComponent(RequirementsCanvasComponent);
    fixture.componentRef.setInput('mode', mode);
    fixture.componentRef.setInput('units', units);
    fixture.componentRef.setInput('selected', selected);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function buttons(): HTMLButtonElement[] {
    return Array.from(host().querySelectorAll<HTMLButtonElement>('button.pick'));
  }

  it('draws the nodes of the unit and says which ones are picked', () => {
    open('node', NODE_UNITS, ['a']);

    expect(buttons()).toHaveLength(3);
    expect(buttons()[0].getAttribute('aria-pressed')).toBe('true');
    expect(buttons()[1].getAttribute('aria-pressed')).toBe('false');
    expect(buttons()[0].textContent).toContain('A');
    expect(buttons()[0].textContent).toContain('✓');
  });

  it('says why the policy refuses a node and does not mark it', () => {
    const component = open('node', NODE_UNITS);
    const picked: RequirementPick[] = [];
    const blocked: string[] = [];
    component.toggled.subscribe(value => picked.push(value));
    component.blocked.subscribe(value => blocked.push(value));

    buttons()[1].click();

    expect(picked).toEqual([]);
    expect(blocked).toEqual(['B']);
    expect(buttons()[1].textContent).toContain('es opcional');
  });

  it('emits a pick for an eligible node', () => {
    const component = open('node', NODE_UNITS);
    const picked: RequirementPick[] = [];
    component.toggled.subscribe(value => picked.push(value));

    buttons()[0].click();

    expect(picked).toEqual([{ id: 'a', name: 'A', selected: true }]);
  });

  it('says when an eligible node is already in the rule', () => {
    fixture = TestBed.createComponent(RequirementsCanvasComponent);
    fixture.componentRef.setInput('mode', 'node');
    fixture.componentRef.setInput('units', NODE_UNITS);
    fixture.componentRef.setInput('inRule', ['a']);
    fixture.detectChanges();

    expect(buttons()[0].getAttribute('aria-pressed')).toBe('false');
    expect(buttons()[0].textContent).toContain('Ya está en la regla');
  });

  it('moves the focus with the arrow keys along the buttons', () => {
    open('node', NODE_UNITS);
    const canvas = host().querySelector<HTMLElement>('.canvas')!;

    canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();

    expect(document.activeElement).toBe(buttons()[1]);
  });

  it('draws one target per unit when the rule is a unit rule', () => {
    open('section', UNIT_UNITS, ['u1']);

    expect(buttons()).toHaveLength(2);
    expect(buttons()[0].getAttribute('aria-pressed')).toBe('true');
    expect(buttons()[1].getAttribute('aria-disabled')).toBe('true');
    expect(buttons()[1].textContent).toContain('Unidad 2');
    expect(buttons()[1].textContent).toContain('contiene a este elemento');
  });
});
