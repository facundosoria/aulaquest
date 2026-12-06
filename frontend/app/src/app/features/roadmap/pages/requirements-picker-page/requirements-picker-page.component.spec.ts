import { signal } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { afterEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RequirementsPickerPageComponent } from './requirements-picker-page.component';

const node = (id: string, isMandatory = true): Activity => ({
  id,
  name: id,
  type: 'theory',
  isMandatory,
  positionX: 0,
  positionY: 0,
});

/**
 * Unit: a → b → c (b requires a, c requires b). Other: d (optional, saved as c's prerequisite),
 * e and f. So b can require e or f, never c (cycle) nor d (optional).
 */
function mount(): {
  page: RequirementsPickerPageComponent;
  params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  query: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  saveRules: ReturnType<typeof vi.fn>;
  open: ReturnType<typeof vi.fn>;
  navigate: MockInstance<Router['navigateByUrl']>;
  fixture: ComponentFixture<RequirementsPickerPageComponent>;
} {
  const sections: Section[] = [
    {
      id: 'unit',
      name: 'Unit',
      order: 0,
      xpThreshold: 0,
      activities: [node('a'), node('b'), node('c')],
    },
    {
      id: 'other',
      name: 'Other',
      order: 1,
      xpThreshold: 0,
      activities: [node('d', false), node('e'), node('f')],
    },
  ];
  const params = new BehaviorSubject(convertToParamMap({ id: 'course-1' }));
  const query = new BehaviorSubject(
    convertToParamMap({ owner: 'node', id: 'b', roadmap: 'roadmap-secondary' }),
  );
  const saveRules = vi.fn();
  const open = vi.fn();
  TestBed.configureTestingModule({
    imports: [RequirementsPickerPageComponent],
    providers: [
      provideRouter([]),
      provideFakeI18n(),
      {
        provide: ActivatedRoute,
        useValue: {
          paramMap: params,
          queryParamMap: query,
          snapshot: { paramMap: params.value, queryParamMap: query.value },
        },
      },
      {
        provide: RoadmapStore,
        useValue: {
          sections: signal(sections),
          connections: signal([
            { id: 'ab', nodeOriginId: 'a', nodeDestinationId: 'b' },
            { id: 'bc', nodeOriginId: 'b', nodeDestinationId: 'c' },
            { id: 'dc', nodeOriginId: 'd', nodeDestinationId: 'c' },
          ]),
          roadmapStatus: signal('ready'),
          open,
          saveRules,
          saveUnitRules: vi.fn(),
          failureMessage: (_err: unknown, fallback: string): string => fallback,
        },
      },
    ],
  });
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  const fixture = TestBed.createComponent(RequirementsPickerPageComponent);
  const page = fixture.componentInstance;
  return { page, params, query, saveRules, open, navigate, fixture };
}

