import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { PrerequisiteMode, RuleGroup } from '../../data-access/roadmap/roadmap.models';
import type { RuleCandidate } from '../../domain/unlock-rules';
import {
  describeRule,
  describeUnitRule,
  type RulesChoice,
  type RulesKind,
  RulesWizardComponent,
} from './rules-wizard.component';

function candidate(id: string, extra: Partial<RuleCandidate> = {}): RuleCandidate {
  return { id, name: `Nodo ${id}`, detail: 'Unidad 1', blocked: false, ...extra };
}

const CANDIDATES = [candidate('a'), candidate('b'), candidate('c')];

describe('RulesWizardComponent (rules of a node or a unit)', () => {
  let fixture: ComponentFixture<RulesWizardComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  function open(
    candidates: RuleCandidate[] = CANDIDATES,
    options: {
      kind?: RulesKind;
      subject?: string;
      selected?: string[];
      mode?: PrerequisiteMode;
      rule?: RuleGroup;
    } = {},
  ): RulesWizardComponent {
    fixture = TestBed.createComponent(RulesWizardComponent);
    fixture.componentRef.setInput('kind', options.kind ?? 'node');
    fixture.componentRef.setInput('subject', options.subject ?? 'Nodo d');
    fixture.componentRef.setInput('candidates', candidates);
    fixture.componentRef.setInput('selected', options.selected ?? []);
    fixture.componentRef.setInput('mode', options.mode ?? 'AND');
    fixture.componentRef.setInput('rule', options.rule);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return root().textContent ?? '';
  }

  function emitted(component: RulesWizardComponent): RulesChoice[] {
    const results: RulesChoice[] = [];
    component.completed.subscribe(result => results.push(result));
    return results;
  }

  it('opens straight on the node, without asking which one, and lists the candidates', () => {
    open();
    const labels = Array.from(root().querySelectorAll('generic-checkbox')).map(
      box => box.textContent ?? '',
    );

    expect(text()).toContain('Reglas de «Nodo d»');
    expect(text()).toContain('¿Qué nodos del curso tiene que completar antes?');
    expect(root().querySelector('generic-select')).toBeNull();
    expect(labels.length).toBe(3);
  });

  it('says there are no other nodes to require, without steps', () => {
    open([]);

    expect(text()).toContain('No hay otros nodos para exigir');
    expect(root().querySelector('generic-stepper')).toBeNull();
    expect(root().querySelector('generic-checkbox')).toBeNull();
  });

  it('speaks of units for a unit rule', () => {
    open([candidate('u1', { name: 'Unidad 1' })], { kind: 'unit', subject: 'Unidad 2' });

    expect(text()).toContain('Reglas de la unidad «Unidad 2»');
    expect(text()).toContain('¿Qué unidades tiene que completar antes?');
    expect(text()).toContain('Unidad abierta desde el inicio');
  });

  it('says the first unit is open from the start', () => {
    open([], { kind: 'unit', subject: 'Unidad 1' });

    expect(text()).toContain('Es la primera unidad');
  });

  it('starts from the saved rule', () => {
    const component = open(CANDIDATES, { selected: ['a', 'c'], mode: 'OR' });

    expect(component.selectedIds()).toEqual(['a', 'c']);
    expect(component.chosenMode()).toBe('OR');
  });

  it('keeps a candidate that would close a cycle disabled', () => {
    open([candidate('a', { blocked: true }), candidate('b')]);
    const boxes = Array.from(root().querySelectorAll<HTMLInputElement>('generic-checkbox input'));

    expect(boxes[0]?.disabled).toBe(true);
    expect(boxes[1]?.disabled).toBe(false);
  });

  it('lets the teacher untick a saved prerequisite that no longer comes before the node', () => {
    const component = open([candidate('a', { misplaced: true }), candidate('b')], {
      selected: ['a'],
    });
    const box = root().querySelector<HTMLInputElement>('generic-checkbox input');

    expect(box?.disabled).toBe(false);
    expect(text()).toContain('Ya no va antes de este nodo');
    component.toggle('a', false);
    expect(component.isSelected('a')).toBe(false);
  });

  it('goes through prerequisites, mode and review when two or more are ticked', () => {
    const component = open();
    const radio = (): Element | null => root().querySelector('generic-radio-group');

    expect(component.activeStep()).toBe('prerequisites');
    expect(text()).toContain('1. Prerrequisitos');
    expect(radio()).toBeNull();

    component.toggle('a', true);
    component.toggle('c', true);
    component.next();
    fixture.detectChanges();
    expect(component.activeStep()).toBe('mode');
    expect(radio()).not.toBeNull();
    expect(text()).toContain('Todos los marcados');
    expect(text()).toContain('Cualquiera de los marcados');

    component.next();
    fixture.detectChanges();
    expect(component.activeStep()).toBe('review');
    expect(text()).toContain('Revisá antes de guardar');
    expect(text()).toContain('Requiere: Nodo a, Nodo c (todos)');
  });

  it('skips the mode step with fewer than two prerequisites, both ways', () => {
    const component = open();

    component.toggle('a', true);
    fixture.detectChanges();
    expect(text()).toContain('2. Modo (no aplica)');

    component.next();
    expect(component.activeStep()).toBe('review');
    component.onStepClick(1);
    expect(component.activeStep()).toBe('review');
    component.back();
    expect(component.activeStep()).toBe('prerequisites');
  });

  it('saves the prerequisites in the order of the candidates with the chosen mode', () => {
    const component = open();
    const results = emitted(component);

    component.toggle('c', true);
    component.toggle('a', true);
    component.modeValue = 'OR';
    component.save();

    expect(results).toEqual([{ mode: 'OR', prerequisiteIds: ['a', 'c'] }]);
  });

  it('saves «todos» when there is a single prerequisite, whatever was chosen before', () => {
    const component = open();
    const results = emitted(component);

    component.toggle('a', true);
    component.toggle('c', true);
    component.modeValue = 'OR';
    component.toggle('c', false);
    component.save();

    expect(results[0]).toEqual({ mode: 'AND', prerequisiteIds: ['a'] });
  });

  it('summarizes the rule in words as it is being chosen', () => {
    const component = open();

    expect(text()).toContain('Abierto al entrar a la unidad');
    component.toggle('a', true);
    fixture.detectChanges();
    expect(text()).toContain('Requiere: Nodo a');
  });

  describe('rule of a unit with a minimum XP (HU-58)', () => {
    /** The four units before the fifth, as the teachers' example needs them. */
    const UNITS = ['u1', 'u2', 'u3', 'u4'].map(id => candidate(id, { name: `Unidad ${id[1]}` }));

    function openUnit(options: Parameters<typeof open>[1] = {}): RulesWizardComponent {
      return open(UNITS, { kind: 'unit', subject: 'Unidad 5', ...options });
    }

    function xpInput(): HTMLInputElement | null {
      return root().querySelector<HTMLInputElement>('.xp-field input');
    }

    function typeXp(value: string): void {
      const input = xpInput()!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    function press(label: string): HTMLButtonElement {
      const found = Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find(item =>
        (item.textContent ?? '').includes(label),
      );
      if (!found) throw new Error(`No button "${label}"`);
      found.click();
      fixture.detectChanges();
      return found;
    }

    it('asks for the minimum XP in a unit rule, labelled and optional, and not in a node rule', () => {
      openUnit();
      const input = xpInput();

      expect(text()).toContain('XP mínimo (opcional)');
      expect(input?.getAttribute('inputmode')).toBe('numeric');
      expect(input?.getAttribute('aria-describedby')).not.toBeNull();
      expect(text()).toContain('Dejalo vacío si no pedís un mínimo');

      open();
      expect(xpInput()).toBeNull();
      expect(text()).not.toContain('XP mínimo');
    });

    it('arms unit 4: it needs unit 2 and at least 500 XP', () => {
      const component = openUnit({ subject: 'Unidad 4' });
      const results = emitted(component);

      component.toggle('u2', true);
      typeXp('500');
      expect(text()).toContain('Se abre al completar: Unidad 2 · XP mínimo: 500');
      component.save();

      expect(results).toEqual([
        {
          mode: 'AND',
          prerequisiteIds: ['u2'],
          rule: { op: 'AND', operands: [{ elementId: 'u2' }], minXp: 500 },
        },
      ]);
    });

    it('arms unit 3 with 1 and 2 in AND and keeps the flat shape without XP', () => {
      const component = openUnit({ subject: 'Unidad 3' });
      const results = emitted(component);

      component.toggle('u1', true);
      component.toggle('u2', true);
      component.save();

      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: ['u1', 'u2'] }]);
    });

    it('reads a blank minimum as none, and a 0 as a minimum that is still sent', () => {
      const component = openUnit();
      const results = emitted(component);
      component.toggle('u1', true);

      typeXp('   ');
      component.save();
      typeXp('0');
      component.save();

      expect(results[0]).toEqual({ mode: 'AND', prerequisiteIds: ['u1'] });
      expect(results[1].rule?.minXp).toBe(0);
      expect(text()).toContain('XP mínimo: 0');
    });

    it('does not go on with a negative, decimal or non-numeric minimum, and says why', async () => {
      for (const typed of ['-5', '2.5', '2,5', 'mucho']) {
        const component = openUnit();
        const results = emitted(component);
        component.toggle('u1', true);

        typeXp(typed);
        component.next();
        component.save();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.activeStep()).toBe('prerequisites');
        expect(results).toEqual([]);
        expect(text()).toContain('Escribí un número entero de 0 o más');
        expect(document.activeElement).toBe(xpInput());
      }
    });

    it('lets the teacher fix the minimum and carry on', () => {
      const component = openUnit();
      const results = emitted(component);
      component.toggle('u1', true);
      typeXp('-1');
      component.next();

      typeXp('150');
      expect(text()).not.toContain('Escribí un número entero');
      component.next();
      component.save();

      expect(component.activeStep()).toBe('review');
      expect(results[0].rule?.minXp).toBe(150);
    });

    it('also sends a rule that only asks for XP, with no unit chosen, and skips the mode step', () => {
      const component = openUnit();
      const results = emitted(component);

      typeXp('300');
      fixture.detectChanges();
      expect(text()).toContain('2. Modo (no aplica)');
      expect(text()).toContain('Se abre con 300 XP como mínimo');
      component.save();

      expect(results).toEqual([
        {
          mode: 'AND',
          prerequisiteIds: [],
          rule: { op: 'AND', operands: [], minXp: 300 },
        },
      ]);
    });

    it('lets the first unit ask for XP although there is no unit before it', () => {
      const component = open([], { kind: 'unit', subject: 'Unidad 1' });
      const results = emitted(component);

      expect(text()).toContain('Es la primera unidad');
      expect(root().querySelector('generic-checkbox')).toBeNull();
      expect(root().querySelector('generic-stepper')).not.toBeNull();
      typeXp('100');
      component.save();

      expect(results[0].rule).toEqual({ op: 'AND', operands: [], minXp: 100 });
    });

    it('chooses all the previous units with one button, whatever mode was chosen', () => {
      const component = openUnit();
      const results = emitted(component);
      component.toggle('u1', true);
      component.toggle('u2', true);
      component.modeValue = 'OR';

      const shortcut = press('Elegir todas las anteriores');

      expect(shortcut.tagName).toBe('BUTTON');
      expect(component.selectedIds()).toEqual(['u1', 'u2', 'u3', 'u4']);
      expect(component.chosenMode()).toBe('AND');
      expect(
        root().querySelectorAll<HTMLInputElement>('input[type="checkbox"]:checked').length,
      ).toBe(4);
      expect(text()).toContain(
        'Se abre al completar: Unidad 1, Unidad 2, Unidad 3, Unidad 4 (todas)',
      );
      component.save();

      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: ['u1', 'u2', 'u3', 'u4'] }]);
    });

    it('announces the shortcut and leaves the focus where it was', () => {
      const component = openUnit();
      const shortcut = root().querySelector<HTMLButtonElement>('.shortcut button')!;
      shortcut.focus();

      shortcut.click();
      fixture.detectChanges();

      const live = Array.from(root().querySelectorAll('[aria-live="polite"]')).map(
        item => item.textContent ?? '',
      );
      expect(live.some(item => item.includes('Se marcaron las 4 unidades anteriores'))).toBe(true);
      expect(document.activeElement).toBe(shortcut);
      expect(component.minXp()).toBeUndefined();
    });

    it('keeps the XP typed when the shortcut is used, and can combine both', () => {
      const component = openUnit();
      const results = emitted(component);

      typeXp('500');
      press('Elegir todas las anteriores');
      component.save();

      expect(results[0].rule).toEqual({
        op: 'AND',
        operands: ['u1', 'u2', 'u3', 'u4'].map(elementId => ({ elementId })),
        minXp: 500,
      });
    });

    it('leaves out of the shortcut a saved unit that no longer comes before, and a blocked one', () => {
      const component = open(
        [
          ...UNITS,
          candidate('u6', { name: 'Unidad 6', misplaced: true }),
          candidate('u0', { blocked: true }),
        ],
        { kind: 'unit', subject: 'Unidad 5' },
      );

      press('Elegir todas las anteriores');

      expect(component.selectedIds()).toEqual(['u1', 'u2', 'u3', 'u4']);
    });

    it('does not offer the shortcut for a node rule', () => {
      open();

      expect(root().querySelector('.shortcut')).toBeNull();
    });

    it('starts from the saved rule with its XP, and shows it in the review', () => {
      const component = openUnit({
        rule: { op: 'OR', operands: [{ elementId: 'u2' }, { elementId: 'u3' }], minXp: 500 },
      });

      expect(component.selectedIds()).toEqual(['u2', 'u3']);
      expect(component.chosenMode()).toBe('OR');
      expect(xpInput()?.value).toBe('500');
      component.next();
      component.next();
      fixture.detectChanges();
      expect(component.activeStep()).toBe('review');
      expect(text()).toContain(
        'Se abre al completar: Unidad 2, Unidad 3 (cualquiera) · XP mínimo: 500',
      );
    });

    it('takes the rule off: no unit and no minimum saves the flat, empty rule', () => {
      const component = openUnit({
        rule: { op: 'AND', operands: [{ elementId: 'u2' }], minXp: 500 },
      });
      const results = emitted(component);

      component.toggle('u2', false);
      typeXp('');
      component.save();

      expect(text()).toContain('Unidad abierta desde el inicio');
      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: [] }]);
    });

    it('takes only the XP off and keeps the units, in the flat shape', () => {
      const component = openUnit({
        selected: ['u2'],
        rule: { op: 'AND', operands: [{ elementId: 'u2' }], minXp: 500 },
      });
      const results = emitted(component);

      typeXp('');
      component.save();

      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: ['u2'] }]);
    });

    it('shows a saved unit rule with groups but never rewrites it', () => {
      const component = openUnit({
        rule: {
          op: 'AND',
          operands: [
            { elementId: 'u1' },
            { op: 'OR', operands: [{ elementId: 'u2' }, { elementId: 'u3' }] },
          ],
        },
      });
      const results = emitted(component);

      expect(text()).toContain('Esta regla incluye grupos o nodos');
      expect(text()).toContain('Unidad 1 y (Unidad 2 o Unidad 3)');
      expect(xpInput()).toBeNull();
      component.save();
      expect(results).toEqual([]);
    });

    it('shows typed node leaves but never rewrites the saved unit rule', () => {
      const component = openUnit({
        rule: { op: 'AND', operands: [{ elementId: 'u1', elementType: 'NODE' }] },
      });
      const results = emitted(component);

      expect(text()).toContain('Esta regla incluye grupos o nodos');
      expect(text()).toContain('Unidad 1');
      expect(xpInput()).toBeNull();
      component.save();
      expect(results).toEqual([]);
    });

    it('arms unit 4 with the page only: tick, type the XP, go through the steps and save', () => {
      const component = openUnit({ subject: 'Unidad 4' });
      const results = emitted(component);

      root().querySelectorAll<HTMLInputElement>('input[type="checkbox"]')[1].click();
      typeXp('500');
      press('Siguiente');
      expect(component.activeStep()).toBe('review');
      expect(text()).toContain('Se abre al completar: Unidad 2 · XP mínimo: 500');
      press('Guardar reglas');

      expect(results[0].rule).toEqual({ op: 'AND', operands: [{ elementId: 'u2' }], minXp: 500 });
    });

    it('marks the field as invalid and tells why in a linked text', () => {
      openUnit();

      typeXp('2.5');

      expect(xpInput()?.getAttribute('aria-invalid')).toBe('true');
      const described = xpInput()?.getAttribute('aria-describedby') ?? '';
      const messages = described
        .split(' ')
        .map(id => root().querySelector(`#${id}`)?.textContent ?? '');
      expect(messages.some(message => message.includes('Escribí un número entero'))).toBe(true);
      typeXp('25');
      expect(xpInput()?.getAttribute('aria-invalid')).not.toBe('true');
    });

    it('combines OR with the XP: any of the units and the minimum', () => {
      const component = openUnit();
      const results = emitted(component);

      component.toggle('u1', true);
      component.toggle('u3', true);
      component.modeValue = 'OR';
      typeXp('100');
      component.save();

      expect(results[0]).toEqual({
        mode: 'OR',
        prerequisiteIds: ['u1', 'u3'],
        rule: {
          op: 'OR',
          operands: [{ elementId: 'u1' }, { elementId: 'u3' }],
          minXp: 100,
        },
      });
    });

    it('says in unit words that a saved later unit no longer comes before', () => {
      const later = open([...UNITS, candidate('u6', { name: 'Unidad 6', misplaced: true })], {
        kind: 'unit',
        subject: 'Unidad 5',
        selected: ['u6'],
      });

      expect(later.isSelected('u6')).toBe(true);
      expect(text()).toContain('Ya no va antes de esta unidad');
      expect(text()).not.toContain('Ya no va antes de este nodo');
    });

    it('shows a saved unit rule with groups and XP faithfully, in unit words, and never rewrites it', () => {
      const component = openUnit({
        rule: {
          op: 'AND',
          operands: [
            { elementId: 'u1' },
            { op: 'OR', operands: [{ elementId: 'u2' }, { elementId: 'u3' }], minXp: 100 },
          ],
          minXp: 500,
        },
      });
      const results = emitted(component);

      expect(text()).toContain(
        'Se abre al completar: Unidad 1 y (Unidad 2 o Unidad 3, al menos 100 XP), al menos 500 XP',
      );
      expect(text()).not.toContain('Requiere:');
      component.save();
      expect(results).toEqual([]);
    });

    it('shows a node rule that asks for XP, says the node editor does not change it and keeps it', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'a' }, { elementId: 'b' }],
        minXp: 200,
      };
      const component = open(CANDIDATES, { selected: ['a', 'b'], rule });
      const results = emitted(component);

      expect(text()).toContain('Esta regla pide XP mínimo');
      expect(text()).toContain('Requiere: Nodo a y Nodo b, al menos 200 XP');
      expect(root().querySelector('generic-checkbox')).toBeNull();
      component.save();
      expect(results).toEqual([]);
    });

    it('announces a single previous unit in the singular', () => {
      const component = open([candidate('u1', { name: 'Unidad 1' })], {
        kind: 'unit',
        subject: 'Unidad 2',
      });

      press('Elegir todas las anteriores');

      const live = Array.from(root().querySelectorAll('[aria-live="polite"]')).map(
        item => item.textContent ?? '',
      );
      expect(live.some(item => item.includes('Se marcó la unidad anterior'))).toBe(true);
      expect(live.some(item => item.includes('1 unidades'))).toBe(false);
      expect(component.selectedIds()).toEqual(['u1']);
    });

    it('hides the shortcut when no unit before can be picked', () => {
      open([candidate('u6', { name: 'Unidad 6', misplaced: true })], {
        kind: 'unit',
        subject: 'Unidad 5',
        selected: ['u6'],
      });

      expect(root().querySelector('.shortcut')).toBeNull();
    });

    it('does not take XP into a node rule even if it is set', () => {
      const component = open();
      const results = emitted(component);

      component.toggle('a', true);
      component.setXp('500');
      component.save();

      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: ['a'] }]);
    });
  });

  describe('groups of the rule (HU-59, A y (B o C))', () => {
    /** Native button of the wizard by its visible text. */
    function button(label: string): HTMLButtonElement {
      const found = Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find(item =>
        (item.textContent ?? '').includes(label),
      );
      if (!found) throw new Error(`No button "${label}"`);
      return found;
    }

    function click(label: string): void {
      button(label).click();
      fixture.detectChanges();
    }

    /** Builds A y (B o C) the way the teacher does: tick A, add a group, tick B and C in it. */
    function buildCombined(component: RulesWizardComponent): void {
      component.toggle('a', true);
      component.addGroup();
      component.toggleInGroup(1, 'b', true);
      component.toggleInGroup(1, 'c', true);
      component.setGroupMode(1, 'OR');
      fixture.detectChanges();
    }

    it('builds A y (B o C) without typing anything and saves it as a tree', () => {
      const component = open();
      const results = emitted(component);

      buildCombined(component);
      expect(text()).toContain('Requiere: Nodo a y (Nodo b o Nodo c)');
      component.next();
      fixture.detectChanges();
      expect(component.activeStep()).toBe('mode');
      component.next();
      fixture.detectChanges();
      expect(component.activeStep()).toBe('review');
      expect(text()).toContain('Requiere: Nodo a y (Nodo b o Nodo c)');
      component.save();

      expect(results).toEqual([
        {
          mode: 'AND',
          prerequisiteIds: ['a', 'b', 'c'],
          rule: {
            op: 'AND',
            operands: [
              { elementId: 'a' },
              { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
            ],
          },
        },
      ]);
    });

    it('works with the buttons and checkboxes of the page, one tab stop each', () => {
      const component = open();

      click('Agregar grupo');
      const group = root().querySelector('section.group');
      const title = group?.querySelector('h4');
      const boxes = group?.querySelectorAll<HTMLInputElement>('input[type="checkbox"]');

      expect(component.groupDrafts().length).toBe(1);
      // Named by its title, with its own labelled set of checkboxes.
      expect(group?.getAttribute('aria-labelledby')).toBe(title?.id);
      expect(title?.textContent).toContain('el equipo del módulo');
      expect(group?.querySelector('legend')?.textContent).toContain('Nodos del grupo 1');
      expect(boxes?.length).toBe(3);
      // Nothing is a div with a click handler: the two group actions are native buttons.
      expect(button('Agregar grupo').tagName).toBe('BUTTON');
      expect(button('Quitar grupo 1').tagName).toBe('BUTTON');
      // The title is only a focus target, never a tab stop.
      expect(title?.getAttribute('tabindex')).toBe('-1');
      boxes?.[1].click();
      fixture.detectChanges();
      expect(component.groupDrafts()[0].ids).toEqual(['b']);
    });

    it('moves the focus to the new group and announces it', async () => {
      const component = open();

      click('Agregar grupo');
      await fixture.whenStable();

      expect(document.activeElement?.id).toBe('rule-group-title-1');
      expect(text()).toContain('el equipo del módulo agregado. Marcá sus nodos.');
      expect(component.groupDrafts().length).toBe(1);
    });

    it('removes a group, announces it and gives the focus back to «Agregar grupo»', async () => {
      const component = open();
      buildCombined(component);

      click('Quitar grupo 1');
      await fixture.whenStable();

      expect(component.groupDrafts()).toEqual([]);
      expect(root().querySelector('section.group')).toBeNull();
      expect(text()).toContain('el equipo del módulo quitado.');
      expect(text()).toContain('Requiere: Nodo a');
      expect(document.activeElement).toBe(button('Agregar grupo'));
    });

    it('numbers the groups again after removing the first one', () => {
      const component = open();
      component.addGroup();
      component.addGroup();
      fixture.detectChanges();

      component.removeGroup(1);
      fixture.detectChanges();

      expect(component.groupDrafts().map(group => group.id)).toEqual([2]);
      expect(root().querySelector('section.group h4')?.textContent).toContain('el equipo del módulo');
    });

    it('asks «todos / cualquiera» for the rule and for each group with two or more nodes', () => {
      const component = open();
      buildCombined(component);
      component.next();
      fixture.detectChanges();

      const radios = Array.from(root().querySelectorAll('generic-radio-group'));

      expect(radios.length).toBe(2);
      expect(text()).toContain('¿Cómo se combinan los nodos marcados y los grupos?');
      expect(text()).toContain('¿Cómo se combinan los nodos del grupo 1?');
      component.setGroupMode(1, 'AND');
      component.modeValue = 'OR';
      fixture.detectChanges();
      expect(text()).toContain('Requiere: Nodo a o (Nodo b y Nodo c)');
    });

    it('does not ask «todos / cualquiera» of a group with a single node', () => {
      const component = open();
      component.toggle('a', true);
      component.addGroup();
      component.toggleInGroup(1, 'b', true);
      component.next();
      fixture.detectChanges();

      expect(component.activeStep()).toBe('mode');
      expect(root().querySelectorAll('generic-radio-group').length).toBe(1);
    });

    it('does not go on with an empty group: says which one and focuses it', async () => {
      const component = open();
      const results = emitted(component);
      component.toggle('a', true);
      component.addGroup();
      component.addGroup();
      component.toggleInGroup(2, 'b', true);
      fixture.detectChanges();

      click('Siguiente');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(component.activeStep()).toBe('prerequisites');
      expect(text()).toContain('El grupo 1 está vacío: marcá al menos un nodo o quitalo.');
      expect(text()).not.toContain('El grupo 2 está vacío');
      expect(document.activeElement?.id).toBe('rule-group-title-1');
      component.onStepClick(2);
      component.save();
      expect(component.activeStep()).toBe('prerequisites');
      expect(results).toEqual([]);
    });

    it('lets the teacher fix it by ticking a node or removing the group', () => {
      const component = open();
      const results = emitted(component);
      component.toggle('a', true);
      component.addGroup();
      component.next();
      fixture.detectChanges();
      expect(text()).toContain('El grupo 1 está vacío');

      component.removeGroup(1);
      fixture.detectChanges();
      expect(text()).not.toContain('El grupo 1 está vacío');
      component.save();

      expect(results).toEqual([{ mode: 'AND', prerequisiteIds: ['a'] }]);
    });

    it('saves a rule without groups in the flat shape, as always', () => {
      const component = open();
      const results = emitted(component);

      component.toggle('a', true);
      component.toggle('b', true);
      component.modeValue = 'OR';
      component.save();

      expect(results).toEqual([{ mode: 'OR', prerequisiteIds: ['a', 'b'] }]);
    });

    it('starts from a saved rule with groups', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: 'a' },
          { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
        ],
      };
      const component = open(CANDIDATES, { rule, selected: ['a', 'b', 'c'], mode: 'AND' });

      expect(component.selectedIds()).toEqual(['a']);
      expect(component.groupDrafts()).toEqual([{ id: 1, op: 'OR', ids: ['b', 'c'] }]);
      expect(text()).toContain('el equipo del módulo');
      expect(text()).toContain('Requiere: Nodo a y (Nodo b o Nodo c)');
      const results = emitted(component);
      component.save();
      expect(results[0].rule).toEqual(rule);
    });

    it('shows a saved rule with more levels but never rewrites it', () => {
      const deep: RuleGroup = {
        op: 'AND',
        operands: [
          {
            op: 'OR',
            operands: [{ elementId: 'a' }, { op: 'AND', operands: [{ elementId: 'b' }] }],
          },
        ],
      };
      const component = open(CANDIDATES, { rule: deep });
      const results = emitted(component);

      expect(text()).toContain('Esta regla tiene más niveles de grupos');
      expect(root().querySelector('generic-stepper')).toBeNull();
      expect(root().querySelector('generic-checkbox')).toBeNull();
      component.save();
      expect(results).toEqual([]);
    });

    it('keeps the course order inside the root and inside the groups', () => {
      const component = open();
      const results = emitted(component);

      component.toggle('c', true);
      component.toggle('a', true);
      component.addGroup();
      component.toggleInGroup(1, 'c', true);
      component.toggleInGroup(1, 'b', true);
      component.save();

      expect(results[0].rule?.operands).toEqual([
        { elementId: 'a' },
        { elementId: 'c' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ]);
    });

    it('offers no groups for a unit rule, nor with fewer than two candidates', () => {
      open(CANDIDATES, { kind: 'unit', subject: 'Unidad 3' });
      expect(text()).not.toContain('Agregar grupo');

      open([candidate('a')]);
      expect(text()).not.toContain('Agregar grupo');
    });
  });
});

