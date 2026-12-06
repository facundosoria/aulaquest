import { Component, input, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, Subject } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { StudentKeysPanelComponent } from '../../../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.component';
import type {
  StudentKeysModelDraft,
  StudentKeysProviderDraft,
  StudentKeysAcceptance,
  StudentKeysFallback,
  StudentKeysModelMove,
  StudentKeysModelToggle,
  StudentKeysPanelView,
  StudentKeysProbeChange,
  StudentKeysProviderToggle,
} from '../../../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.types';
import { ToastService } from '../../../../../../core/services/toast.service';
import { StudentKeysAdminFacade } from '../../data-access/student-keys-admin.facade';
import { StudentKeysSettings } from '../../data-access/student-keys-admin.models';
import { StudentKeysAdminService } from '../../data-access/student-keys-admin.service';
import { StudentKeysPageComponent } from './student-keys-page.component';

const view: StudentKeysPanelView = {
  role: 'admin',
  main: 'on',
  notice: null,
  fallback: null,
  providers: [],
  selectedProvider: null,
  models: [],
  busy: false,
  error: null,
  addError: null,
};

@Component({ selector: 'app-student-keys-panel', template: '' })
class PanelStub {
  readonly view = input.required<StudentKeysPanelView>();
  readonly mainToggled = output<boolean>();
  readonly fallbackChanged = output<StudentKeysFallback>();
  readonly providerSelected = output<string>();
  readonly providerToggled = output<StudentKeysProviderToggle>();
  readonly modelToggled = output<StudentKeysModelToggle>();
  readonly modelMoved = output<StudentKeysModelMove>();
  readonly acceptanceChanged = output<StudentKeysAcceptance>();
  readonly probeChanged = output<StudentKeysProbeChange>();
  readonly catalogAdd = output<string>();
  readonly catalogRemove = output<string>();
  readonly catalogProviderAdded = output<StudentKeysProviderDraft>();
  readonly catalogProviderRemoved = output<string>();
  readonly catalogModelAdded = output<StudentKeysModelDraft>();
  readonly teachersCanAddChanged = output<boolean>();
  readonly retry = output<void>();
}

class FakeFacade {
  readonly view = signal<StudentKeysPanelView | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly load = vi.fn();
  readonly retry = vi.fn();
  readonly mainToggled = vi.fn();
  readonly fallbackChanged = vi.fn();
  readonly selectProvider = vi.fn();
  readonly providerToggled = vi.fn();
  readonly modelToggled = vi.fn();
  readonly modelMoved = vi.fn();
  readonly acceptanceChanged = vi.fn();
  readonly probeChanged = vi.fn();
  readonly catalogAdd = vi.fn();
  readonly catalogRemove = vi.fn();
  readonly providerAdded = vi.fn();
  readonly providerRemoved = vi.fn();
  readonly modelAdded = vi.fn();
  readonly teachersCanAddChanged = vi.fn();
}

