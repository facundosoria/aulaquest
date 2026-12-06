import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { ConsumptionProblem } from '../../data-access/consumption-error';
import { ConsumptionStateComponent } from './consumption-state.component';

const NO_EXTENSIONS = {
  retryAfterSeconds: null,
  minimumUsd: null,
  availableUsd: null,
  parameter: null,
};

/** Host that projects data into the state, as a screen does. */
@Component({
  standalone: true,
  imports: [ConsumptionStateComponent],
  template: `
    <app-consumption-state
      [loading]="loading()"
      [problem]="problem()"
      [empty]="empty()"
      (retry)="retries = retries + 1"
    >
      <p class="data">Datos del consumo</p>
      <a stateAction class="way-out" href="/admin/ai-consumption/domains">Volver a Dominios</a>
    </app-consumption-state>
  `,
})
class HostComponent {
  readonly loading = signal(false);
  readonly problem = signal<ConsumptionProblem | null>(null);
  readonly empty = signal(false);
  retries = 0;
}

describe('ConsumptionStateComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HostComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.componentInstance;
  });

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const retryButton = (): HTMLButtonElement | null => element().querySelector('[action] button');

  it('shows the projected data when it is loaded and not empty', () => {
    fixture.detectChanges();

    expect(element().querySelector('.data')).not.toBeNull();
  });

  it('announces the loading state instead of the data', () => {
    host.loading.set(true);
    fixture.detectChanges();

    expect(element().querySelector('[role="status"]')).not.toBeNull();
    expect(element().querySelector('.data')).toBeNull();
  });

  it('shows the empty state instead of the data', () => {
    host.empty.set(true);
    fixture.detectChanges();

    expect(element().textContent).toContain('No hay consumo para mostrar');
    expect(element().querySelector('.data')).toBeNull();
  });

  it('announces a 503 with its message and how long to wait', () => {
    host.problem.set({
      ...NO_EXTENSIONS,
      status: 503,
      code: 'dependency_unavailable',
      retryAfterSeconds: 30,
    });
    fixture.detectChanges();

    const alert = element().querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('El servicio de IA no responde');
    expect(alert?.textContent).toContain('Podés reintentar en 30 segundos');
    expect(element().querySelector('.data')).toBeNull();
  });

  describe('retry after the time the service asks to wait', () => {
    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    it('keeps the retry disabled until retry_after has passed, then enables it', () => {
      host.problem.set({
        ...NO_EXTENSIONS,
        status: 503,
        code: 'dependency_unavailable',
        retryAfterSeconds: 30,
      });
      fixture.detectChanges();
      expect(retryButton()?.disabled).toBe(true);

      vi.advanceTimersByTime(29_999);
      fixture.detectChanges();
      expect(retryButton()?.disabled).toBe(true);

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(retryButton()?.disabled).toBe(false);
      expect(element().textContent).not.toContain('Podés reintentar en');

      retryButton()?.click();
      expect(host.retries).toBe(1);
    });
  });

  it('enables the retry at once when the service does not say how long to wait', () => {
    host.problem.set({ ...NO_EXTENSIONS, status: 503, code: 'dependency_unavailable' });
    fixture.detectChanges();

    expect(retryButton()?.disabled).toBe(false);
    expect(element().textContent).not.toContain('Podés reintentar en');
    retryButton()?.click();
    expect(host.retries).toBe(1);
  });

  it('offers a retry when the request got no answer', () => {
    host.problem.set({ ...NO_EXTENSIONS, status: 0, code: null });
    fixture.detectChanges();

    expect(retryButton()).not.toBeNull();
  });

  it('does not offer a retry that cannot work, such as a missing role', () => {
    host.problem.set({ ...NO_EXTENSIONS, status: 403, code: 'forbidden' });
    fixture.detectChanges();

    expect(element().textContent).toContain('No tenés permisos');
    expect(retryButton()).toBeNull();
  });

  it('names the lowest amount accepted, written in the locale', () => {
    host.problem.set({
      ...NO_EXTENSIONS,
      status: 422,
      code: 'invalid_amount',
      minimumUsd: '3.2500',
    });
    fixture.detectChanges();

    expect(element().textContent).toContain('no puede ser menor a US$ 3,25');
    expect(element().textContent).toContain('No se pudo cargar el consumo');
  });

  it('titles a denied access apart from a load that failed', () => {
    host.problem.set({ ...NO_EXTENSIONS, status: 403, code: 'forbidden' });
    fixture.detectChanges();

    expect(element().textContent).toContain('No tenés acceso al consumo de IA');
    expect(element().textContent).not.toContain('No se pudo cargar el consumo');
  });

  it('offers the way out the screen projects, next to the error', () => {
    host.problem.set({ ...NO_EXTENSIONS, status: 404, code: 'not_found' });
    fixture.detectChanges();

    expect(element().querySelector('[action] .way-out')?.textContent).toContain(
      'Volver a Dominios',
    );
  });

  it('keeps the way out hidden while there is no failure', () => {
    fixture.detectChanges();

    expect(element().querySelector('.way-out')).toBeNull();
    expect(element().querySelector('.data')).not.toBeNull();
  });

  it('gives the failure priority over the empty state', () => {
    host.empty.set(true);
    host.problem.set({ ...NO_EXTENSIONS, status: 404, code: 'not_found' });
    fixture.detectChanges();

    expect(element().querySelector('[role="alert"]')).not.toBeNull();
    expect(element().textContent).not.toContain('No hay consumo para mostrar');
  });
});
