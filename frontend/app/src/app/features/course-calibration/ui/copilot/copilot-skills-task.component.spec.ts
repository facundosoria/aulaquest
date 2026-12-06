import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CopilotItemEvent, CopilotSkillsView } from './copilot-items.models';
import { CopilotSkillsTaskComponent } from './copilot-skills-task.component';

const BASE: CopilotSkillsView = {
  kind: 'skills',
  decision: 'USE',
  challenge: false,
  selected: [],
  inlineChars: 0,
  catalog: [
    { key: 'rigor', name: 'Rigor', description: 'Exige evidencia' },
    { key: 'tono', name: 'Tono', description: 'Cuida el tono' },
  ],
  catalogState: 'ready',
  inherited: [{ key: 'rigor', name: 'Rigor', description: 'Exige evidencia' }],
  inheritedState: 'ready',
  addProblem: null,
  looseProblem: null,
  busy: false,
};

const CHOSEN: CopilotSkillsView = {
  ...BASE,
  selected: [
    { kind: 'catalog', id: 'rigor', name: 'Rigor', key: 'rigor', chars: 0, problem: null },
    {
      kind: 'inline',
      id: 'Mía',
      name: 'Mía',
      key: null,
      chars: 300,
      problem: 'SKILL_CONTENT_REJECTED',
    },
  ],
  inlineChars: 300,
};

function root(fixture: ComponentFixture<unknown>): HTMLElement {
  return fixture.nativeElement as HTMLElement;
}

