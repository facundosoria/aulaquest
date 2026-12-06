import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  PracticalEnvironment,
  PracticalEnvironmentService,
} from '../../data-access/practical-environment.service';
import { PracticalEnvironmentModalComponent } from './practical-environment-modal.component';

describe('PracticalEnvironmentModalComponent', () => {
  const pinnedImage = `registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5`;
  const installCommands = {
    windows: `irm 'https://host/api/practical-challenge/public/assessment/launch/install.ps1?lang=ES' | iex`,
    linux: `curl -fsSL 'https://host/api/practical-challenge/public/assessment/launch/install.sh?lang=ES' | bash`,
  };
  const requirements = {
    minimum: { ramGb: 8, diskGb: 4, cpuCores: 2 },
    recommended: { ramGb: 16, diskGb: 15, cpuCores: 4 },
    dockerVersion: '24.0',
    windowsBuild: 19044,
  };

  let fixture: ComponentFixture<PracticalEnvironmentModalComponent>;
  let value: ReturnType<typeof signal<PracticalEnvironment | undefined>>;
  let error: ReturnType<typeof signal<unknown>>;
  let stub: Record<string, unknown>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (): void => {
    fixture = TestBed.createComponent(PracticalEnvironmentModalComponent);
    fixture.detectChanges();
  };

  const clickTab = (label: string): void => {
    const tab = Array.from(host().querySelectorAll<HTMLButtonElement>('[role="tab"]')).find(
      element => element.textContent?.trim() === label,
    );
    tab?.click();
    fixture.detectChanges();
  };

  beforeEach(() => {
    value = signal<PracticalEnvironment | undefined>({ imageRef: pinnedImage });
    error = signal<unknown>(undefined);
    stub = {
      environment: {
        value,
        hasValue: (): boolean => value() !== undefined,
        isLoading: signal(false),
        error,
        reload: vi.fn<() => void>(),
      },
      reload: vi.fn<() => void>(),
    };
    TestBed.configureTestingModule({
      imports: [PracticalEnvironmentModalComponent],
      providers: [provideSpanishI18n(), { provide: PracticalEnvironmentService, useValue: stub }],
    });
  });

  it('offers the docker pull of the pinned image, with its version and the Docker prerequisite', () => {
    render();

    expect(host().textContent).toContain('docker pull');
    expect(host().textContent).toContain(pinnedImage);
    expect(host().textContent).toContain('Docker Desktop');
    expect(host().textContent).toContain('sha256:0123456789ab…');
    expect(host().querySelector('generic-code-block')).not.toBeNull();
  });

  it('shows the install command of the system on screen when the backend serves it', () => {
    value.set({ imageRef: pinnedImage, installCommands });
    render();

    expect(host().textContent).toContain('install.ps1?lang=ES');
    expect(host().textContent).not.toContain('docker pull');

    clickTab('Linux');

    expect(host().textContent).toContain('install.sh?lang=ES');
    expect(host().textContent).not.toContain('docker pull');
  });

  it('falls back to the docker pull when the backend does not send install commands', () => {
    render();

    expect(host().textContent).toContain('docker pull');
    expect(host().textContent).not.toContain('install.ps1');
    expect(host().textContent).not.toContain('APP-E04');
  });

  it('explains each system with its own prerequisites', () => {
    render();

    clickTab('macOS');

    expect(host().textContent).toContain('Apple Silicon');
    expect(host().textContent).toContain('docker pull');
    expect(host().textContent).toContain(pinnedImage);
  });

  it('shows the requirements the backend publishes, with its values', () => {
    value.set({ imageRef: pinnedImage, installCommands, requirements });
    render();

    expect(host().textContent).toContain('Memoria RAM');
    expect(host().textContent).toContain('Mínimo 8 GB · recomendado 16 GB');
    expect(host().textContent).toContain('Mínimo 4 GB · recomendado 15 GB');
    expect(host().textContent).toContain('Mínimo 2 · recomendado 4');
    expect(host().textContent).toContain('Docker 24.0 o superior');
    expect(host().textContent).toContain('Windows 10 build 19044 o superior');
    expect(host().textContent).toContain('WSL 2 instalado');
  });

  it('hides the requirements when the backend does not send them', () => {
    render();

    expect(host().textContent).not.toContain('Memoria RAM');
    expect(host().textContent).not.toContain('Software necesario');
  });

  it('lists the frequent errors of each system, not the ones of the other', () => {
    value.set({ imageRef: pinnedImage, installCommands });
    render();

    const windows = host().textContent ?? '';
    expect(windows).toContain('APP-E02');
    expect(windows).toContain('APP-E04');
    expect(windows).toContain('APP-E07');
    expect(windows).toContain('APP-W04');
    expect(windows).not.toContain('APP-W01');
    expect(windows).not.toContain('APP-E05');
    expect(windows).not.toContain('APP-E11');

    clickTab('Linux');

    const linux = host().textContent ?? '';
    expect(linux).toContain('APP-E05');
    expect(linux).toContain('APP-E11');
    expect(linux).not.toContain('APP-E02');
    expect(linux).not.toContain('APP-E07');
  });

  it('picks the OS-specific solution for e03, e04 and e06', () => {
    value.set({ imageRef: pinnedImage, installCommands });
    render();

    const windows = host().textContent ?? '';
    expect(windows).toContain('Docker Desktop con backend WSL 2');
    expect(windows).not.toContain('sudo systemctl start docker');

    clickTab('Linux');

    const linux = host().textContent ?? '';
    expect(linux).toContain('sudo systemctl start docker');
    expect(linux).toContain('Docker Engine: https://docs.docker.com/engine/install/');
    expect(linux).not.toContain('Docker Desktop con backend WSL 2');
  });

  it('shows the warning of the install script with the recommended value of the backend', () => {
    value.set({ imageRef: pinnedImage, installCommands, requirements });
    render();

    expect(host().textContent).toContain(
      'La RAM está por debajo de lo recomendado (16 GB): el IDE funciona, pero puede ir lento.',
    );
    expect(host().textContent).not.toContain('{{');
  });

  it('says the image is not published yet and offers no command', () => {
    value.set({ imageRef: null });
    render();

    expect(host().textContent).toContain('todavía no está publicada');
    expect(host().textContent).not.toContain('docker pull');
  });

  it('shows a skeleton while the environment is being read', () => {
    value.set(undefined);
    render();

    expect(host().querySelector('generic-skeleton')).not.toBeNull();
    expect(host().textContent).not.toContain('docker pull');
  });

  it('does not offer a command for an image that is already on this computer', () => {
    value.set({ imageRef: `sha256:${'0123456789abcdef'.repeat(4)}` });
    render();

    expect(host().textContent).toContain('ya está en esta computadora');
    expect(host().textContent).not.toContain('docker pull');
  });

  it('reads an environment the service does not expose yet as "not published"', () => {
    value.set(undefined);
    error.set(new HttpErrorResponse({ status: 404 }));
    render();

    expect(host().textContent).toContain('todavía no está publicada');
    expect(host().textContent).not.toContain('No pudimos leer el entorno');
  });

  it('explains a failed read and retries it', () => {
    value.set(undefined);
    error.set(new HttpErrorResponse({ status: 503 }));
    render();

    expect(host().textContent).toContain('No pudimos leer el entorno');
    host().querySelector<HTMLButtonElement>('generic-button button')?.click();

    expect(stub['reload'] as ReturnType<typeof vi.fn>).toHaveBeenCalled();
  });
});
