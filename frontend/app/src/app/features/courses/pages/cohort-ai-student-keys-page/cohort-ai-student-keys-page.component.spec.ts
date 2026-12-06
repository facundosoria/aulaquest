import { Component, input, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, provideRouter } from '@angular/router';

import { GenericSkeleton } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { TPipe } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import type { StudentKeysPanelView } from '../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.types';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { StudentKeyPolicyFacade } from '../../data-access/student-key-policy.facade';
import { CohortAiStudentKeysPageComponent } from './cohort-ai-student-keys-page.component';

@Component({ selector: 'app-course-ai-header', template: '<div class="header-stub"></div>' })
class HeaderStub {
  readonly headingId = input('course-ai-title');
  readonly withSwitches = input(true);
}

@Component({ selector: 'app-course-ai-section-nav', template: '<nav class="nav-stub"></nav>' })
class NavStub {
  readonly cohortId = input.required<string>();
  readonly active = input.required<string>();
}

@Component({ selector: 'app-student-keys-panel', template: '<div class="panel-stub"></div>' })
class PanelStub {
  readonly view = input.required<StudentKeysPanelView>();
  readonly mainToggled = output<boolean>();
  readonly fallbackChanged = output<string>();
  readonly providerSelected = output<string>();
  readonly providerToggled = output<unknown>();
  readonly modelToggled = output<unknown>();
  readonly modelMoved = output<unknown>();
  readonly catalogProviderAdded = output<unknown>();
  readonly catalogProviderRemoved = output<string>();
  readonly catalogModelAdded = output<unknown>();
  readonly catalogRemove = output<string>();
  readonly retry = output<void>();
}

const VIEW: StudentKeysPanelView = {
  role: 'teacher',
  main: 'on',
  notice: null,
  fallback: 'STUDENT_THEN_SYSTEM',
  providers: [],
  selectedProvider: null,
  models: [],
  busy: false,
  error: null,
  addError: null,
};

describe('CohortAiStudentKeysPageComponent', () => {
  let fixture: ComponentFixture<CohortAiStudentKeysPageComponent>;
  let host: HTMLElement;
  let cohort: ReturnType<typeof signal<{ id: string } | null>>;
  let facade: {
    status: ReturnType<typeof signal<'loading' | 'ready' | 'error'>>;
    view: ReturnType<typeof signal<StudentKeysPanelView>>;
    error: ReturnType<typeof signal<string | null>>;
    load: ReturnType<typeof vi.fn>;
    retry: ReturnType<typeof vi.fn>;
    mainToggled: ReturnType<typeof vi.fn>;
    fallbackChanged: ReturnType<typeof vi.fn>;
    selectProvider: ReturnType<typeof vi.fn>;
    providerToggled: ReturnType<typeof vi.fn>;
    modelToggled: ReturnType<typeof vi.fn>;
    modelMoved: ReturnType<typeof vi.fn>;
    catalogProviderAdded: ReturnType<typeof vi.fn>;
    catalogProviderRemoved: ReturnType<typeof vi.fn>;
    catalogModelAdded: ReturnType<typeof vi.fn>;
    catalogModelRemoved: ReturnType<typeof vi.fn>;
  };

  function render(): void {
    cohort = signal<{ id: string } | null>(null);
    facade = {
      status: signal<'loading' | 'ready' | 'error'>('ready'),
      view: signal<StudentKeysPanelView>(VIEW),
      error: signal<string | null>(null),
      load: vi.fn(),
      retry: vi.fn(),
      mainToggled: vi.fn(),
      fallbackChanged: vi.fn(),
      selectProvider: vi.fn(),
      providerToggled: vi.fn(),
      modelToggled: vi.fn(),
      modelMoved: vi.fn(),
      catalogProviderAdded: vi.fn(),
      catalogProviderRemoved: vi.fn(),
      catalogModelAdded: vi.fn(),
      catalogModelRemoved: vi.fn(),
    };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [CohortAiStudentKeysPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { cohort } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { data: { section: 'student-keys' } } },
        },
      ],
    });
    TestBed.overrideComponent(CohortAiStudentKeysPageComponent, {
      set: {
        imports: [HeaderStub, NavStub, PanelStub, ErrorStateComponent, GenericSkeleton, TPipe],
        providers: [{ provide: StudentKeyPolicyFacade, useValue: facade }],
      },
    });
    fixture = TestBed.createComponent(CohortAiStudentKeysPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  it('mounts the header, the course nav and the panel in the route section', () => {
    render();
    cohort.set({ id: 'c1' });
    fixture.detectChanges();

    expect(host.querySelector('app-course-ai-header .header-stub')).not.toBeNull();
    expect(host.querySelector('app-course-ai-section-nav .nav-stub')).not.toBeNull();
    expect(host.querySelector('app-student-keys-panel .panel-stub')).not.toBeNull();
    expect(facade.load).toHaveBeenCalledWith('c1');
  });

  it('wires the catalog outputs of the panel to the facade', () => {
    render();
    cohort.set({ id: 'c1' });
    fixture.detectChanges();
    const panel = fixture.debugElement.query(By.directive(PanelStub))
      .componentInstance as PanelStub;

    panel.catalogProviderAdded.emit({ knownId: 'groq' });
    panel.catalogProviderRemoved.emit('p1');
    panel.catalogModelAdded.emit({ provider: 'groq', modelId: 'm', acceptRetention: true });
    panel.catalogRemove.emit('d1');

    expect(facade.catalogProviderAdded).toHaveBeenCalledWith({ knownId: 'groq' });
    expect(facade.catalogProviderRemoved).toHaveBeenCalledWith('p1');
    expect(facade.catalogModelAdded).toHaveBeenCalledWith({
      provider: 'groq',
      modelId: 'm',
      acceptRetention: true,
    });
    expect(facade.catalogModelRemoved).toHaveBeenCalledWith('d1');
  });

  it('shows the shared error state with the translated failure and retries', () => {
    render();
    cohort.set({ id: 'c1' });
    facade.status.set('error');
    facade.error.set('No pudimos cargar la política.');
    fixture.detectChanges();

    const state = host.querySelector('app-error-state');
    expect(state).not.toBeNull();
    expect(host.querySelector('app-student-keys-panel')).toBeNull();
    expect(host.textContent).toContain('No pudimos cargar la política.');

    const retry = Array.from(host.querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes('Reintentar'),
    );
    retry!.click();

    expect(facade.retry).toHaveBeenCalled();
  });

  it('falls back to the translated unexpected-error text when the facade has no message', () => {
    render();
    cohort.set({ id: 'c1' });
    facade.status.set('error');
    fixture.detectChanges();

    expect(host.textContent).toContain('Ocurrió un error inesperado');
  });
});
