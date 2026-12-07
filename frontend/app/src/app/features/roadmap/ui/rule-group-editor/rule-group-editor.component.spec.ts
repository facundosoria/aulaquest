import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  RuleGroupEditorComponent,
  type RuleGroupEditorGroup,
  type RuleGroupOpChange,
  type RuleGroupXpChange,
} from './rule-group-editor.component';

const GROUPS: RuleGroupEditorGroup[] = [
  {
    id: 0,
    op: 'AND',
    minXpText: '',
    depth: 0,
    leaves: [{ id: 'a', name: 'Node A' }],
    groups: [{ id: 1, label: 'el equipo del módulo' }],
  },
  {
    id: 1,
    op: 'OR',
    minXpText: '200',
    depth: 1,
    leaves: [
      { id: 'b', name: 'Node B', invalidNote: 'Refused: it closes a cycle' },
      { id: 'c', name: 'Node C' },
    ],
    groups: [],
  },
];

interface Mounted {
  fixture: ComponentFixture<RuleGroupEditorComponent>;
  host: HTMLElement;
  events: {
    active: number[];
    op: RuleGroupOpChange[];
    xp: RuleGroupXpChange[];
    leaf: string[];
    group: number[];
    mark: number[];
  };
}

function mount(inputs: Record<string, unknown> = {}): Mounted {
  TestBed.configureTestingModule({
    imports: [RuleGroupEditorComponent],
    providers: [provideFakeI18n()],
  });
  const fixture = TestBed.createComponent(RuleGroupEditorComponent);
  fixture.componentRef.setInput('groups', GROUPS);
  fixture.componentRef.setInput('titleOf', (id: number) => (id === 0 ? 'Root' : `Group ${id}`));
  Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
  const events: Mounted['events'] = { active: [], op: [], xp: [], leaf: [], group: [], mark: [] };
  const editor = fixture.componentInstance;
  editor.activeGroupChange.subscribe(id => events.active.push(id));
  editor.opChange.subscribe(change => events.op.push(change));
  editor.xpChange.subscribe(change => events.xp.push(change));
  editor.removeLeaf.subscribe(id => events.leaf.push(id));
  editor.removeGroup.subscribe(id => events.group.push(id));
  editor.markToggle.subscribe(id => events.mark.push(id));
  fixture.detectChanges();
  return { fixture, host: fixture.nativeElement as HTMLElement, events };
}

function card(host: HTMLElement, id: number): HTMLElement {
  const element = host.querySelector<HTMLElement>(`[data-group="${id}"]`);
  if (!element) throw new Error(`group ${id} not rendered`);
  return element;
}

function buttonByText(scope: HTMLElement, text: string): HTMLButtonElement {
  const button = Array.from(scope.querySelectorAll('button')).find(candidate =>
    candidate.textContent?.trim().startsWith(text),
  );
  if (!button) throw new Error(`button "${text}" not found`);
  return button;
}

describe('RuleGroupEditorComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('renders one named group per view, indented by depth, with the active one pressed', () => {
    const { host } = mount({ activeGroupId: 1 });

    const root = card(host, 0);
    const child = card(host, 1);
    expect(root.getAttribute('role')).toBe('group');
    expect(root.getAttribute('aria-label')).toBe('Root');
    expect(child.style.getPropertyValue('--group-depth')).toBe('1');
    expect(buttonByText(root, 'Root').getAttribute('aria-pressed')).toBe('false');
    const active = buttonByText(child, 'el equipo del módulo');
    expect(active.getAttribute('aria-pressed')).toBe('true');
    expect(active.textContent).toContain('requirementsPicker.activeGroup');
    const description = host.querySelector(`#${active.getAttribute('aria-describedby') ?? ''}`);
    expect(description?.textContent).toContain('requirementsPicker.useAsActiveAria');
  });

  it('emits the active group, the operator and the minimum XP of a group', () => {
    const { host, events } = mount();
    const child = card(host, 1);

    buttonByText(child, 'el equipo del módulo').click();
    buttonByText(child, 'requirementsPicker.opAnd').click();
    const input = child.querySelector('input');
    if (!input) throw new Error('xp input missing');
    expect(input.value).toBe('200');
    input.value = '350';
    input.dispatchEvent(new Event('input'));

    expect(events.active).toEqual([1]);
    expect(events.op).toEqual([{ groupId: 1, op: 'AND' }]);
    expect(events.xp).toEqual([{ groupId: 1, text: '350' }]);
  });

  it('marks the operator in use as pressed', () => {
    const { host } = mount();

    expect(
      buttonByText(card(host, 1), 'requirementsPicker.opOr').getAttribute('aria-pressed'),
    ).toBe('true');
    expect(
      buttonByText(card(host, 0), 'requirementsPicker.opAnd').getAttribute('aria-pressed'),
    ).toBe('true');
  });

  it('shows the XP error only on the group typed wrong', () => {
    const { host } = mount({ invalidXpGroupId: 1 });

    expect(card(host, 1).textContent).toContain('requirementsPicker.xpInvalid');
    expect(card(host, 0).textContent).not.toContain('requirementsPicker.xpInvalid');
    expect(card(host, 1).querySelector('input')?.getAttribute('aria-invalid')).toBe('true');
  });

  it('removes leaves and subgroups, never the root, and says why a leaf is refused', () => {
    const { host, events } = mount();
    const child = card(host, 1);

    expect(child.textContent).toContain('Refused: it closes a cycle');
    child.querySelector<HTMLButtonElement>('[data-leaf="b"] button')?.click();
    buttonByText(child, 'requirementsPicker.removeGroup').click();

    expect(events.leaf).toEqual(['b']);
    expect(events.group).toEqual([1]);
    expect(card(host, 0).textContent).not.toContain('requirementsPicker.removeGroup');
  });

  it('lists subgroups as notes unless they can be marked', () => {
    const plain = mount();
    expect(card(plain.host, 0).textContent).toContain('graphEditor.rule.contains');
    TestBed.resetTestingModule();

    const { host, events } = mount({ markable: true, markedGroupIds: [1] });
    const toggle = buttonByText(card(host, 0), 'el equipo del módulo');
    expect(toggle.getAttribute('aria-pressed')).toBe('true');
    toggle.click();
    expect(events.mark).toEqual([1]);
    expect(card(host, 0).textContent).not.toContain('graphEditor.rule.contains');
  });

  it('shows the empty hint and can hide the XP of an empty root', () => {
    const empty: RuleGroupEditorGroup[] = [
      { id: 0, op: 'AND', minXpText: '', depth: 0, leaves: [], groups: [] },
    ];
    const { host, fixture } = mount({ groups: empty });
    expect(card(host, 0).textContent).toContain('requirementsPicker.groupEmpty');
    expect(card(host, 0).querySelector('input')).not.toBeNull();

    fixture.componentRef.setInput('hideEmptyRootXp', true);
    fixture.detectChanges();
    expect(card(host, 0).querySelector('input')).toBeNull();
  });
});
