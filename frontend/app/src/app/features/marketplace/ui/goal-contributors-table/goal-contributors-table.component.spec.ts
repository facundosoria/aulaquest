import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, beforeEach } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { GoalContributor, GoalNonContributor } from '../../data-access/course-goals-manage.models';
import { GoalContributorsTableComponent } from './goal-contributors-table.component';

describe('GoalContributorsTableComponent', () => {
  let component: GoalContributorsTableComponent;
  let fixture: ComponentFixture<GoalContributorsTableComponent>;

  const mockContributors: GoalContributor[] = [
    {
      studentId: 'usr-1',
      displayName: 'Ana Pérez',
      status: 'HELD',
      confirmedAmount: 100,
    },
  ];

  const mockNonContributors: GoalNonContributor[] = [
    {
      studentId: 'usr-2',
      displayName: 'Carlos Gómez',
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalContributorsTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalContributorsTableComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('contributors', mockContributors);
    fixture.componentRef.setInput('nonContributors', mockNonContributors);
    fixture.componentRef.setInput('contributionMode', 'FREE');
    fixture.componentRef.setInput('nonContributorsAvailable', true);
    fixture.detectChanges();
  });

  it('renders contributors tab by default and shows rows', () => {
    expect(component.activeTab()).toBe('contributors');
    expect(component.contributorRows()).toHaveLength(1);
    expect(component.contributorRows()[0]['name']).toBe('Ana Pérez');
    expect(component.contributorRows()[0]['amount']).toBe('100 monedas');
  });

  it('groups the thousands of an amount in the active language (el equipo del módulo)', async () => {
    fixture.componentRef.setInput('contributors', [
      { ...mockContributors[0], confirmedAmount: 123456789 },
    ]);
    expect(component.contributorRows()[0]['amount']).toBe('123.456.789 monedas');

    await TestBed.inject(I18nPort).setLang('en');
    expect(component.contributorRows()[0]['amount']).toMatch(/^123,456,789 /);
  });

  it('wraps the table in a focusable, named scroll region', () => {
    const region = (fixture.nativeElement as HTMLElement).querySelector('.table-scroll');
    expect(region?.getAttribute('role')).toBe('region');
    expect(region?.getAttribute('tabindex')).toBe('0');
    expect(region?.getAttribute('aria-label')).toBeTruthy();
  });

  it('omits amount column in FIXED contribution mode', () => {
    fixture.componentRef.setInput('contributionMode', 'FIXED');
    fixture.detectChanges();

    const cols = component.contributorColumns();
    expect(cols.find(c => c.key === 'amount')).toBeUndefined();
  });

  it('shows non-contributors rows when switching tab', () => {
    component.activeTab.set('nonContributors');
    fixture.detectChanges();

    expect(component.nonContributorRows()).toHaveLength(1);
    expect(component.nonContributorRows()[0]['name']).toBe('Carlos Gómez');
  });

  it('shows non-contributors unavailable notice when nonContributorsAvailable is false', () => {
    fixture.componentRef.setInput('nonContributorsAvailable', false);
    component.activeTab.set('nonContributors');
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Servicio de cursos no disponible');
  });

  describe('without student UUIDs (Issue-11156)', () => {
    const unnamedContributorId = 'a1b2c3d4-0000-4000-8000-00000000000a';
    const unnamedNonContributorId = 'a1b2c3d4-0000-4000-8000-00000000000b';
    const namedContributorId = 'a1b2c3d4-0000-4000-8000-00000000000c';
    const namedNonContributorId = 'a1b2c3d4-0000-4000-8000-00000000000d';

    beforeEach(() => {
      fixture.componentRef.setInput('contributors', [
        { studentId: unnamedContributorId, displayName: null, status: 'HELD', confirmedAmount: 5 },
        { studentId: namedContributorId, displayName: 'Ana Pérez', status: 'CHARGED' },
      ] satisfies GoalContributor[]);
      fixture.componentRef.setInput('nonContributors', [
        { studentId: unnamedNonContributorId },
        { studentId: namedNonContributorId, displayName: 'Carlos Gómez' },
      ] satisfies GoalNonContributor[]);
      fixture.detectChanges();
    });

    const showNonContributors = (): void => {
      component.activeTab.set('nonContributors');
      fixture.detectChanges();
    };

    it('has no id column for contributors', () => {
      expect(component.contributorColumns().map(c => c.key)).not.toContain('id');
    });

    it('has no id column for non-contributors', () => {
      expect(component.nonContributorColumns().map(c => c.key)).not.toContain('id');
    });

    it('shows a readable fallback for a contributor without name, never the UUID', () => {
      const rows = component.contributorRows();
      expect(rows[0]['name']).toBe('Alumno sin nombre');
      expect(Object.values(rows[0])).not.toContain(unnamedContributorId);
    });

    it('shows a readable fallback for a non-contributor without name, never the UUID', () => {
      const rows = component.nonContributorRows();
      expect(rows[0]['name']).toBe('Alumno sin nombre');
      expect(Object.values(rows[0])).not.toContain(unnamedNonContributorId);
    });

    it('shows the display name when there is one', () => {
      expect(component.contributorRows()[1]['name']).toBe('Ana Pérez');
      expect(component.nonContributorRows()[1]['name']).toBe('Carlos Gómez');
    });

    it('never renders a student UUID in the DOM of either table', () => {
      const contributorsText = textOf(fixture);
      expect(contributorsText).toContain('Alumno sin nombre');
      expect(contributorsText).not.toContain(unnamedContributorId);
      expect(contributorsText).not.toContain(namedContributorId);

      showNonContributors();
      const nonContributorsText = textOf(fixture);
      expect(nonContributorsText).toContain('Alumno sin nombre');
      expect(nonContributorsText).not.toContain(unnamedNonContributorId);
      expect(nonContributorsText).not.toContain(namedNonContributorId);
    });

    it('keeps each table accessible name as a visually hidden caption', () => {
      const root = fixture.nativeElement as HTMLElement;
      const contributorsCaption = root.querySelector('table caption');
      expect(contributorsCaption?.textContent?.trim()).toBe('Aportantes (2)');
      expect(contributorsCaption?.classList.contains('tpi-sr-only')).toBe(true);

      showNonContributors();
      const nonContributorsCaption = root.querySelector('table caption');
      expect(nonContributorsCaption?.textContent?.trim()).toBe('Sin aportar (2)');
      expect(nonContributorsCaption?.classList.contains('tpi-sr-only')).toBe(true);
    });
  });
});
