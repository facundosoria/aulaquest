import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  PracticalEnvironment,
  PracticalEnvironmentService,
} from '../../../challenges/practical-challenges/data-access/practical-environment.service';
import { DesktopSetupPageComponent } from './desktop-setup-page.component';

describe('DesktopSetupPageComponent', () => {
  const openCommands = {
    windows: `irm 'https://host/assessment/launch/open.ps1?lang=ES' | iex`,
    linux: `curl -fsSL 'https://host/assessment/launch/open.sh?lang=ES' | bash`,
  };
  const installCommands = {
    windows: `irm 'https://host/assessment/launch/install.ps1?lang=ES' | iex`,
    linux: `curl -fsSL 'https://host/assessment/launch/install.sh?lang=ES' | bash`,
  };
  const requirements = {
    minimum: { ramGb: 8, diskGb: 4, cpuCores: 2 },
    recommended: { ramGb: 16, diskGb: 15, cpuCores: 4 },
    dockerVersion: '24.0',
    windowsBuild: 19044,
  };

  let fixture: ComponentFixture<DesktopSetupPageComponent>;
  let value: ReturnType<typeof signal<PracticalEnvironment | undefined>>;
  let error: ReturnType<typeof signal<unknown>>;
  let navigateByUrl: ReturnType<typeof vi.fn>;
  let reload: ReturnType<typeof vi.fn>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const byTestId = (id: string): HTMLElement | null =>
    host().querySelector<HTMLElement>(`[data-testid="${id}"]`);

  const render = (): void => {
    fixture = TestBed.createComponent(DesktopSetupPageComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    value = signal<PracticalEnvironment | undefined>({
      imageRef: null,
      requirements,
      installCommands,
      openCommands,
    });
    error = signal<unknown>(undefined);
    navigateByUrl = vi.fn(() => Promise.resolve(true));
    reload = vi.fn();
    TestBed.configureTestingModule({
      imports: [DesktopSetupPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: { navigateByUrl } },
        {
          provide: PracticalEnvironmentService,
          useValue: {
            environment: { value, hasValue: (): boolean => value() !== undefined, error },
            reload,
          },
        },
      ],
    });
  });

  it('explains the setup without inventing a size and shows the update note', () => {
    render();

    expect(byTestId('desktop-setup-size')?.textContent).toContain('cuánto ocupa');
    expect(byTestId('desktop-setup-update-note')?.textContent).toContain('actualizá la app');
  });

  it('shows the requirements of the endpoint', () => {
    render();

    expect(byTestId('desktop-setup-requirements')?.textContent).toContain('16 GB');
  });

  it('shows the open command, never the install (pairing) one, and switches to Linux', () => {
    render();

    const shown = (): string => byTestId('desktop-setup-command')?.textContent ?? '';
    const tab = Array.from(host().querySelectorAll<HTMLElement>('[role="tab"], button')).find(
      element => element.textContent?.trim() === 'Linux',
    );
    tab?.click();
    fixture.detectChanges();

    expect(shown()).toContain('open.');
    expect(shown()).not.toContain('install.');
  });

  it('says "not available yet" when the backend sends no open commands, without a command', () => {
    value.set({ imageRef: null, requirements, installCommands });
    render();

    expect(byTestId('desktop-setup-unavailable')?.textContent).toContain('Todavía no disponible');
    expect(byTestId('desktop-setup-command')).toBeNull();
    expect(host().textContent).not.toContain('install.');
  });

  it('reads a 404 as not available yet and any other failure as an error with retry', () => {
    value.set(undefined);
    error.set(new HttpErrorResponse({ status: 404 }));
    render();
    expect(byTestId('desktop-setup-unavailable')).not.toBeNull();

    error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(byTestId('desktop-setup-error')).not.toBeNull();
  });

  it('goes back to the course it was opened from', () => {
    render();
    fixture.componentRef.setInput('courseId', 'c1');

    byTestId('desktop-setup-done')?.querySelector('button')?.click();

    expect(navigateByUrl).toHaveBeenCalledWith('/courses/c1/general');
  });

  it('encodes the course, so an odd id never changes the route', () => {
    render();
    fixture.componentRef.setInput('courseId', '../admin');

    byTestId('desktop-setup-skip')?.querySelector('button')?.click();

    expect(navigateByUrl).toHaveBeenCalledWith('/courses/..%2Fadmin/general');
  });

  it('goes to the dashboard when no course came with it', () => {
    render();

    byTestId('desktop-setup-skip')?.querySelector('button')?.click();

    expect(navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });

  it('goes to the dashboard with both "Omitir" and "Ya terminé"', () => {
    render();

    byTestId('desktop-setup-skip')?.querySelector('button')?.click();
    byTestId('desktop-setup-done')?.querySelector('button')?.click();

    expect(navigateByUrl).toHaveBeenCalledTimes(2);
    expect(navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });
});
