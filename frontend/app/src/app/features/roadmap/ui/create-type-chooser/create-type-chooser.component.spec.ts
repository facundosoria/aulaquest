import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericOptionCards, GenericSelect } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import type { Section } from '../../data-access/roadmap/roadmap.models';
import { CreateTypeChooserComponent } from './create-type-chooser.component';

describe('CreateTypeChooserComponent', () => {
  async function create(
    sections: Section[] = [{ id: 'unit', name: 'Unit', xpThreshold: 0, order: 1, activities: [] }],
  ): Promise<ComponentFixture<CreateTypeChooserComponent>> {
    await TestBed.configureTestingModule({
      imports: [CreateTypeChooserComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CreateTypeChooserComponent);
    fixture.componentRef.setInput('sections', sections);
    fixture.detectChanges();
    return fixture;
  }

  it('offers the five creation options matching the simple view plus section', async () => {
    const fixture = await create();
    const cards = fixture.debugElement.query(By.directive(GenericOptionCards))
      .componentInstance as GenericOptionCards;
    expect(cards.options().map(option => option.value)).toEqual([
      'resource',
      'repository',
      'challenge',
      'subsection',
      'section',
    ]);
    expect(cards.options().map(option => option.title)).toEqual([
      'courses.contentActions.resource',
      'courses.contentActions.repository',
      'courses.contentActions.challenge',
      'courses.contentActions.subsection',
      'graphEditor.create.kind.section.title',
    ]);
  });

  it('emits the selected kind and destination', async () => {
    const fixture = await create();
    const chosen = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    const cards = fixture.debugElement.query(By.directive(GenericOptionCards));
    (cards.componentInstance as GenericOptionCards).value.set('challenge');
    fixture.detectChanges();
    const buttons = fixture.debugElement.queryAll(By.directive(GenericButton));
    buttons[1].triggerEventHandler('click', new MouseEvent('click'));
    expect(chosen).toHaveBeenCalledWith({ kind: 'challenge', sectionId: 'unit' });
  });

  it('does not allow creating a node without a section', async () => {
    const fixture = await create([]);
    const chosen = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    const buttons = fixture.debugElement.queryAll(By.directive(GenericButton));
    expect((buttons[1].componentInstance as GenericButton).disabled()).toBe(true);
    expect(chosen).not.toHaveBeenCalled();
  });

  it('allows section creation without a destination and cancellation emits nothing', async () => {
    const fixture = await create([]);
    const chosen = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    const cards = fixture.debugElement.query(By.directive(GenericOptionCards));
    (cards.componentInstance as GenericOptionCards).value.set('section');
    fixture.detectChanges();
    const buttons = fixture.debugElement.queryAll(By.directive(GenericButton));
    buttons[0].triggerEventHandler('click', new MouseEvent('click'));
    expect(cancelled).toHaveBeenCalledOnce();
    expect(chosen).not.toHaveBeenCalled();
    buttons[1].triggerEventHandler('click', new MouseEvent('click'));
    expect(chosen).toHaveBeenCalledWith({ kind: 'section', sectionId: '' });
  });
  it('preselects a nested destination and emits it for a subsection', async () => {
    const fixture = await create([
      {
        id: 'unit',
        name: 'Unit',
        xpThreshold: 0,
        order: 1,
        activities: [],
        subsections: [{ id: 'nested', name: 'Nested', xpThreshold: 0, order: 1, activities: [] }],
      },
    ]);
    fixture.componentRef.setInput('initialSectionId', 'nested');
    fixture.detectChanges();
    const chosen = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    const cards = fixture.debugElement.query(By.directive(GenericOptionCards))
      .componentInstance as GenericOptionCards;
    cards.value.set('subsection');
    fixture.detectChanges();
    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(select.value()).toBe('nested');
    expect(select.options()).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: 'nested' })]),
    );
    fixture.debugElement
      .queryAll(By.directive(GenericButton))[1]
      .triggerEventHandler('click', new MouseEvent('click'));
    expect(chosen).toHaveBeenCalledWith({ kind: 'subsection', sectionId: 'nested' });
  });

  it('omits section creation when it is not allowed', async () => {
    const fixture = await create();
    fixture.componentRef.setInput('allowSectionCreation', false);
    fixture.detectChanges();
    const cards = fixture.debugElement.query(By.directive(GenericOptionCards))
      .componentInstance as GenericOptionCards;
    expect(cards.options().map(option => option.value)).not.toContain('section');
  });
});
