import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { PairingCode, WorkspaceStatus } from '../../data-access/assessment-pairing.models';
import { LaunchState } from '../../data-access/launch-state';
import { LaunchSoundsService } from '../../data-access/launch-sounds.service';

import { LaunchWizardComponent } from './launch-wizard.component';

const INSTALL = "curl -fsSL 'https://x.test/install-vm.sh' | sh";

/** A page that projects its own statement and failure into the wizard. */
@Component({
  imports: [LaunchWizardComponent],
  template: `
    <app-launch-wizard
      [phase]="phase()"
      state="preparing"
      [resumeStage]="resume()"
      [pendingFailed]="failed()"
      (stageChange)="stages.push($event)"
    >
      <p wizardStatement data-testid="own-statement">Consigna del profesor</p>
      <p wizardPending data-testid="own-failure">No pudimos abrir el intento</p>
    </app-launch-wizard>
  `,
})
class HostComponent {
  readonly phase = signal<'preparing' | 'attempt'>('preparing');
  readonly resume = signal<number | null>(null);
  readonly failed = signal(false);
  readonly stages: number[] = [];
}

const CODE: PairingCode = {
  code: '7KQX-M2XP',
  expiresAt: '2999-01-01T00:00:00Z',
  launchUri: 'tpi-assessment-vm://pair?code=7KQX-M2XP',
  windowsLaunchCommand: "irm 'https://x.test/run.ps1?code=7KQX-M2XP' | iex",
  unixLaunchCommand: "curl -fsSL 'https://x.test/run.sh?code=7KQX-M2XP' | sh",
};

