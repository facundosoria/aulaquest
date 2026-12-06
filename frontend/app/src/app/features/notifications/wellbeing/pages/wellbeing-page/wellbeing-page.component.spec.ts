import { HttpResourceRef } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';

import { describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';

import {
  WELLBEING_COURSE_ID,
  WELLBEING_CURRENT,
  WELLBEING_FIGMA,
  WELLBEING_NO_DATA,
  wellbeingForbiddenError,
  wellbeingServerError,
} from '../../data-access/wellbeing.fixtures';
import type { Wellbeing } from '../../data-access/wellbeing.models';
import { WellbeingService } from '../../data-access/wellbeing.service';
import { WellbeingPageComponent } from './wellbeing-page.component';

class FakeWellbeingResource {
  readonly valueState = signal<Wellbeing | undefined>(undefined);
  readonly errorState = signal<unknown>(null);
  readonly loadingState = signal(false);
  readonly reload = vi.fn();

  hasValue(): boolean {
    return this.valueState() !== undefined;
  }

  value(): Wellbeing | undefined {
    return this.valueState();
  }

  error(): unknown {
    return this.errorState();
  }

  isLoading(): boolean {
    return this.loadingState();
  }
}

class WellbeingServiceStub {
  readonly resource = new FakeWellbeingResource();

  getMyWellbeing(): HttpResourceRef<Wellbeing | undefined> {
    return this.resource as unknown as HttpResourceRef<Wellbeing | undefined>;
  }
}

class AuthServiceStub {
  readonly currentUser = signal({
    id: 'student-1',
    email: 'usuario1@example.com',
    firstName: 'Alumno',
    lastName: 'Demo',
    role: 'student',
    avatarUrl: null,
  });
}

class CohortContextStub {
  readonly isArchived = signal(false);
}

describe('WellbeingPageComponent', () => {
  let fixture: ComponentFixture<WellbeingPageComponent>;
  let service: WellbeingServiceStub;
  let context: CohortContextStub;

  beforeEach(async () => {
    service = new WellbeingServiceStub();
    context = new CohortContextStub();
    await TestBed.configureTestingModule({
      imports: [WellbeingPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: WellbeingService, useValue: service },
        { provide: AuthService, useValue: new AuthServiceStub() },
        { provide: CohortContextFacade, useValue: context },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(WellbeingPageComponent);
    fixture.componentRef.setInput('cohortId', WELLBEING_COURSE_ID);
    fixture.detectChanges();
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return host().textContent ?? '';
  }

  function show(wellbeing: Wellbeing): void {
    service.resource.valueState.set(wellbeing);
    service.resource.errorState.set(null);
    service.resource.loadingState.set(false);
    fixture.detectChanges();
  }

  it('renders the current backend payload', () => {
    show(WELLBEING_CURRENT);

    expect(text()).toContain('Estado de Salud del Alumno');
    expect(text()).toContain('64');
    // The hero shows the descriptor only; the happy state is named in the next-goal hint.
    expect(text()).toContain('Estable');
    expect(text()).toContain('Te faltan 8 puntos para llegar a Feliz.');
    expect(text()).toContain('Avance');
    expect(text()).toContain('Experiencia / XP');
    expect(host().querySelector('a[href="/challenges"]')).toBeNull();
    expect(text()).toContain('El resumen semanal va a aparecer cuando esté disponible.');
    expect(text()).toContain('Todavía no hay historial suficiente.');
  });

  it('renders the current user as the avatar fallback', () => {
    show(WELLBEING_FIGMA);

    const avatar = host().querySelector('app-wellbeing-hero [role="img"]');
    expect(avatar).not.toBeNull();
    expect(avatar?.getAttribute('aria-label')).toContain('Tu avatar');
  });

  it('renders the full extended payload', () => {
    show(WELLBEING_FIGMA);

    expect(text()).toContain('84');
    expect(text()).toContain('En forma');
    // A healthy student gets the keep-it-up hint instead of a next state.
    expect(text()).toContain('Mantené el estado.');
    expect(text()).toContain('+6 esta semana');
    expect(text()).toContain('+340');
    expect(text()).toContain('92%');
    expect(text()).toContain('Tendencia de los últimos 7 días');
    expect(text()).toContain('3 de 4 pilares están por encima del objetivo.');
    expect(text()).toContain('Tu constancia está marcando la diferencia');
  });

  it('renders the no-data state', () => {
    show(WELLBEING_NO_DATA);

    expect(text()).toContain('Todavía no hay datos suficientes');
    expect(text()).toContain('Cuando tengas actividad en el curso');
  });

  it('renders the forbidden state with a way back', () => {
    service.resource.valueState.set(undefined);
    service.resource.errorState.set(wellbeingForbiddenError());
    service.resource.loadingState.set(false);
    fixture.detectChanges();

    expect(text()).toContain('No tenés acceso a este curso');
    expect(host().querySelector('a[href="/courses"]')).not.toBeNull();
  });

  it('renders the error state and retries', () => {
    service.resource.valueState.set(undefined);
    service.resource.errorState.set(wellbeingServerError());
    service.resource.loadingState.set(false);
    fixture.detectChanges();

    expect(text()).toContain('No pudimos cargar tu estado de salud');
    const state = host().querySelector('app-error-state');
    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    const button = state?.querySelector<HTMLButtonElement>('button');
    expect(button?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(host().querySelector('generic-callout')).toBeNull();
    button?.click();
    expect(service.resource.reload).toHaveBeenCalled();
  });

  it('draws the way out of the forbidden state at the standard size, not as a large button', () => {
    service.resource.valueState.set(undefined);
    service.resource.errorState.set(wellbeingForbiddenError());
    service.resource.loadingState.set(false);
    fixture.detectChanges();

    const back = host().querySelector('a[href="/courses"]');
    expect(back?.classList.contains('tpi-btn-lg')).toBe(false);
  });

  it('keeps the archived course read-only', () => {
    context.isArchived.set(true);
    show(WELLBEING_FIGMA);

    expect(host().querySelector('a[href="/ai-tutor"]')).toBeNull();
    expect(host().querySelector('a[href="/challenges"]')).toBeNull();
  });

  it('shows the loading skeleton before the first response', () => {
    service.resource.loadingState.set(true);
    fixture.detectChanges();

    expect(host().querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(text()).toContain('Cargando tu estado de salud');
  });
});