describe('StudentKeysPageComponent', () => {
  let facade: FakeFacade;

  beforeEach(async () => {
    facade = new FakeFacade();
    await TestBed.configureTestingModule({
      imports: [StudentKeysPageComponent],
      providers: [provideFakeI18n()],
    })
      .overrideComponent(StudentKeysPageComponent, {
        remove: {
          imports: [StudentKeysPanelComponent],
          providers: [StudentKeysAdminFacade],
        },
        add: {
          imports: [PanelStub],
          providers: [{ provide: StudentKeysAdminFacade, useValue: facade }],
        },
      })
      .compileComponents();
  });

  function panel(fixture: ComponentFixture<StudentKeysPageComponent>): PanelStub {
    return fixture.debugElement.query(By.directive(PanelStub)).componentInstance as PanelStub;
  }

  it('loads the data and gives the view to the shared panel', () => {
    facade.view.set(view);
    const fixture = TestBed.createComponent(StudentKeysPageComponent);
    fixture.detectChanges();

    expect(facade.load).toHaveBeenCalledOnce();
    expect(panel(fixture).view()).toEqual(view);
  });

  it('connects every panel output to the facade', () => {
    facade.view.set(view);
    const fixture = TestBed.createComponent(StudentKeysPageComponent);
    fixture.detectChanges();
    const stub = panel(fixture);

    stub.mainToggled.emit(true);
    stub.fallbackChanged.emit('STUDENT_ONLY');
    stub.providerSelected.emit('openai');
    stub.providerToggled.emit({ provider: 'openai', enabled: true });
    stub.modelToggled.emit({ deploymentId: 'dep-1', enabled: false });
    stub.modelMoved.emit({ deploymentId: 'dep-1', direction: 1 });
    stub.acceptanceChanged.emit({ deploymentId: 'dep-1', accepted: true });
    stub.probeChanged.emit({ deploymentId: 'dep-1', probeMode: 'CHAT_1_TOKEN' });
    stub.catalogAdd.emit('gpt-5.6-luna');
    stub.catalogRemove.emit('dep-1');
    stub.catalogProviderAdded.emit({ knownId: 'groq' });
    stub.catalogProviderRemoved.emit('p-1');
    stub.catalogModelAdded.emit({ provider: 'acme-1', modelId: 'm-1', acceptRetention: true });
    stub.teachersCanAddChanged.emit(true);
    stub.retry.emit();

    expect(facade.mainToggled).toHaveBeenCalledWith(true);
    expect(facade.fallbackChanged).toHaveBeenCalledOnce();
    expect(facade.selectProvider).toHaveBeenCalledWith('openai');
    expect(facade.providerToggled).toHaveBeenCalledWith({ provider: 'openai', enabled: true });
    expect(facade.modelToggled).toHaveBeenCalledWith({ deploymentId: 'dep-1', enabled: false });
    expect(facade.modelMoved).toHaveBeenCalledWith({ deploymentId: 'dep-1', direction: 1 });
    expect(facade.acceptanceChanged).toHaveBeenCalledWith({
      deploymentId: 'dep-1',
      accepted: true,
    });
    expect(facade.probeChanged).toHaveBeenCalledWith({
      deploymentId: 'dep-1',
      probeMode: 'CHAT_1_TOKEN',
    });
    expect(facade.catalogAdd).toHaveBeenCalledWith('gpt-5.6-luna');
    expect(facade.catalogRemove).toHaveBeenCalledWith('dep-1');
    expect(facade.providerAdded).toHaveBeenCalledWith({ knownId: 'groq' });
    expect(facade.providerRemoved).toHaveBeenCalledWith('p-1');
    expect(facade.modelAdded).toHaveBeenCalledWith({
      provider: 'acme-1',
      modelId: 'm-1',
      acceptRetention: true,
    });
    expect(facade.teachersCanAddChanged).toHaveBeenCalledWith(true);
    expect(facade.retry).toHaveBeenCalledOnce();
  });

  it('keeps a skeleton while the first load runs', () => {
    facade.loading.set(true);
    const fixture = TestBed.createComponent(StudentKeysPageComponent);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('app-student-keys-panel')).toBeNull();
  });

  it('shows the shared error state with retry when there is no view yet', () => {
    facade.error.set('No pudimos leer las keys');
    const fixture = TestBed.createComponent(StudentKeysPageComponent);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const state = host.querySelector('app-error-state');
    expect(state).not.toBeNull();
    expect(state?.textContent).toContain('No pudimos leer las keys');
    state?.querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(facade.retry).toHaveBeenCalledOnce();
  });
});

describe('StudentKeysPageComponent with the real panel', () => {
  const settings: StudentKeysSettings = {
    enabled: false,
    locked: false,
    lockedReason: null,
    disabledReason: null,
    updatedAt: '2026-11-19T10:00:00Z',
    updatedBy: 'Ana Admin',
    teachersCanAdd: false,
  };
  let saveSettings: Subject<StudentKeysSettings>;

  beforeEach(async () => {
    saveSettings = new Subject<StudentKeysSettings>();
    await TestBed.configureTestingModule({
      imports: [StudentKeysPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
        {
          provide: StudentKeysAdminService,
          useValue: {
            settings: (): Observable<StudentKeysSettings> => of(settings),
            providers: (): Observable<never[]> => of([]),
            models: (): Observable<never[]> => of([]),
            byokProviders: (): Observable<{ known: never[]; providers: never[] }> =>
              of({ known: [], providers: [] }),
            saveSettings: (): Observable<StudentKeysSettings> => saveSettings,
          },
        },
      ],
    }).compileComponents();
  });

  it('puts the main switch back off when saving it fails', async () => {
    const fixture = TestBed.createComponent(StudentKeysPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-switch input',
    );
    expect(input?.checked).toBe(false);

    input?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(input?.checked).toBe(true);

    saveSettings.error(new Error('offline'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(input?.checked).toBe(false);
  });
});