describe('LaunchWizardComponent', () => {
  let sounds: {
    play: ReturnType<typeof vi.fn>;
    enabled: ReturnType<typeof signal<boolean>>;
    setEnabled: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    vi.useFakeTimers();
    const enabled = signal(true);
    sounds = {
      play: vi.fn(),
      enabled,
      setEnabled: vi.fn((next: boolean) => enabled.set(next)),
    };
    TestBed.configureTestingModule({
      imports: [LaunchWizardComponent],
      providers: [provideSpanishI18n(), { provide: LaunchSoundsService, useValue: sounds }],
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  function render(
    state: LaunchState,
    options: { repo?: WorkspaceStatus | null; code?: PairingCode | null; platform?: string } = {},
  ): ComponentFixture<LaunchWizardComponent> {
    const fixture = TestBed.createComponent(LaunchWizardComponent);
    fixture.componentRef.setInput(
      'selectedOs',
      options.platform === 'MacIntel' ? 'macos' : 'windows',
    );
    fixture.componentInstance.osChange.subscribe(os =>
      fixture.componentRef.setInput('selectedOs', os),
    );
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('repoStatus', options.repo ?? null);
    fixture.componentRef.setInput('code', options.code ?? null);
    fixture.componentRef.setInput('statement', 'Resolvé el problema.');
    fixture.componentRef.setInput('macosInstallCommand', INSTALL);
    fixture.componentRef.setInput('canRequest', true);
    fixture.detectChanges();
    return fixture;
  }

  function el(fixture: ComponentFixture<LaunchWizardComponent>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(fixture: ComponentFixture<LaunchWizardComponent>): string {
    return el(fixture).textContent ?? '';
  }

  function press(fixture: ComponentFixture<LaunchWizardComponent>, testId: string): void {
    const host = el(fixture).querySelector<HTMLElement>(`[data-testid="${testId}"]`);
    (host?.tagName === 'BUTTON' ? host : host?.querySelector('button'))?.click();
    fixture.detectChanges();
  }

  function pickOs(fixture: ComponentFixture<LaunchWizardComponent>, index: number): void {
    el(fixture)
      .querySelectorAll<HTMLButtonElement>('[data-testid="wizard-os"] button')
      [index]?.click();
    fixture.detectChanges();
  }

  it('labels the completed stage in Spanish while keeping the chosen stage name', () => {
    const fixture = render('empty');
    press(fixture, 'level-2');

    expect(text(fixture)).toContain('ETAPA 1');
    expect(text(fixture)).toContain('Superado');
    expect(text(fixture)).not.toContain('Clear');
  });

  it('shows the cached introduction statement while loading or failed on stage 1', () => {
    const fixture = render('empty');
    fixture.componentRef.setInput('loading', true);
    fixture.componentRef.setInput('failed', true);
    fixture.componentRef.setInput('introStatement', '<p>Consigna del profesor</p>');
    fixture.detectChanges();

    expect(el(fixture).querySelector('[data-testid="wizard-assignment"]')).not.toBeNull();
    expect(el(fixture).querySelector('[data-testid="wizard-loading"]')).toBeNull();
    expect(el(fixture).querySelector('[data-testid="wizard-detail-failed"]')).toBeNull();

    fixture.componentRef.setInput('introStatement', null);
    fixture.detectChanges();
    expect(el(fixture).querySelector('[data-testid="wizard-loading"]')).not.toBeNull();
  });

  it('renders 2 stages (Stage 1 statement -> Stage 2 connect) and walks between them', () => {
    const fixture = render('empty');
    expect(text(fixture)).toContain('Resolvé el problema.');
    expect(el(fixture).querySelector('.wz')?.getAttribute('data-step')).toBe('1');
    expect(el(fixture).querySelectorAll('.ws')).toHaveLength(2);
    expect(el(fixture).querySelector('[data-testid="level-1"]')?.classList).toContain('cur');
    expect(el(fixture).querySelector('[data-testid="wizard-next"]')?.textContent).toContain(
      'Comenzar',
    );

    press(fixture, 'wizard-next');
    expect(el(fixture).querySelector('.wz')?.getAttribute('data-step')).toBe('2');
    expect(el(fixture).querySelector('[data-testid="level-1"]')?.classList).toContain('done');
    expect(el(fixture).querySelector('[data-testid="level-2"]')?.classList).toContain('spin');
    expect(el(fixture).querySelector('[data-testid="request-command"]')).not.toBeNull();
    const next = el(fixture).querySelector<HTMLButtonElement>('[data-testid="wizard-next"] button');
    expect(next?.disabled).toBe(true);
  });

  it('moves directly to Stage 2 from its hexagon', () => {
    const fixture = render('empty');
    press(fixture, 'level-2');

    expect(el(fixture).querySelector('[data-testid="level-2"]')?.getAttribute('aria-current')).toBe(
      'step',
    );
    expect(text(fixture)).toContain('Esperando que la app se conecte');
  });

  it('lands on Stage 2 when the student already has a code or a connected app', () => {
    for (const state of ['live', 'expired', 'connected', 'closed'] as const) {
      const fixture = render(state, { code: CODE });
      expect(el(fixture).querySelector('.wz')?.getAttribute('data-step')).toBe('2');
      fixture.destroy();
    }
  });

  it('opens the requirements drawer with OS requirements, diagnostics and official links', () => {
    const fixture = render('empty');
    press(fixture, 'wizard-next');
    press(fixture, 'wizard-requirements');

    expect(el(fixture).querySelector('[data-testid="requirements-drawer"]')).not.toBeNull();
    expect(text(fixture)).toContain('wsl --version');

    pickOs(fixture, 1);
    expect(text(fixture)).toContain('macOS 13 (Ventura)');
    expect(text(fixture)).toContain('sw_vers -productVersion');
    expect(text(fixture)).not.toContain('wsl --version');

    pickOs(fixture, 2);
    expect(text(fixture)).toContain('echo $DISPLAY');
  });

  it('shows the macOS install command directly on Stage 2 and reports when unpublished', () => {
    const fixture = render('empty', { platform: 'MacIntel' });
    press(fixture, 'wizard-next');
    expect(el(fixture).querySelector('[data-testid="pull-command"]')?.textContent).toContain(
      INSTALL,
    );

    fixture.componentRef.setInput('macosInstallCommand', null);
    fixture.detectChanges();
    expect(el(fixture).querySelector('[data-testid="pull-command"]')).toBeNull();
    expect(el(fixture).querySelector('[data-testid="no-download"]')).not.toBeNull();
  });

  it('allows pairing while the repository is being prepared', () => {
    const fixture = render('empty', { repo: 'PROVISIONING' });
    press(fixture, 'level-2');
    const generate = el(fixture).querySelector<HTMLButtonElement>(
      '[data-testid="request-command"] button',
    );
    expect(generate?.disabled).toBe(false);

    fixture.componentRef.setInput('repoStatus', 'READY');
    fixture.detectChanges();
    expect(generate?.disabled).toBe(false);
  });

  it('shows the code with the full-width command on Windows', () => {
    const fixture = render('live', { code: CODE });

    expect(el(fixture).querySelector('[data-testid="pairing-code"]')?.textContent).toContain(
      '7KQX-M2XP',
    );
    expect(el(fixture).querySelector('[data-testid="launch-command"]')?.textContent).toContain(
      'run.ps1',
    );
    expect(el(fixture).querySelector('[data-testid="open-app"]')).toBeNull();
  });

  it('opens the app with the code on macOS, with the ready sound', () => {
    const fixture = render('live', { code: CODE, platform: 'MacIntel' });
    const assign = vi.fn();
    vi.spyOn(window, 'location', 'get').mockReturnValue({ assign } as unknown as Location);

    expect(el(fixture).querySelector('[data-testid="launch-command"]')).toBeNull();
    press(fixture, 'open-app');

    expect(assign).toHaveBeenCalledWith(CODE.launchUri);
    expect(sounds.play).toHaveBeenCalledWith('ready');
  });

  it('toggles wizard sounds from the header mute button', () => {
    const fixture = render('empty');
    expect(sounds.enabled()).toBe(true);

    press(fixture, 'wizard-sound');
    expect(sounds.setEnabled).toHaveBeenCalledWith(false);
    expect(sounds.enabled()).toBe(false);
    expect(sounds.play).not.toHaveBeenCalled();

    press(fixture, 'wizard-sound');
    expect(sounds.setEnabled).toHaveBeenCalledWith(true);
    expect(sounds.enabled()).toBe(true);
  });

  it('renders the connected state with 3 next steps and recovery action', () => {
    const fixture = render('connected', { code: CODE });

    expect(el(fixture).querySelector('[data-testid="app-linked"]')).not.toBeNull();
    expect(el(fixture).querySelector('[data-testid="waiting"]')).toBeNull();
    expect(text(fixture)).toContain('App vinculada correctamente');
    expect(text(fixture)).toContain('Cerré la app: código nuevo');
  });

  it('shows the forge bar and phrase while the repository is being created', () => {
    const fixture = render('empty', { repo: 'PROVISIONING' });
    expect(el(fixture).querySelector('[data-testid="forge-phrase"]')?.textContent?.trim()).not.toBe(
      '',
    );
    expect(el(fixture).querySelector('[data-testid="forge-bar"]')).not.toBeNull();
    expect(el(fixture).querySelector('[data-testid="repo-chip"]')?.textContent).toContain(
      'Creando',
    );

    fixture.componentRef.setInput('repoStatus', 'READY');
    fixture.detectChanges();
    expect(el(fixture).querySelector('[data-testid="forge-phrase"]')?.textContent).toContain(
      'La aventura puede empezar',
    );

    vi.advanceTimersByTime(4_500);
    fixture.detectChanges();
    expect(el(fixture).querySelector('[data-testid="forge-bar"]')).toBeNull();
    expect(el(fixture).querySelector('[data-testid="repo-chip"]')?.textContent).toContain('Listo');
  });

  it('clicks on every button the student presses and never on its own', () => {
    const fixture = render('empty', { repo: 'PROVISIONING' });
    expect(sounds.play).not.toHaveBeenCalled();

    press(fixture, 'wizard-next');
    expect(sounds.play).toHaveBeenLastCalledWith('tab');
    pickOs(fixture, 1);
    expect(sounds.play).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(60_000);
    expect(sounds.play).toHaveBeenCalledTimes(2);
  });

  it('keeps the full docker run inside the Help drawer for Windows/Linux and omits it on macOS', () => {
    const fixture = render('live', { code: { ...CODE, desktopImageRef: 'x' } });
    fixture.componentRef.setInput('runCommand', { ok: true, value: 'docker run --rm app' });
    fixture.componentRef.setInput('selectedOs', 'linux');
    fixture.detectChanges();

    expect(el(fixture).querySelector('[data-testid="full-command"]')).toBeNull();
    press(fixture, 'wizard-help');
    expect(el(fixture).querySelector('[data-testid="full-command"]')?.textContent).toContain(
      'docker run --rm app',
    );

    fixture.componentRef.setInput('selectedOs', 'macos');
    fixture.detectChanges();
    expect(el(fixture).querySelector('[data-testid="full-command"]')).toBeNull();
  });

  it('falls back to the unix one-liner on Windows when only that one exists', () => {
    const fixture = render('live', { code: { ...CODE, windowsLaunchCommand: null } });

    expect(el(fixture).querySelector('[data-testid="launch-command"]')?.textContent).toContain(
      'run.sh',
    );
    expect(el(fixture).querySelector('[data-testid="short-fallback-note"]')).not.toBeNull();
  });

  it('keeps the generate button off and says why while the attempt is not active yet', () => {
    const fixture = render('empty');
    press(fixture, 'level-2');
    const generate = (): HTMLButtonElement | null =>
      el(fixture).querySelector<HTMLButtonElement>('[data-testid="request-command"] button');
    expect(generate()?.disabled).toBe(false);
    expect(el(fixture).querySelector('[data-testid="wait-activation"]')).toBeNull();

    fixture.componentRef.setInput('waitingForActivation', true);
    fixture.detectChanges();
    expect(generate()?.disabled).toBe(true);
    expect(el(fixture).querySelector('[data-testid="wait-activation"]')?.textContent).toContain(
      'Esperá a que el intento esté listo',
    );
  });

  it('hides the docker run with a spent code from Help once the app connected or the code expired', () => {
    const fixture = render('live', { code: { ...CODE, desktopImageRef: 'x' } });
    fixture.componentRef.setInput('runCommand', { ok: true, value: 'docker run --rm app' });
    fixture.componentRef.setInput('selectedOs', 'linux');
    fixture.detectChanges();
    press(fixture, 'wizard-help');
    expect(el(fixture).querySelector('[data-testid="full-command"]')).not.toBeNull();

    for (const state of ['connected', 'expired'] as const) {
      fixture.componentRef.setInput('state', state);
      fixture.detectChanges();
      expect(el(fixture).querySelector('[data-testid="full-command"]')).toBeNull();
    }
  });

  it('exposes the mute toggle as a pressed button and swaps its icon', () => {
    const fixture = render('empty');
    const button = (): HTMLButtonElement | null =>
      el(fixture).querySelector<HTMLButtonElement>('[data-testid="wizard-sound"] button');
    const icon = (): string | undefined =>
      el(fixture).querySelector('[data-testid="wizard-sound"] generic-icon')?.innerHTML;
    expect(button()?.getAttribute('aria-pressed')).toBe('false');
    const unmuted = icon();

    press(fixture, 'wizard-sound');
    expect(button()?.getAttribute('aria-pressed')).toBe('true');
    expect(icon()).not.toBe(unmuted);
  });

  describe('copying', () => {
    async function settle(fixture: ComponentFixture<LaunchWizardComponent>): Promise<void> {
      await Promise.resolve();
      await Promise.resolve();
      fixture.detectChanges();
    }

    function stubClipboard(writeText: () => Promise<void>): ReturnType<typeof vi.fn> {
      const spy = vi.fn(writeText);
      Object.defineProperty(window.navigator, 'clipboard', {
        value: { writeText: spy },
        configurable: true,
      });
      return spy;
    }

    it('says "Copiado" only after the clipboard accepted the text, then goes back', async () => {
      const write = stubClipboard(() => Promise.resolve());
      const fixture = render('live', { code: CODE });
      press(fixture, 'copy-code');
      await settle(fixture);

      expect(write).toHaveBeenCalledWith('7KQX-M2XP');
      expect(el(fixture).querySelector('[data-testid="copy-code"]')?.textContent).toContain(
        'Copiado',
      );

      vi.advanceTimersByTime(5000);
      fixture.detectChanges();
      expect(el(fixture).querySelector('[data-testid="copy-code"]')?.textContent).toContain(
        'Copiar código',
      );
    });

    it('does not say "Copiado" when the clipboard refuses the text', async () => {
      stubClipboard(() => Promise.reject(new Error('denied')));
      const fixture = render('live', { code: CODE });
      press(fixture, 'copy-code');
      await settle(fixture);

      expect(el(fixture).querySelector('[data-testid="copy-code"]')?.textContent).toContain(
        'Copiar código',
      );
    });

    it('forgets the copied mark when another code is requested', async () => {
      stubClipboard(() => Promise.resolve());
      const fixture = render('live', { code: CODE });
      press(fixture, 'copy-code');
      await settle(fixture);
      expect(text(fixture)).toContain('Copiado');

      press(fixture, 'request-another');
      expect(text(fixture)).not.toContain('Copiado');
    });
  });

  it('moves the focus into the new drawer content when switching Help to Requirements', () => {
    const fixture = render('empty');
    press(fixture, 'wizard-next');
    press(fixture, 'wizard-help');
    el(fixture).querySelector<HTMLElement>('.drawer-help')?.focus();
    const link = el(fixture).querySelector<HTMLElement>(
      '[data-testid="cant-open-help"], .drawer-help button',
    );
    expect(el(fixture).querySelector('.drawer-help')).not.toBeNull();
    link?.focus();

    press(fixture, 'wizard-requirements');
    fixture.detectChanges();

    expect(document.activeElement).toBe(
      el(fixture).querySelector('[data-testid="requirements-drawer"]'),
    );
  });

  it('lists the official links of each system in the requirements drawer', () => {
    const fixture = render('empty');
    press(fixture, 'wizard-next');
    press(fixture, 'wizard-requirements');

    const links = Array.from(
      el(fixture).querySelectorAll<HTMLAnchorElement>('[data-testid="requirements-drawer"] a'),
    );
    expect(links.length).toBeGreaterThan(0);
    for (const link of links) {
      expect(link.getAttribute('href')).toMatch(/^https:\/\//);
    }
  });

  describe('phases of the flow', () => {
    function host(
      phase: 'preparing',
      resume: number | null = null,
    ): ComponentFixture<HostComponent> {
      vi.spyOn(window.navigator, 'platform', 'get').mockReturnValue('Win32');
      vi.spyOn(window.navigator, 'userAgent', 'get').mockReturnValue('Win32');
      const fixture = TestBed.createComponent(HostComponent);
      fixture.componentInstance.phase.set(phase);
      fixture.componentInstance.resume.set(resume);
      fixture.detectChanges();
      return fixture;
    }

    function root(fixture: ComponentFixture<HostComponent>): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }

    it('opens preparing on Stage 1 and reports moving to Stage 2', () => {
      const fixture = host('preparing', 1);
      expect(root(fixture).querySelector('[data-testid="own-statement"]')).not.toBeNull();

      root(fixture)
        .querySelector<HTMLElement>('[data-testid="wizard-next"]')
        ?.querySelector('button')
        ?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.stages).toEqual([2]);
    });

    it('waits for the attempt on Stage 2 instead of offering a code', () => {
      const fixture = host('preparing', 2);

      expect(root(fixture).querySelector('[data-testid="link-pending"]')).not.toBeNull();
      expect(root(fixture).querySelector('[data-testid="request-command"]')).toBeNull();
      expect(root(fixture).querySelector('[data-testid="own-failure"]')).toBeNull();
    });

    it('clamps a saved stage that is out of range to the stages the wizard has', () => {
      const fixture = host('preparing', 9);
      expect(root(fixture).querySelector('.wz')?.getAttribute('data-step')).toBe('2');

      const low = host('preparing', 0);
      expect(root(low).querySelector('.wz')?.getAttribute('data-step')).toBe('1');
    });

    it('takes the student to Stage 2 to see why the attempt was refused', () => {
      const fixture = host('preparing', 1);
      fixture.componentInstance.failed.set(true);
      fixture.detectChanges();

      expect(root(fixture).querySelector('.wz')?.getAttribute('data-step')).toBe('2');
      expect(root(fixture).querySelector('[data-testid="own-failure"]')).not.toBeNull();
      expect(root(fixture).querySelector('[data-testid="link-pending"]')).toBeNull();
    });
  });
});
