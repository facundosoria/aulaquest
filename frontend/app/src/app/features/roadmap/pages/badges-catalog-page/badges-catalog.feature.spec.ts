import { Signal, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiResponse } from '../../../../core/models/api-response.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import { BadgeCatalog, BadgeCriterion, BadgeType } from '../../data-access/badges/badges.models';
import { BackendBadgeResponse } from '../../data-access/badges-http/backend-badges.dto';
import { HttpBadgesAdapter } from '../../data-access/badges-http/http-badges.adapter';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RoadmapRoleService } from '../../data-access/session/roadmap-role.service';
import { BadgesCatalogPageComponent } from './badges-catalog-page.component';

interface BadgesCatalogInternals {
  badges: Signal<BadgeCatalog[]>;
  showForm: WritableSignal<boolean>;
  saving: Signal<boolean>;
  name: WritableSignal<string>;
  iconSel: WritableSignal<string | null>;
  type: WritableSignal<BadgeType>;
  criterion: WritableSignal<BadgeCriterion | null>;
  valueCriterion: WritableSignal<number | null>;
  nodeId: WritableSignal<string | null>;
  submit: (e: Event) => void;
}

describe('Feature: Badges Catalog (BDD)', (): void => {
  let fixture: ComponentFixture<BadgesCatalogPageComponent>;
  let harness: RouterTestingHarness;
  let component: BadgesCatalogPageComponent;
  let httpTesting: HttpTestingController;

  const COURSE_ID = 'course-cohort-101';

  const INITIAL_BADGE_DTO: BackendBadgeResponse = {
    id: 'badge-init-001',
    origin: 'TEACHER',
    type: 'CROSS_CUTTING',
    name: 'Insignia Inicial',
    description: 'Insignia inicial del curso',
    // Its rule is not the one the scenarios create: a repeated rule cannot be saved (the backend says 409).
    criterion: 'MIN_XP',
    criterionValue: 100,
    nodeId: null,
    iconCode: 'GENERIC_STAR',
  };

  beforeEach(async (): Promise<void> => {
    await TestBed.configureTestingModule({
      imports: [BadgesCatalogPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([
          { path: 'roadmap/badges/:id', component: BadgesCatalogPageComponent },
          { path: 'badges/:id', component: BadgesCatalogPageComponent },
        ]),
        provideSpanishI18n(),
        HttpBadgesAdapter,
        { provide: BadgesDataPort, useExisting: HttpBadgesAdapter },
        // A teacher with `roadmap.badges.read`: without it the page sends no catalog request.
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: RoadmapRoleService,
          useValue: { role: signal<'TEACHER' | 'STUDENT'>('TEACHER') },
        },
        {
          provide: RoadmapStore,
          useValue: {
            courseCohortId: signal(COURSE_ID),
            sections: signal([]),
            roadmapStatus: signal('ready'),
            open: (): void => undefined,
          },
        },
      ],
    }).compileComponents();

    httpTesting = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);

    // Flush initial catalog query triggered on navigation
    const initReq = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
    expect(initReq.request.method).toBe('GET');
    const envelope: ApiResponse<BackendBadgeResponse[]> = {
      success: true,
      data: [INITIAL_BADGE_DTO],
      timestamp: '2026-10-06T00:00:00Z',
    };
    initReq.flush(envelope);
    // The editor also asks for the course's level curve, to know how many levels a badge can ask for.
    httpTesting
      .match(`/api/roadmap/courses/${COURSE_ID}/effective-parameters`)
      .forEach(req => req.flush({ level_curve: [] }));
    await harness.fixture.whenStable();

    fixture = {
      detectChanges: (): void => harness.detectChanges(),
      nativeElement: harness.routeNativeElement,
    } as unknown as ComponentFixture<BadgesCatalogPageComponent>;
    fixture.detectChanges();
  });

  afterEach((): void => {
    httpTesting.verify();
  });

  describe('Scenario 1: Valid creation', (): void => {
    describe('Given a teacher fills a valid badge', (): void => {
      beforeEach((): void => {
        const comp = component as unknown as BadgesCatalogInternals;
        comp.showForm.set(true);
        comp.name.set('Maestro del Algoritmo');
        comp.iconSel.set('GENERIC_GEM');
        comp.type.set('CROSS_CUTTING');
        comp.criterion.set('FIRST_ON_NODE');
        fixture.detectChanges();
      });

      describe('When submitting the form and POST /api/roadmap/courses/{courseId}/badges is sent', (): void => {
        it('Then catalog refreshes and form closes', async (): Promise<void> => {
          const comp = component as unknown as BadgesCatalogInternals;
          comp.submit(new Event('submit'));
          fixture.detectChanges();

          const postReq = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
          expect(postReq.request.method).toBe('POST');
          expect(postReq.request.body).toEqual({
            name: 'Maestro del Algoritmo',
            description: 'Primero en completar un nodo',
            type: 'CROSS_CUTTING',
            criterion: 'FIRST_ON_NODE',
            criterionValue: null,
            nodeId: null,
            iconCode: 'GENERIC_GEM',
            iconTier: null,
          });

          const createdBadgeDto: BackendBadgeResponse = {
            id: 'badge-new-002',
            origin: 'TEACHER',
            type: 'CROSS_CUTTING',
            name: 'Maestro del Algoritmo',
            description: 'Primero en completar un nodo',
            criterion: 'FIRST_ON_NODE',
            criterionValue: null,
            nodeId: null,
            iconCode: 'GENERIC_GEM',
          };

          const postEnvelope: ApiResponse<BackendBadgeResponse> = {
            success: true,
            data: createdBadgeDto,
            timestamp: '2026-10-06T00:00:00Z',
          };
          postReq.flush(postEnvelope);

          // Resource reload dispatches its GET on Angular's next synchronization.
          TestBed.tick();

          // Component refreshes catalog via GET
          const refreshReq = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
          expect(refreshReq.request.method).toBe('GET');

          const refreshEnvelope: ApiResponse<BackendBadgeResponse[]> = {
            success: true,
            data: [INITIAL_BADGE_DTO, createdBadgeDto],
            timestamp: '2026-10-06T00:00:00Z',
          };
          refreshReq.flush(refreshEnvelope);
          await harness.fixture.whenStable();
          fixture.detectChanges();

          const root = fixture.nativeElement as HTMLElement;

          // Form closes and saving resets
          expect(comp.saving()).toBe(false);
          expect(comp.showForm()).toBe(false);
          expect(root.querySelector('form.editor-modal')).toBeNull();

          // Catalog refreshes with updated badge list
          expect(comp.badges().length).toBe(2);
          expect(comp.badges()[1].name).toBe('Maestro del Algoritmo');
          expect(root.textContent).toContain('Maestro del Algoritmo');
          expect(root.querySelector('.catalog-count')?.textContent).toContain('2 en total');
        });
      });
    });
  });

  describe('Scenario 2: Invalid criterion', (): void => {
    describe('Given a teacher fills in a badge with an invalid criterion', (): void => {
      beforeEach((): void => {
        const comp = component as unknown as BadgesCatalogInternals;
        comp.showForm.set(true);
        comp.name.set('Insignia Invalida');
        comp.iconSel.set('GENERIC_STAR');
        comp.type.set('CROSS_CUTTING');
        comp.criterion.set('FIRST_ON_NODE');
        fixture.detectChanges();
      });

      describe('When backend answers 400 ProblemDetail', (): void => {
        it('Then form stays open and a role=alert shows the error, nothing added to the catalog', (): void => {
          const comp = component as unknown as BadgesCatalogInternals;
          comp.submit(new Event('submit'));
          fixture.detectChanges();

          const postReq = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
          expect(postReq.request.method).toBe('POST');

          postReq.flush(
            {
              type: 'https://tpi.utn.frc/errors/badge.invalid',
              title: 'Bad Request',
              detail: 'Criterio, valor o ícono inválido.',
              status: 400,
            },
            { status: 400, statusText: 'Bad Request' },
          );
          fixture.detectChanges();

          const root = fixture.nativeElement as HTMLElement;

          // Form stays open
          expect(comp.saving()).toBe(false);
          expect(comp.showForm()).toBe(true);
          expect(root.querySelector('form.editor-modal')).toBeTruthy();

          // A role=alert shows the error
          const alertEl = root.querySelector('[role="alert"]');
          expect(alertEl).toBeTruthy();
          expect(alertEl?.textContent).toContain(
            'El criterio, el valor o el ícono no son válidos. Revisalos y volvé a intentar.',
          );

          // Nothing added to the catalog
          expect(comp.badges().length).toBe(1);
          expect(comp.badges()[0].name).toBe('Insignia Inicial');
          // The form's preview shows what is being typed, so only the catalog is checked.
          expect(root.querySelector('.catalog-grid')?.textContent).not.toContain(
            'Insignia Invalida',
          );
          expect(root.querySelector('.catalog-count')?.textContent).toContain('1 en total');
        });
      });
    });
  });

  describe('Scenario 3: Foreign professor', (): void => {
    describe('Given a foreign professor without edit permissions in the course', (): void => {
      beforeEach((): void => {
        const comp = component as unknown as BadgesCatalogInternals;
        comp.showForm.set(true);
        comp.name.set('Insignia Ajena');
        comp.iconSel.set('GENERIC_STAR');
        comp.type.set('CROSS_CUTTING');
        comp.criterion.set('FIRST_ON_NODE');
        fixture.detectChanges();
      });

      describe('When backend answers 403', (): void => {
        it('Then role=alert "No tenés permisos de edición en este curso." is displayed and form stays open', (): void => {
          const comp = component as unknown as BadgesCatalogInternals;
          comp.submit(new Event('submit'));
          fixture.detectChanges();

          const postReq = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
          expect(postReq.request.method).toBe('POST');

          postReq.flush(
            {
              type: 'https://tpi.utn.frc/errors/course.not-owner',
              title: 'Forbidden',
              detail: 'No tenés permisos de edición en este curso.',
              status: 403,
            },
            { status: 403, statusText: 'Forbidden' },
          );
          fixture.detectChanges();

          const root = fixture.nativeElement as HTMLElement;

          // role=alert shows error message
          const alertEl = root.querySelector('[role="alert"]');
          expect(alertEl).toBeTruthy();
          expect(alertEl?.textContent).toContain('No tenés permisos de edición en este curso.');

          // Form stays open
          expect(comp.saving()).toBe(false);
          expect(comp.showForm()).toBe(true);
          expect(root.querySelector('form.editor-modal')).toBeTruthy();

          // Catalog is unchanged
          expect(comp.badges().length).toBe(1);
          expect(comp.badges()[0].name).toBe('Insignia Inicial');
        });
      });
    });
  });
});
