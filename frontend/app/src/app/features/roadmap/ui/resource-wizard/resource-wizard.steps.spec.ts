import { describe, expect, it } from 'vitest';

import {
  availabilityIssue,
  availabilityLabel,
  availabilityWindow,
  contentIssues,
  dayText,
  emptyResourceDraft,
  requirementIssue,
  requirementLabel,
  ResourceWizardState,
  type AvailabilityDraft,
  type ResourceDraft,
} from './resource-wizard.state';

const t = (key: string, params?: Record<string, string | number>): string =>
  params ? `${key}${JSON.stringify(params)}` : key;

const link = (overrides: Partial<ResourceDraft> = {}): ResourceDraft => ({
  ...emptyResourceDraft(),
  kind: 'link',
  title: 'Guía',
  linkUrl: 'https://example.com/guia',
  ...overrides,
});

function window(kind: AvailabilityDraft['kind'], from = '', to = ''): AvailabilityDraft {
  return { kind, from, to };
}

describe('availabilityIssue', () => {
  it('needs the start day for «Desde una fecha»', () => {
    expect(availabilityIssue(window('from'))).toBe('from-missing');
    expect(availabilityIssue(window('from', '2026-11-20'))).toBeNull();
  });

  it('needs both days for «Durante un período» and an end that is not before the start', () => {
    expect(availabilityIssue(window('range', '2026-11-20'))).toBe('range-missing');
    expect(availabilityIssue(window('range', '2026-11-20', '2026-11-19'))).toBe('range-order');
    expect(availabilityIssue(window('range', '2026-11-20', '2026-11-20'))).toBeNull();
  });

  it('asks for nothing when it is always available', () => {
    expect(availabilityIssue(window('always'))).toBeNull();
  });
});

describe('availabilityWindow', () => {
  it('keeps no bound when it is always available', () => {
    expect(availabilityWindow(window('always'))).toEqual({});
  });

  it('opens from the start of the day, with no end, for «Desde una fecha»', () => {
    const { availableFrom, availableUntil } = availabilityWindow(window('from', '2026-11-20'));

    expect(new Date(availableFrom ?? '').getTime()).toBe(
      new Date(2026, 10, 20, 0, 0, 0, 0).getTime(),
    );
    expect(availableUntil).toBeUndefined();
  });

  it('closes at the end of the last day for «Durante un período»', () => {
    const { availableFrom, availableUntil } = availabilityWindow(
      window('range', '2026-11-18', '2026-11-30'),
    );

    expect(new Date(availableFrom ?? '').getTime()).toBe(new Date(2026, 10, 18).getTime());
    expect(new Date(availableUntil ?? '').getTime()).toBe(
      new Date(2026, 10, 30, 23, 59, 59, 999).getTime(),
    );
  });

  it('keeps no bound while the availability is still invalid', () => {
    expect(availabilityWindow(window('range', '2026-11-20', '2026-11-19'))).toEqual({});
  });
});

describe('labels', () => {
  it('writes the days as the boceto does', () => {
    expect(dayText('2026-11-20')).toBe('20/11/2026');
    expect(dayText('')).toBe('');
  });

  it('names the availability with the keys of the unit list', () => {
    expect(availabilityLabel(window('always'), t)).toBe('roadmapNodes.availability.always');
    expect(availabilityLabel(window('from', '2026-11-20'), t)).toBe(
      'roadmapNodes.availability.from{"date":"20/11/2026"}',
    );
    expect(availabilityLabel(window('range', '2026-11-18', '2026-11-30'), t)).toBe(
      'roadmapNodes.availability.range{"from":"18/11/2026","to":"30/11/2026"}',
    );
    expect(availabilityLabel(window('from'), t)).toBe('resourceWizard.availability.noDate');
  });

  it('names the requirement: the previous resource, none, or the picked ones', () => {
    const titleOf = (id: string): string => `T-${id}`;
    const none = { kind: 'none', picked: [] } as const;
    const order = { kind: 'order', picked: [] } as const;

    expect(requirementLabel(order, { title: 'Anterior' }, titleOf, t)).toBe(
      'roadmapNodes.requirement.after{"name":"Anterior"}',
    );
    expect(requirementLabel(order, null, titleOf, t)).toBe('roadmapNodes.requirement.none');
    expect(requirementLabel(none, { title: 'Anterior' }, titleOf, t)).toBe(
      'roadmapNodes.requirement.none',
    );
    expect(requirementLabel({ kind: 'pick', picked: ['a'] }, null, titleOf, t)).toBe(
      'roadmapNodes.requirement.after{"name":"T-a"}',
    );
    expect(requirementLabel({ kind: 'pick', picked: ['a', 'b'] }, null, titleOf, t)).toBe(
      'resourceWizard.requirements.afterMany{"count":2}',
    );
    expect(requirementLabel({ kind: 'pick', picked: [] }, null, titleOf, t)).toBe(
      'resourceWizard.requirements.pending',
    );
  });
});

