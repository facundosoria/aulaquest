import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { SectionsService } from '../../data-access/sections.service';
import { SectionEditPageComponent } from './section-edit-page.component';

const COHORT_ID = 'cohort-1';
const RETURN_URL = `/courses/${COHORT_ID}/general`;

/** The shape of an `HttpResourceRef` the page reads. */
function resourceOf<T>(value: T | undefined): unknown {
  return {
    value: (): T | undefined => value,
    hasValue: (): boolean => value !== undefined,
    isLoading: (): boolean => false,
    error: (): undefined => undefined,
    reload: vi.fn(),
  };
}

const section = (id: string, parentSectionId: string | null, orderIndex: number): unknown => ({
  id,
  parentSectionId,
  orderIndex,
  title: id,
});

describe('SectionEditPageComponent', () => {
  let fixture: ComponentFixture<SectionEditPageComponent>;
  let navigateByUrl: ReturnType<typeof vi.fn>;
  const syncSections = vi.fn();
  const ensureOpen = vi.fn();
  const open = vi.fn();
  const roadmaps = signal<unknown[]>([]);

  beforeEach(async () => {
    syncSections.mockReset();
    ensureOpen.mockReset();
    open.mockReset();
    roadmaps.set([]);
    await TestBed.configureTestingModule({
      imports: [SectionEditPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: RoadmapStore,
          useValue: { roadmapStatus: signal('ready'), ensureOpen, open, syncSections },
        },
        { provide: CohortContextFacade, useValue: { canWrite: signal(true) } },
        {
          provide: SectionsService,
          useValue: {
            // No section loaded: the page shows its not-found callout and mounts no editor.
            getSectionById: (): unknown => resourceOf(undefined),
            listCohortSections: (): unknown =>
              resourceOf({
                content: [
                  section('root', null, 0),
                  section('b', 'root', 2),
                  section('a', 'root', 1),
                  section('a1', 'a', 0),
                  section('other', null, 1),
                ],
              }),
          },
        },
        {
          provide: CohortGroupsService,
          useValue: { listGroups: (): unknown => resourceOf([{ id: 'g1' }, { id: 'g2' }]) },
        },
        {
          provide: CourseRoadmapsService,
          useValue: { listResource: (): unknown => resourceOf(roadmaps()) },
        },
      ],
    }).compileComponents();
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(SectionEditPageComponent);
    fixture.componentRef.setInput('cohortId', COHORT_ID);
    fixture.componentRef.setInput('sectionId', 'root');
    fixture.componentRef.setInput('returnUrl', RETURN_URL);
    fixture.detectChanges();
  });

  it('lists every subsection of the section, parents before their children, by order', () => {
    expect(fixture.componentInstance.subsections().map(item => item.id)).toEqual(['a', 'a1', 'b']);
  });

  it('offers every group of the course when the roadmap is visible to all', () => {
    expect(fixture.componentInstance.roadmapGroupIds()).toEqual(['g1', 'g2']);
  });

  it('syncs the roadmap units after saving and then goes back to the course', () => {
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());

    fixture.componentInstance.onSaved();

    expect(syncSections).toHaveBeenCalledWith(
      expect.objectContaining({ quiet: true, includeSecondary: true }),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('opens the secondary roadmap when roadmapId is provided', () => {
    fixture.componentRef.setInput('roadmapId', 'rm-2');
    fixture.detectChanges();

    expect(open).toHaveBeenCalledWith(COHORT_ID, 'rm-2');
  });

  it('resolves initialTab from the optional stepStart query parameter', () => {
    expect(fixture.componentInstance.initialTab()).toBe('general');

    fixture.componentRef.setInput('stepStart', 'rules');
    expect(fixture.componentInstance.initialTab()).toBe('rules');

    fixture.componentRef.setInput('stepStart', 'content');
    expect(fixture.componentInstance.initialTab()).toBe('content');

    fixture.componentRef.setInput('stepStart', 'unknown');
    expect(fixture.componentInstance.initialTab()).toBe('general');
  });
});