describe('describeRule', () => {
  it('reads a node rule: open, one requirement, all of several or any of several', () => {
    expect(describeRule([], 'AND').key).toBe('rulesWizard.node.open');
    expect(describeRule(['A'], 'OR')).toEqual({
      key: 'rulesWizard.node.requiresOne',
      params: { name: 'A' },
    });
    expect(describeRule(['A', 'B'], 'AND')).toEqual({
      key: 'rulesWizard.node.requiresAll',
      params: { names: 'A, B' },
    });
    expect(describeRule(['A', 'B'], 'OR').key).toBe('rulesWizard.node.requiresAny');
  });

  it('reads a unit rule with its own texts', () => {
    expect(describeRule([], 'AND', 'unit').key).toBe('rulesWizard.unit.open');
    expect(describeRule(['Unidad 1'], 'AND', 'unit').key).toBe('rulesWizard.unit.requiresOne');
  });
});

describe('describeUnitRule', () => {
  const translate = (key: string, params: Record<string, string | number> = {}): string =>
    `${key}:${JSON.stringify(params)}`;

  it('reads the units alone when there is no minimum XP', () => {
    expect(describeUnitRule(['U1', 'U2'], 'OR', undefined, translate)).toBe(
      'rulesWizard.unit.requiresAny:{"names":"U1, U2"}',
    );
    expect(describeUnitRule([], 'AND', undefined, translate)).toBe('rulesWizard.unit.open:{}');
  });

  it('adds the minimum XP to the units, a zero one too', () => {
    expect(describeUnitRule(['U2'], 'AND', 500, translate)).toBe(
      'rulesWizard.unit.withXp:{"rule":"rulesWizard.unit.requiresOne:{\\"name\\":\\"U2\\"}","xp":500}',
    );
    expect(describeUnitRule(['U2'], 'AND', 0, translate)).toContain('"xp":0');
  });

  it('reads a rule that only asks for XP on its own', () => {
    expect(describeUnitRule([], 'AND', 300, translate)).toBe('rulesWizard.unit.onlyXp:{"xp":300}');
  });
});
