import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { COURSE_SEED_ID } from '../../data-access/mocks/seed';
import type { Section } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { provideRoadmapEditorTesting } from '../roadmap-editor.testing';
import { RoadmapUnitSettingsComponent } from './roadmap-unit-settings.component';

describe('RoadmapUnitSettingsComponent (biome and rule of a unit, in the section header)', () => {
  type Fixture = ComponentFixture<RoadmapUnitSettingsComponent>;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRoadmapEditorTesting()],
    });
    store().open(COURSE_SEED_ID);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  function store(): RoadmapStore {
    return TestBed.inject(RoadmapStore);
  }

  function mount(sectionTitle: string, canWrite = true, part: 'biome' | 'rule' = 'biome'): Fixture {
    const fixture = TestBed.createComponent(RoadmapUnitSettingsComponent);
    fixture.componentRef.setInput('sectionTitle', sectionTitle);
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.componentRef.setInput('part', part);
    fixture.detectChanges();
    return fixture;
  }

  function text(fixture: Fixture): string {
    return (fixture.nativeElement as HTMLElement).textContent?.trim() ?? '';
  }

  function firstUnit(): Section {
    const section = store().sections()[0];
    if (!section) throw new Error('the seed has no unit to test against');
    return section;
  }

  it('shows a compact biome picker named by its aria-label, without a visible label', () => {
    const el = mount(firstUnit().name).nativeElement as HTMLElement;

    expect(el.querySelector('[aria-label="Bioma de la unidad"]')).not.toBeNull();
    expect(el.textContent).not.toContain('Bioma de la unidad');
  });

  it('shows the unlock condition only for a unit that waits for another one', () => {
    const [first, second] = store().sections();
    if (!first || !second) throw new Error('the seed needs two units');
    first.prerequisiteSectionIds = [];
    first.rule = undefined;
    second.prerequisiteSectionIds = [first.id];

    expect(text(mount(first.name, true, 'rule'))).toBe('');
    expect(text(mount(second.name, true, 'rule'))).toContain(`Se abre al completar: ${first.name}`);
  });

  it('shows nothing to whoever cannot edit, or for a section that is not a unit', () => {
    expect((mount(firstUnit().name, false).nativeElement as HTMLElement).textContent?.trim()).toBe(
      '',
    );
    expect(
      (mount('Otra sección no sincronizada').nativeElement as HTMLElement).textContent?.trim(),
    ).toBe('');
  });

  it('changes only the biome of the unit, keeping the name and XP threshold of Courses', () => {
    const section = firstUnit();
    const component = mount(section.name).componentInstance;
    const save = vi.spyOn(store(), 'editSection');
    const other = section.biome === 'Snow' ? 'Desert' : 'Snow';

    expect(component.biomeOptions().map(o => o.value)).toContain('pirate');

    component.changeBiome(section.biome ?? 'Forest');
    expect(save).not.toHaveBeenCalled();

    component.changeBiome(other);
    expect(save).toHaveBeenCalledWith(section.id, {
      name: section.name,
      xpThreshold: section.xpThreshold,
      biome: other,
    });
    expect(store().sectionById(section.id)?.biome).toBe(other);
  });

  it('presents biomeOptions without emojis', () => {
    const options = mount(firstUnit().name).componentInstance.biomeOptions();

    expect(options.length).toBeGreaterThan(0);
    for (const opt of options) {
      expect(opt.label).not.toMatch(/[\uD800-\uDBFF][\uDC00-\uDFFF]/);
    }
  });
});