describe('requirementIssue', () => {
  it('needs at least one resource for «Recursos que elijo» and nothing else', () => {
    expect(requirementIssue({ kind: 'pick', picked: [] })).toBe('pick-empty');
    expect(requirementIssue({ kind: 'pick', picked: ['a'] })).toBeNull();
    expect(requirementIssue({ kind: 'order', picked: [] })).toBeNull();
    expect(requirementIssue({ kind: 'none', picked: [] })).toBeNull();
  });
});

describe('file limits', () => {
  it('takes a file of the course list up to the editor limit', () => {
    const file = new File(['x'], 'apunte.pdf', { type: 'application/pdf' });

    expect(contentIssues(link({ kind: 'file', file }))).toEqual([]);
  });

  it('refuses a type the course does not accept', () => {
    const file = new File(['x'], 'programa.exe');

    expect(contentIssues(link({ kind: 'file', file }))).toEqual([
      { field: 'file', reason: 'invalid' },
    ]);
  });

  it('refuses a file over the editor limit of 20 MB', () => {
    const file = new File(['x'], 'grande.pdf', { type: 'application/pdf' });
    Object.defineProperty(file, 'size', { value: 20 * 1024 * 1024 + 1 });

    expect(contentIssues(link({ kind: 'file', file }))).toEqual([
      { field: 'file', reason: 'invalid' },
    ]);
  });
});

describe('ResourceWizardState steps 2 and 3', () => {
  function validContent(state: ResourceWizardState): void {
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
  }

  it('does not leave the availability step while the dates are missing, and shows why', () => {
    const state = new ResourceWizardState();
    validContent(state);
    expect(state.goTo(2)).toBe(true);
    state.setAvailability({ kind: 'from' });

    expect(state.goTo(3)).toBe(false);
    expect(state.step()).toBe(2);
    expect(state.availabilityErrorsShown()).toBe(true);
    expect(state.reached()).toBe(2);
  });

  it('keeps the dates typed when the availability kind changes', () => {
    const state = new ResourceWizardState();
    state.setAvailability({ kind: 'range', from: '2026-11-18', to: '2026-11-30' });
    state.setAvailability({ kind: 'from' });

    expect(state.availability()).toEqual({ kind: 'from', from: '2026-11-18', to: '2026-11-30' });
  });

  it('asks for at least one picked resource before the final step', () => {
    const state = new ResourceWizardState();
    validContent(state);
    state.goTo(2);
    state.goTo(3);
    state.setRequirementKind('pick');

    expect(state.submission()).toBeNull();
    expect(state.requirementErrorsShown()).toBe(true);
    expect(state.step()).toBe(3);

    state.togglePicked('a', true);
    state.togglePicked('a', true);
    expect(state.requirement().picked).toEqual(['a']);
    state.togglePicked('a', false);
    expect(state.requirement().picked).toEqual([]);
  });

  it('goes back to the first step that is not valid when the final step is confirmed', () => {
    const state = new ResourceWizardState();
    state.goTo(1);
    state.next();

    expect(state.submission()).toBeNull();
    expect(state.step()).toBe(1);
    expect(state.contentErrorsShown()).toBe(true);
    expect(state.firstInvalidStep()).toBe(1);
  });

  it('gives the whole submission once every step is valid', () => {
    const state = new ResourceWizardState();
    validContent(state);
    state.setAvailability({ kind: 'from', from: '2026-11-20' });
    state.setRequirementKind('none');

    const submission = state.submission();

    expect(submission?.draft.title).toBe('Guía');
    expect(submission?.availability).toEqual({ kind: 'from', from: '2026-11-20', to: '' });
    expect(submission?.requirement).toEqual({ kind: 'none', picked: [] });
    expect(state.firstInvalidStep()).toBeNull();
  });
});