const textOf = (element: Element | null | undefined): string =>
  (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

function buttonByKey(fixture: ComponentFixture<unknown>, key: string): HTMLButtonElement | null {
  const buttons = fixture.debugElement
    .queryAll(By.css('button'))
    .map(item => item.nativeElement as HTMLButtonElement);
  return buttons.find(button => textOf(button).includes(key)) ?? null;
}

describe('CopilotSkillsTaskComponent', () => {
  let emitted: CopilotItemEvent[];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    emitted = [];
  });

  function setUp(view: CopilotSkillsView): ComponentFixture<CopilotSkillsTaskComponent> {
    const fixture = TestBed.createComponent(CopilotSkillsTaskComponent);
    fixture.componentRef.setInput('view', view);
    fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
    fixture.detectChanges();
    return fixture;
  }

  describe('chosen skills', () => {
    it('lists each one: the catalog one by key, the inline one with its size, with its reason', () => {
      const fixture = setUp(CHOSEN);
      const rows = [...root(fixture).querySelectorAll('.items:not(.catalog) .item')];
      expect(rows).toHaveLength(2);
      expect(textOf(rows[0])).toContain('Rigor');
      // The key of the catalog is an identifier: the teacher reads only the name.
      expect(textOf(rows[0])).not.toContain('rigor');
      expect(textOf(rows[1])).toContain('calibrationCopilot.edit.skillsInline');
      expect(textOf(rows[1])).toContain('calibrationCopilot.edit.skillsChars');
      expect(rows[0]?.querySelector('[role="alert"]')).toBeNull();
      expect(textOf(rows[1]?.querySelector('[role="alert"]'))).toContain(
        'calibrationCopilot.edit.skillsProblem.SKILL_CONTENT_REJECTED',
      );
    });

    it('removes a catalog skill by key and an inline one by name', () => {
      const fixture = setUp(CHOSEN);
      const buttons = fixture.debugElement
        .queryAll(By.css('.items:not(.catalog) button'))
        .map(item => item.nativeElement as HTMLButtonElement);
      buttons[0]?.click();
      buttons[1]?.click();
      expect(emitted).toEqual([
        { type: 'skillRemove', key: 'rigor', name: null },
        { type: 'skillRemove', key: null, name: 'Mía' },
      ]);
    });

    it('says there are none yet, or that "none" was chosen', () => {
      expect(textOf(root(setUp(BASE)))).toContain('calibrationCopilot.edit.skillsNoneYet');
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
      const none = setUp({ ...BASE, decision: 'SKIP' });
      expect(textOf(root(none))).toContain('calibrationCopilot.edit.skillsNoneChosen');
      expect(buttonByKey(none, 'calibrationCopilot.edit.skillsSkip')).toBeNull();
    });

    it('waits while an edit is saving', () => {
      const fixture = setUp({ ...CHOSEN, busy: true });
      const buttons = fixture.debugElement
        .queryAll(By.css('button'))
        .map(item => item.nativeElement as HTMLButtonElement);
      expect(buttons.every(button => button.disabled)).toBe(true);
    });
  });

  describe('catalog', () => {
    it('ticks what is chosen and picks or removes by key', () => {
      const fixture = setUp(CHOSEN);
      const component = fixture.componentInstance;
      expect(component.isPicked('rigor')).toBe(true);
      expect(component.isPicked('tono')).toBe(false);
      expect(root(fixture).querySelectorAll('.catalog .item')).toHaveLength(2);
      component.toggle('tono', true);
      component.toggle('rigor', false);
      expect(emitted).toEqual([
        { type: 'skillSelect', key: 'tono' },
        { type: 'skillRemove', key: 'rigor', name: null },
      ]);
    });

    it('says when it is empty, loading or failed, and retries the read', () => {
      const empty = setUp({ ...BASE, catalog: [] });
      expect(textOf(root(empty))).toContain('calibrationCopilot.edit.skillsCatalogEmpty');
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
      const failed = setUp({ ...BASE, catalogState: 'error' });
      expect(textOf(root(failed))).toContain('calibrationCopilot.edit.skillsCatalogError');
      buttonByKey(failed, 'calibrationCopilot.edit.skillsRetry')?.click();
      expect(emitted).toEqual([{ type: 'skillsReload' }]);
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
      const loading = setUp({ ...BASE, catalogState: 'loading' });
      expect(root(loading).querySelector('.catalog')).toBeNull();
      expect(root(loading).querySelector('generic-skeleton')).toBeTruthy();
    });

    it('marks the rejection of the skill being added', () => {
      const fixture = setUp({ ...BASE, addProblem: 'SKILL_KEY_UNAVAILABLE' });
      expect(textOf(root(fixture))).toContain(
        'calibrationCopilot.edit.skillsProblem.SKILL_KEY_UNAVAILABLE',
      );
    });
  });

  describe('own skill', () => {
    it('sends the name and the Markdown, trimmed, and keeps the text until the draft has it', () => {
      const fixture = setUp(BASE);
      const component = fixture.componentInstance;
      component.setName('  Mía ');
      component.setMarkdown('# Pauta\n');
      component.attach();
      expect(emitted).toEqual([{ type: 'skillAttach', name: 'Mía', markdown: '# Pauta' }]);
      expect(component.inlineName()).toBe('  Mía ');

      fixture.componentRef.setInput('view', {
        ...BASE,
        selected: [{ kind: 'inline', id: 'Mía', name: 'Mía', key: null, chars: 7, problem: null }],
        inlineChars: 7,
      });
      fixture.detectChanges();
      expect(component.inlineName()).toBe('');
      expect(component.inlineMarkdown()).toBe('');
    });

    it('keeps what was typed after sending when the draft confirms the skill', () => {
      const fixture = setUp(BASE);
      const component = fixture.componentInstance;
      component.setName('Mía');
      component.setMarkdown('# Pauta');
      component.attach();
      component.setName('Otra');
      component.setMarkdown('# Otra pauta');

      fixture.componentRef.setInput('view', {
        ...BASE,
        selected: [{ kind: 'inline', id: 'Mía', name: 'Mía', key: null, chars: 7, problem: null }],
        inlineChars: 7,
      });
      fixture.detectChanges();
      expect(component.inlineName()).toBe('Otra');
      expect(component.inlineMarkdown()).toBe('# Otra pauta');
    });

    it('does not send an empty name, an empty text or a text over 4000 characters', () => {
      const fixture = setUp(BASE);
      const component = fixture.componentInstance;
      component.attach();
      expect(component.inlineError()).toBe('calibrationCopilot.edit.skillsEmptyName');
      component.setName('Mía');
      component.attach();
      expect(component.inlineError()).toBe('calibrationCopilot.edit.skillsEmptyText');
      component.setMarkdown('a'.repeat(4001));
      component.attach();
      expect(component.inlineError()).toBe('calibrationCopilot.edit.skillsTextTooLong');
      component.setName('n'.repeat(121));
      component.setMarkdown('ok');
      component.attach();
      expect(component.inlineError()).toBe('calibrationCopilot.edit.skillsNameTooLong');
      expect(emitted).toEqual([]);
    });

    it('counts the characters against 4000 and warns when the sum passes 12000', () => {
      const fixture = setUp({ ...CHOSEN, inlineChars: 11_900 });
      const component = fixture.componentInstance;
      component.setName('Otra');
      component.setMarkdown('a'.repeat(200));
      fixture.detectChanges();
      expect(component.markdownChars()).toBe(200);
      expect(component.overTotal()).toBe(true);
      expect(textOf(root(fixture))).toContain('calibrationCopilot.edit.skillsTotalTooLong');
      component.attach();
      expect(component.inlineError()).toBe('calibrationCopilot.edit.skillsTotalTooLong');
      expect(emitted).toEqual([]);
    });
  });

  describe('challenge', () => {
    const INHERITING: CopilotSkillsView = { ...BASE, decision: 'INHERIT', challenge: true };

    it('shows the course skills read only, without the picker, until "Cambiar"', () => {
      const fixture = setUp(INHERITING);
      expect(textOf(root(fixture))).toContain('calibrationCopilot.edit.skillsInherited');
      expect(root(fixture).querySelectorAll('.items .item')).toHaveLength(1);
      expect(root(fixture).querySelector('.catalog')).toBeNull();

      buttonByKey(fixture, 'calibrationCopilot.edit.skillsChange')?.click();
      fixture.detectChanges();
      expect(root(fixture).querySelector('.catalog')).toBeTruthy();
      expect(emitted).toEqual([]);
    });

    it('says "none", and goes back to inheriting from the own skills', () => {
      const inheriting = setUp(INHERITING);
      buttonByKey(inheriting, 'calibrationCopilot.edit.skillsSkip')?.click();
      expect(emitted).toEqual([{ type: 'skillsNone' }]);

      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
      emitted = [];
      const own = setUp({ ...CHOSEN, challenge: true });
      buttonByKey(own, 'calibrationCopilot.edit.skillsInherit')?.click();
      expect(emitted).toEqual([{ type: 'skillsInherit' }]);
    });

    it('never offers to inherit in a course', () => {
      expect(buttonByKey(setUp(CHOSEN), 'calibrationCopilot.edit.skillsInherit')).toBeNull();
    });

    it('says when the course skills fail to load and when there are none', () => {
      const failed = setUp({ ...INHERITING, inheritedState: 'error' });
      expect(textOf(root(failed))).toContain('calibrationCopilot.edit.skillsInheritedError');
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
      const empty = setUp({ ...INHERITING, inherited: [] });
      expect(textOf(root(empty))).toContain('calibrationCopilot.edit.skillsInheritedEmpty');
    });
  });
});
