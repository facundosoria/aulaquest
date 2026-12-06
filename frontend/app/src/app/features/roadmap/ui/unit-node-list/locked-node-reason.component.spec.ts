import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { MissingRule, RuleGroup } from '../../data-access/roadmap/roadmap.models';
import type { UnitNodeEntry } from '../../data-access/roadmap/unit-content';
import { LockedNodeReasonComponent } from './locked-node-reason.component';

const SECRET = 'Título secreto del nodo';

const entry = (overrides: Partial<UnitNodeEntry> & { id: string }): UnitNodeEntry => ({
  type: 'theoretical-challenge',
  status: 'enabled',
  isMandatory: true,
  ...overrides,
});

const locked = (overrides: Partial<UnitNodeEntry> = {}): UnitNodeEntry =>
  entry({
    id: 'locked',
    status: 'locked',
    blockReason: 'prerequisite_pending',
    title: SECRET,
    ...overrides,
  });

function render(
  node: UnitNodeEntry,
  nodes: readonly UnitNodeEntry[],
  inputs: {
    names?: ReadonlyMap<string, string>;
    prerequisiteIds?: ReadonlyMap<string, readonly string[]>;
  } = {},
): string {
  TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  const fixture = TestBed.createComponent(LockedNodeReasonComponent);
  fixture.componentRef.setInput('node', node);
  fixture.componentRef.setInput('nodes', nodes);
  if (inputs.names) fixture.componentRef.setInput('names', inputs.names);
  if (inputs.prerequisiteIds) {
    fixture.componentRef.setInput('prerequisiteIds', inputs.prerequisiteIds);
  }
  fixture.detectChanges();
  return (fixture.nativeElement as HTMLElement).textContent;
}

describe('LockedNodeReasonComponent', () => {
  it('shows the rule with its prerequisite and the XP, never the title of the locked node', () => {
    const rule: RuleGroup = { op: 'AND', minXp: 300, operands: [{ elementId: 'first' }] };
    const missing: MissingRule = {
      op: 'AND',
      missingElements: ['first'],
      missingGroups: [],
      missingXp: 50,
    };
    const node = locked({ rule, missing });

    const text = render(node, [entry({ id: 'first', title: 'Rectificaciones' }), node]);

    expect(text).toContain('Rectificaciones');
    expect(text).toContain('50');
    expect(text).not.toContain(SECRET);
  });

  it('names the pending prerequisite on an older backend without a rule', () => {
    const node = locked();

    const text = render(node, [entry({ id: 'first', title: 'Introducción' }), node], {
      prerequisiteIds: new Map([['locked', ['first']]]),
    });

    expect(text).toContain('Introducción');
    expect(text).not.toContain(SECRET);
  });

  it('does not reveal a prerequisite that is locked too', () => {
    const other = locked({ id: 'other', title: 'Otro secreto' });
    const node = locked();

    const text = render(node, [other, node], {
      names: new Map([['other', 'Otro secreto']]),
      prerequisiteIds: new Map([['locked', ['other']]]),
    });

    expect(text).not.toContain('Otro secreto');
    expect(text.trim()).not.toBe('');
  });

  it('says why when the lock is not about prerequisites', () => {
    const node = locked({ blockReason: 'date_restricted' });

    const text = render(node, [node]);

    expect(text.trim()).not.toBe('');
    expect(text).not.toContain(SECRET);
  });
});