describe('RequirementsPickerPageComponent route reuse', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('announces selection counts and save status', () => {
    const { fixture } = mount();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.picked-count')?.getAttribute('role')).toBe('status');
    expect(host.querySelector('.foot-status')?.getAttribute('role')).toBe('status');
  });

  // The help under «XP mínimo» used to show only while the field had focus. Leaving the field to
  // press «Guardar y volver» hid it, the page moved up and the click missed the button.
  it('keeps the minimum XP help on screen without focus, so leaving the field moves nothing', () => {
    const { page, fixture } = mount();
    page.openXp();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.xp-row')?.textContent).toContain('requirementsPicker.xpHint');
  });

  it('gives a save error its own row in the footer instead of a column beside the buttons', () => {
    const { page, fixture } = mount();
    page.openXp();
    page.setXp('-3');
    page.save();
    fixture.detectChanges();
    const status = (fixture.nativeElement as HTMLElement).querySelector('.foot-status');

    expect(status?.classList).toContain('is-error');
    expect(status?.textContent).toContain('requirementsPicker.xpInvalid');
  });

  it('loads the new node rule instead of saving the previous node draft', () => {
    const { page, query, saveRules } = mount();
    expect(page.leafIds()).toEqual(['a']);
    page.setXp('123');
    page.saveError.set('Previous failure');

    query.next(convertToParamMap({ owner: 'node', id: 'c' }));

    expect(page.leafIds()).toEqual(['b', 'd']);
    expect(page.draft().minXpText).toBe('');
    expect(page.saveError()).toBe('');
    page.toggleCandidate('d');
    page.save();
    expect(saveRules).toHaveBeenCalledWith(
      'c',
      { mode: 'AND', prerequisiteIds: ['b'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('opens the roadmap selected in the URL, including after a fresh page load', () => {
    const { open, fixture } = mount();
    fixture.detectChanges();

    expect(open).toHaveBeenCalledWith('course-1', 'roadmap-secondary');
  });

  it('restores the unsaved-change guard when the route advances to another dependent', () => {
    const { page, query } = mount();
    page.leave(true);

    query.next(convertToParamMap({ owner: 'node', id: 'c' }));
    page.setXp('123');

    expect(page.canLeave()).toBeInstanceOf(Promise);
    expect(page.confirmLeave()).toBe(true);
  });

  it('clears edits when the course changes even if its node has the same id', () => {
    const { page, params } = mount();
    page.setXp('123');

    params.next(convertToParamMap({ id: 'course-2' }));

    expect(page.draft().minXpText).toBe('');
  });

  it('does not save a missing or removed owner', () => {
    const { page, query, saveRules } = mount();
    query.next(convertToParamMap({ owner: 'node', id: 'removed' }));
    page.toggleCandidate('e');

    page.save();

    expect(saveRules).not.toHaveBeenCalled();
    expect(page.saving()).toBe(false);
  });
});

describe('RequirementsPickerPageComponent selector', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('picks with one click and offers Todas / Cualquiera only from two picks on', () => {
    const { page, saveRules } = mount();
    expect(page.showMatch()).toBe(false);

    page.toggleCandidate('e');

    expect(page.leafIds()).toEqual(['a', 'e']);
    expect(page.showMatch()).toBe(true);
    page.setRootOp('OR');
    page.save();
    expect(saveRules).toHaveBeenCalledWith(
      'b',
      { mode: 'OR', prerequisiteIds: ['a', 'e'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('shows a refused candidate disabled with a short reason, and never adds it', () => {
    const { page } = mount();
    const cycle = page
      .candidates()
      .flatMap(candidate => candidate.contents)
      .find(candidate => candidate.id === 'c');

    expect(cycle?.eligible).toBe(false);
    expect(cycle?.short).not.toBe('');
    page.toggleCandidate('c');
    expect(page.leafIds()).toEqual(['a']);
  });

  it('filters the list to the picked candidates', () => {
    const { page } = mount();
    page.toggleCandidate('e');

    page.setListFilter('picked');

    expect(
      page.candidates().map(candidate => [candidate.id, candidate.contents.map(node => node.id)]),
    ).toEqual([
      ['unit', ['a']],
      ['other', ['e']],
    ]);
  });

  it('is not dirty after undoing a pick, and goes back without saving', () => {
    const { page, saveRules, navigate } = mount();
    page.toggleCandidate('e');
    expect(page.dirty()).toBe(true);

    page.toggleCandidate('e');
    expect(page.dirty()).toBe(false);
    page.save();

    expect(saveRules).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalled();
  });

  it('keeps an invalid saved prerequisite visible and saves only after it is removed', () => {
    const { page, query, saveRules } = mount();
    query.next(convertToParamMap({ owner: 'node', id: 'c' }));

    expect(page.invalidLeafIds()).toEqual(['d']);
    page.toggleCandidate('e');
    page.save();
    expect(saveRules).not.toHaveBeenCalled();
    expect(page.saveError()).not.toBe('');

    page.toggleCandidate('d');
    page.save();
    expect(saveRules).toHaveBeenCalledWith(
      'c',
      { mode: 'AND', prerequisiteIds: ['b', 'e'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });
});

describe('RequirementsPickerPageComponent combine conditions', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('is offered from three picks on', () => {
    const { page } = mount();
    page.toggleCandidate('e');
    expect(page.showCombine()).toBe(false);

    page.toggleCandidate('f');

    expect(page.showCombine()).toBe(true);
  });

  it('builds a group on a copy and writes it only on «Aplicar regla»', () => {
    const { page, saveRules } = mount();
    page.toggleCandidate('e');
    page.toggleCandidate('f');

    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('e', '1');
    page.comboMoveLeaf('f', '1');
    expect(page.hasGroups()).toBe(false);
    expect(page.comboGroups().map(group => group.members)).toEqual([['e', 'f']]);

    page.applyCombine();

    expect(page.hasGroups()).toBe(true);
    expect(page.combo()).toBeNull();
    page.save();
    expect(saveRules).toHaveBeenCalledWith(
      'b',
      expect.objectContaining({
        mode: 'AND',
        prerequisiteIds: ['a', 'e', 'f'],
        // A combined rule travels as a tree next to the flat fields.
        rule: expect.objectContaining({ op: 'AND' }) as unknown,
      }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('drops the copy on «Cancelar»', () => {
    const { page } = mount();
    page.toggleCandidate('e');
    page.toggleCandidate('f');
    page.openCombine();
    page.comboAddGroup();

    page.cancelCombine();

    expect(page.hasGroups()).toBe(false);
    expect(page.combo()).toBeNull();
  });
});
