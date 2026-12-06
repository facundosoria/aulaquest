import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';

import { AppearanceService } from '@2026-p4-fe/ui';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseCohortItem } from '../../data-access/course-cohort.models';
import { CohortCardComponent } from './cohort-card.component';

const es = spanishI18n();

describe('CohortCardComponent', () => {
  let component: CohortCardComponent;
  let fixture: ComponentFixture<CohortCardComponent>;
  let compiled: HTMLElement;

  const mockCohortActive: CourseCohortItem = {
    id: 'c1-1111-2222',
    courseBaseName: 'Programación Web Frontend',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    professorRole: 'PROFESSOR',
    invitationCode: 'FRONT-2026',
  };

  const mockCohortDraft: CourseCohortItem = {
    id: 'c2-3333-4444',
    courseBaseName: 'Arquitectura de Software',
    status: 'DRAFT',
    startDate: '2026-08-01',
    endDate: '2026-12-10',
    professorRole: 'PROFESSOR_READ_ONLY',
  };

  const mockCohortArchived: CourseCohortItem = {
    id: 'c3-5555-6666',
    courseBaseName: 'Base de Datos I',
    status: 'ARCHIVED',
    startDate: '2025-03-01',
    endDate: '2025-07-15',
    professorRole: 'PROFESSOR',
    invitationCode: 'BD-2025',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([])],
      imports: [CohortCardComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortCardComponent);
    component = fixture.componentInstance;
    compiled = fixture.nativeElement as HTMLElement;
  });

  it('renders base course name', () => {
    fixture.componentRef.setInput('cohort', mockCohortActive);
    fixture.detectChanges();

    expect(compiled.querySelector('.course-name')?.textContent).toContain(
      'Programación Web Frontend',
    );
  });

  it('does not duplicate the ranking action inside the course card (T-45.9)', () => {
    fixture.componentRef.setInput('cohort', mockCohortActive);
    fixture.detectChanges();

    expect(compiled.querySelector('a[href^="/ranking/"]')).toBeNull();

    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();
    expect(compiled.querySelector('a[href^="/ranking/"]')).toBeNull();
  });

  describe('Accessibility & Semantic Status Representation (CA1 & CA2)', () => {
    it('has tabindex="0" and role="article" for keyboard navigation (CA1)', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      const card = compiled.querySelector('.cohort-card');
      expect(card?.getAttribute('tabindex')).toBe('0');
      expect(card?.getAttribute('role')).toBe('article');
      expect(card?.getAttribute('aria-labelledby')).toBe('cohort-title-c1-1111-2222');
    });

    it('provides accessible aria-label and semantic icon for ACTIVE status (CA2)', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      const badge = fixture.debugElement.query(By.css('generic-badge'));
      expect(badge.attributes['aria-label']).toBe('Estado del curso: Activo');
      expect(es.t(component.statusInfo().label)).toBe('Activo');
      expect(component.statusInfo().icon).toBe('check');
      expect(component.statusInfo().tone).toBe('success');
    });

    it('provides accessible aria-label and semantic icon for DRAFT status (CA2)', () => {
      fixture.componentRef.setInput('cohort', mockCohortDraft);
      fixture.detectChanges();

      const badge = fixture.debugElement.query(By.css('generic-badge'));
      expect(badge.attributes['aria-label']).toBe('Estado del curso: Borrador');
      expect(es.t(component.statusInfo().label)).toBe('Borrador');
      expect(component.statusInfo().icon).toBe('clock');
      expect(component.statusInfo().tone).toBe('gold');
    });

    it('provides accessible aria-label and semantic icon for ARCHIVED status (CA2)', () => {
      fixture.componentRef.setInput('cohort', mockCohortArchived);
      fixture.detectChanges();

      const badge = fixture.debugElement.query(By.css('generic-badge'));
      expect(badge.attributes['aria-label']).toBe('Estado del curso: Archivado');
      expect(es.t(component.statusInfo().label)).toBe('Archivado');
      expect(component.statusInfo().icon).toBe('folder');
      expect(component.statusInfo().tone).toBe('neutral');
    });

    it('differentiates status using both text and icon, not color alone', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      const badgeContent = compiled.querySelector('.badge-content');
      expect(badgeContent?.querySelector('generic-icon')).toBeTruthy();
      expect(badgeContent?.querySelector('.badge-text')?.textContent).toContain('Activo');
    });
  });

  describe('Role-based Actions & Permissions (CA3)', () => {
    it('renders no enter button for an active cohort with WRITE role', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      expect(compiled.querySelectorAll('generic-button').length).toBe(0);
      expect(compiled.querySelector('.read-only-indicator')).toBeFalsy();
    });

    it('renders no enter button for a draft cohort', () => {
      const mockDraftWritable: CourseCohortItem = {
        ...mockCohortDraft,
        professorRole: 'PROFESSOR',
      };
      fixture.componentRef.setInput('cohort', mockDraftWritable);
      fixture.detectChanges();

      expect(compiled.querySelectorAll('generic-button').length).toBe(0);
    });

    it('renders no enter button for GESTOR role', () => {
      const mockCohortGestor: CourseCohortItem = {
        ...mockCohortActive,
        id: 'c-gestor-1',
        professorRole: 'GESTOR',
      };
      fixture.componentRef.setInput('cohort', mockCohortGestor);
      fixture.detectChanges();

      expect(compiled.querySelectorAll('generic-button').length).toBe(0);
      expect(compiled.querySelector('.read-only-indicator')).toBeFalsy();
    });

    it('offers to clone the course to someone who can create courses, without opening it', () => {
      const cloned: CourseCohortItem[] = [];
      const opened: CourseCohortItem[] = [];
      component.cloneCohort.subscribe(cohort => cloned.push(cohort));
      component.viewCohort.subscribe(cohort => opened.push(cohort));
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('canClone', true);
      fixture.detectChanges();

      const clone = Array.from(compiled.querySelectorAll<HTMLButtonElement>('button')).find(
        button => button.textContent?.includes('Clonar'),
      );
      expect(clone).toBeDefined();
      clone?.click();

      expect(cloned).toEqual([mockCohortActive]);
      expect(opened).toEqual([]);
    });

    it('does not offer to clone in the list view, even when canClone is true', () => {
      fixture.componentRef.setInput('view', 'list');
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('canClone', true);
      fixture.detectChanges();

      const clone = Array.from(compiled.querySelectorAll<HTMLButtonElement>('button')).find(
        button => button.textContent?.includes('Clonar'),
      );
      expect(clone).toBeUndefined();
    });

    it('does not offer to clone when the person cannot create courses or only reads the course', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();
      expect(compiled.textContent).not.toContain('Clonar');

      fixture.componentRef.setInput('canClone', true);
      fixture.componentRef.setInput('cohort', mockCohortDraft);
      fixture.detectChanges();
      expect(compiled.textContent).not.toContain('Clonar');
    });

    it('offers to clone an unassigned course to someone who may write any course', () => {
      fixture.componentRef.setInput('cohort', mockCohortDraft);
      fixture.componentRef.setInput('canClone', true);
      fixture.componentRef.setInput('canCloneAnyCohort', true);
      fixture.detectChanges();

      expect(compiled.textContent).toContain('Clonar');
      expect(compiled.querySelector('.read-only-indicator')).toBeFalsy();
    });

    it('shows solo lectura indicator for PROFESSOR_READ_ONLY role', () => {
      fixture.componentRef.setInput('cohort', mockCohortDraft);
      fixture.detectChanges();

      expect(component.canMutate()).toBe(false);
      expect(compiled.querySelectorAll('generic-button').length).toBe(0);

      const readOnlyIndicator = compiled.querySelector('.read-only-indicator');
      expect(readOnlyIndicator).toBeTruthy();
      expect(readOnlyIndicator?.textContent).toContain('Solo lectura');
    });

    it('displays shortDescription when available', () => {
      fixture.componentRef.setInput('cohort', {
        ...mockCohortActive,
        shortDescription: 'Cursada cuatrimestral intensiva de frontend',
      });
      fixture.detectChanges();

      const shortDesc = compiled.querySelector('.cohort-short-desc');
      expect(shortDesc?.textContent).toContain('Cursada cuatrimestral intensiva de frontend');
    });

    it('emits viewCohort output when clicking "Ver curso" button', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      let emittedCohort: CourseCohortItem | undefined;
      component.viewCohort.subscribe(c => (emittedCohort = c));

      component.onViewCohort();
      expect(emittedCohort).toEqual(mockCohortActive);
    });

    it('renders no "Modo Aventura" button when opensAdventure is on: the card itself opens it', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('opensAdventure', true);
      fixture.detectChanges();

      expect(compiled.querySelectorAll('generic-button').length).toBe(0);
    });

    it('opens the chosen mode when the card itself is clicked, but not from its own controls', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();
      const viewed: CourseCohortItem[] = [];
      const roadmap: CourseCohortItem[] = [];
      component.viewCohort.subscribe(c => viewed.push(c));
      component.openRoadmap.subscribe(c => roadmap.push(c));

      compiled.querySelector<HTMLElement>('.course-name')!.click();
      expect(viewed).toEqual([mockCohortActive]);
      expect(roadmap).toEqual([]);

      fixture.componentRef.setInput('opensAdventure', true);
      fixture.detectChanges();
      compiled.querySelector<HTMLElement>('.course-name')!.click();
      expect(roadmap).toEqual([mockCohortActive]);
      expect(viewed).toEqual([mockCohortActive]);
    });

    it('opens the course when the dashboard summary card is clicked', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('view', 'summary');
      fixture.detectChanges();
      const viewed: CourseCohortItem[] = [];
      component.viewCohort.subscribe(c => viewed.push(c));

      compiled.querySelector<HTMLElement>('.course-name')!.click();
      expect(viewed).toEqual([mockCohortActive]);
    });

    it('emits openRoadmap when pressing Enter on the card with opensAdventure on', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('opensAdventure', true);
      fixture.detectChanges();

      let emittedCohort: CourseCohortItem | undefined;
      component.openRoadmap.subscribe(c => (emittedCohort = c));

      const card = compiled.querySelector('.cohort-card')!;
      component.onCardEnter({ target: card, currentTarget: card } as unknown as Event);

      expect(emittedCohort).toEqual(mockCohortActive);
    });

    it('emits viewCohort when pressing Enter on the card article', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      let emitted = false;
      component.viewCohort.subscribe(() => (emitted = true));

      const card = compiled.querySelector('.cohort-card');
      if (card) {
        component.onCardEnter({ target: card, currentTarget: card } as unknown as Event);
      }

      expect(emitted).toBe(true);
    });

    it('does not emit viewCohort when pressing Enter on a child element', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      let emitted = false;
      component.viewCohort.subscribe(() => (emitted = true));

      const card = compiled.querySelector('.cohort-card');
      const child = compiled.querySelector('.course-name');
      if (card && child) {
        component.onCardEnter({ target: child, currentTarget: card } as unknown as Event);
      }

      expect(emitted).toBe(false);
    });

    it('handles empty or malformed date strings', () => {
      const cohortWithMalformedDate: CourseCohortItem = {
        ...mockCohortActive,
        startDate: '',
        endDate: '2026/12/31',
      };
      fixture.componentRef.setInput('cohort', cohortWithMalformedDate);
      fixture.detectChanges();

      expect(compiled.querySelector('.course-name')).toBeTruthy();
    });
  });

  describe('Cohort configuration', () => {
    it('shows the configured display name and color', () => {
      fixture.componentRef.setInput('cohort', {
        ...mockCohortActive,
        settings: { displayName: 'Comisión 1', color: '#3A86FF' },
      });
      fixture.detectChanges();

      expect(compiled.querySelector('.course-name')?.textContent).toContain('Comisión 1');
      expect(compiled.querySelector('.color-mark')).toBeTruthy();
      expect(component.displayName()).toBe('Comisión 1');

      const card = compiled.querySelector<HTMLElement>('.cohort-card');
      expect(card?.classList).toContain('has-color');
      expect(card?.style.getPropertyValue('--cohort-color')).toBe('#3A86FF');
    });

    it('falls back to the course base name without a color mark', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.detectChanges();

      expect(component.displayName()).toBe('Programación Web Frontend');
      expect(compiled.querySelector('.color-mark')).toBeNull();
      expect(compiled.querySelector('.course-base-name')).toBeNull();
      expect(compiled.querySelector('.cohort-card')?.classList).not.toContain('has-color');
    });
  });

  for (const appearance of ['arcade', 'sober'] as const) {
    describe(`Layout in the ${appearance} appearance`, () => {
      const team = ['Ana', 'Beto', 'Carla', 'Dani'].map(name => ({ name }));

      beforeEach(() => TestBed.inject(AppearanceService).set(appearance));
      afterEach(() => TestBed.inject(AppearanceService).set('arcade'));

      it('lays the card out the same way, with the configured color only as its accent', () => {
        fixture.componentRef.setInput('cohort', {
          ...mockCohortActive,
          settings: { color: '#3A86FF', tags: ['idiomas'], professors: team },
        });
        fixture.detectChanges();

        const card = compiled.querySelector<HTMLElement>('.cohort-card');
        expect(card?.classList).toContain('tile-card');
        expect(card?.classList).toContain('tpi-card');
        expect(card?.style.getPropertyValue('--cohort-color')).toBe('#3A86FF');
        expect(compiled.querySelector('.tile-head .badge-text')).toBeTruthy();
        expect(compiled.querySelector('.tile-foot .actions generic-button')).toBeFalsy();
      });

      it('gives the row layout the same frame, only laid out differently', () => {
        fixture.componentRef.setInput('cohort', mockCohortActive);
        fixture.componentRef.setInput('view', 'list');
        fixture.detectChanges();

        const row = compiled.querySelector('.cohort-card.cohort-card-row');
        expect(row?.classList).toContain('tile-card');
        expect(row?.classList).toContain('tpi-card');
        expect(compiled.querySelector('.row-action generic-button')).toBeFalsy();
      });
    });
  }

  describe('View Mode', () => {
    it('renders compact row layout when view is "list"', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('view', 'list');
      fixture.detectChanges();

      const rowCard = compiled.querySelector('.cohort-card.cohort-card-row');
      expect(rowCard).toBeTruthy();
      expect(compiled.querySelector('.row-head .course-name')).toBeTruthy();
      const rowActions = Array.from(
        compiled.querySelectorAll('.row-head .row-action generic-button'),
      ).map(b => b.textContent?.trim());
      expect(rowActions).toEqual([]);
    });

    it('swaps "Ver curso" for "Modo Aventura" in the list view when opensAdventure is on', () => {
      fixture.componentRef.setInput('cohort', mockCohortActive);
      fixture.componentRef.setInput('view', 'list');
      fixture.componentRef.setInput('opensAdventure', true);
      fixture.detectChanges();

      const rowActions = Array.from(
        compiled.querySelectorAll('.row-head .row-action generic-button'),
      ).map(b => b.textContent?.trim());
      expect(rowActions).toEqual([]);
    });
  });
});
