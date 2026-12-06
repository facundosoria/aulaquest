import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { LaunchWizardProgressService } from '../../data-access/launch-wizard-progress.service';
import { PracticalEnvironmentService } from '../../data-access/practical-environment.service';
import { PracticalInstallCommandService } from '../../data-access/practical-install-command.service';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import {
  ChallengeType,
  Difficulty,
  PracticalChallengeDetail,
  ProgrammingLanguage,
} from '../../data-access/practical-challenges.models';
import { PracticalChallengesService } from '../../data-access/practical-challenges.service';
import { provideFakeLanguageCatalog } from '../../data-access/language-catalog-testing';
import { ViewportService } from '../../data-access/viewport.service';
import { AttemptPreparingPageComponent } from './attempt-preparing-page.component';

const IMAGE = `registro.example.invalid/aulaquest/tpi-desktop@sha256:${'0123456789abcdef'.repeat(4)}`;
const INSTALL = "curl -fsSL 'https://x.test/install-vm.sh' | sh";

const CHALLENGE: PracticalChallengeDetail = {
  id: 'chal-1',
  title: 'Suma de números pares',
  statement: 'Escribí sumaPares.',
  difficulty: Difficulty.Basic,
  type: ChallengeType.AlgorithmsWithAutomaticTests,
  language: ProgrammingLanguage.Java,
  repositoryUrl: 'https://example.test/repo',
  versionCommitSha: 'abc',
};

describe('AttemptPreparingPageComponent', () => {
  let fixture: ComponentFixture<AttemptPreparingPageComponent>;
  let handoff: PracticalLaunchHandoff;
  let enableInstallCommand: ReturnType<typeof vi.fn<() => void>>;
  let navigate: MockInstance<Router['navigate']>;
  const isDesktop = signal(true);
  let requested: () => string | undefined;
  let challenge: PracticalChallengeDetail;
  const detailLoading = signal(false);
  let queryParams: Record<string, string>;

  beforeEach(() => {
    enableInstallCommand = vi.fn<() => void>();
    isDesktop.set(true);
    detailLoading.set(false);
    queryParams = { courseId: 'c-1', sectionId: 's-1' };
    challenge = CHALLENGE;
    TestBed.configureTestingModule({
      imports: [AttemptPreparingPageComponent],
      providers: [
        provideSpanishI18n(),
        provideFakeLanguageCatalog(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (k: string): string | null => queryParams[k] ?? null,
              },
            },
          },
        },
        {
          provide: PracticalChallengesService,
          useValue: {
            challengeContextResource: (id: () => string | undefined): HttpResourceRef<unknown> => {
              requested = id;
              return {
                hasValue: () => id() !== undefined && !detailLoading(),
                value: () => (id() === undefined ? undefined : challenge),
                isLoading: () => detailLoading(),
                error: () => undefined,
              } as unknown as HttpResourceRef<unknown>;
            },
          },
        },
        { provide: ViewportService, useValue: { isDesktop } },
        {
          provide: PracticalInstallCommandService,
          useValue: { enable: enableInstallCommand, command: signal<string | null>(INSTALL) },
        },
        {
          provide: PracticalEnvironmentService,
          useValue: {
            environment: { hasValue: () => true, value: () => ({ imageRef: IMAGE }) },
          },
        },
      ],
    });
    handoff = TestBed.inject(PracticalLaunchHandoff);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => fixture?.destroy());

  function render(desafioId = 'chal-1'): void {
    fixture = TestBed.createComponent(AttemptPreparingPageComponent);
    fixture.componentRef.setInput('desafioId', desafioId);
    fixture.detectChanges();
  }

  const query = (selector: string): HTMLElement | null =>
    elementOf(fixture).querySelector(selector);

  /** Presses a button of the wizard by its test id, as the student does. */
  function press(testId: string): void {
    const host = query(`[data-testid="${testId}"]`);
    (host?.tagName === 'BUTTON' ? host : host?.querySelector('button'))?.click();
    fixture.detectChanges();
  }

  it('offers a link back to the unit that opened the challenge', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('app-back-link a')?.getAttribute('href')).toBe('/roadmap/play/c-1/s-1');
    expect(query('app-page app-back-link')).not.toBeNull();
  });

  it('preserves the return URL query and fragment for the unit', () => {
    queryParams['returnUrl'] = '/roadmap/play/c-1/s-1?view=map#challenge-42';
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('app-back-link a')?.getAttribute('href')).toBe(
      '/roadmap/play/c-1/s-1?view=map#challenge-42',
    );
  });

  it('keeps the wizard visible while the challenge type is loading', () => {
    detailLoading.set(true);
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('app-launch-wizard')).not.toBeNull();
    expect(query('generic-page-loading')).toBeNull();
    expect(query('[data-testid="level-1"]')).not.toBeNull();
    expect(query('[data-testid="preparing-inline"]')).not.toBeNull();
    detailLoading.set(false);
    fixture.detectChanges();
    expect(query('app-launch-wizard')).not.toBeNull();
    expect(query('[data-testid="preparing-inline"]')).toBeNull();
  });

  it('switches to the inline waiting state when the loaded type is solved in the browser', () => {
    detailLoading.set(true);
    challenge = { ...CHALLENGE, type: ChallengeType.BugHunting };
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    expect(query('app-launch-wizard')).not.toBeNull();

    detailLoading.set(false);
    fixture.detectChanges();
    expect(query('app-launch-wizard')).toBeNull();
    expect(query('generic-page-loading')).not.toBeNull();
  });

  it('opens the wizard on stage 1 with the statement and moves to stage 2', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('h1')?.textContent).toContain('Suma de números pares');
    expect(
      elementOf(fixture).querySelectorAll('h1, [role="heading"][aria-level="1"]'),
    ).toHaveLength(1);
    expect(query('app-page')?.classList.contains('viewport')).toBe(true);
    expect(textOf(fixture)).toContain('Escribí sumaPares.');
    expect(textOf(fixture)).toContain('Java');
    expect(query('[data-testid="preparing-retry"]')).toBeNull();
  });

  it('waits for the attempt on stage 2, in a status region', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    press('level-2');

    const pending = query('[data-testid="link-pending"]');
    expect(pending?.getAttribute('role')).toBe('status');
    expect(pending?.textContent).toContain('Generando tu código');
    expect(query('[data-testid="request-command"]')).toBeNull();
  });

  describe('operating system selection', () => {
    function openStage2(platform: string): void {
      vi.spyOn(window.navigator, 'platform', 'get').mockReturnValue(platform);
      vi.spyOn(window.navigator, 'userAgent', 'get').mockReturnValue(platform);
      handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
      render();
      press('wizard-next');
    }

    it('reads the installer command only on macOS', () => {
      openStage2('Win32');
      expect(enableInstallCommand).not.toHaveBeenCalled();
      fixture.destroy();

      openStage2('MacIntel');
      expect(enableInstallCommand).toHaveBeenCalled();
    });

    it('remembers the system picked here for the attempt screen', () => {
      openStage2('Win32');
      query('[data-testid="wizard-os"]')?.querySelectorAll('button')[1]?.click();
      fixture.detectChanges();

      expect(TestBed.inject(LaunchWizardProgressService).os('chal-1')).toBe('macos');
    });
  });

  it('goes on from the stage the student was on before leaving the screen', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    press('wizard-next');
    fixture.destroy();

    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    expect(query('[data-testid="link-pending"]')).not.toBeNull();
  });

  it('renders the statement as Markdown for the algorithms type, whose statement is a README', () => {
    challenge = { ...CHALLENGE, statement: '# Plantilla\n\nUsá **Node 22**.' };
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    const statement = query('[data-testid="statement"]');
    expect(statement?.querySelector('h1')?.textContent).toBe('Plantilla');
    expect(statement?.querySelector('strong')?.textContent).toBe('Node 22');
  });

  it('keeps the statement as typed for a type that does not author Markdown', () => {
    challenge = {
      ...CHALLENGE,
      type: ChallengeType.Refactoring,
      statement: '# Plantilla\n\nUsá **Node 22**.',
    };
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    press('wizard-back');

    const statement = query('[data-testid="statement"]');
    expect(statement?.querySelector('h1')).toBeNull();
    expect(statement?.textContent).toBe('# Plantilla\n\nUsá **Node 22**.');
  });

  it('shows the refusal with a retry that asks the starter to try again', () => {
    const retry = vi.fn();
    handoff.begin('chal-1', { retry, leave: vi.fn() });
    handoff.fail('Ya usaste todos tus intentos');
    render();

    expect(query('[data-testid="preparing-failure"]')?.textContent).toContain('todos tus intentos');
    expect(query('[data-testid="link-pending"]')).toBeNull();

    query('[data-testid="preparing-retry"]')?.click();
    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('sends a student without a linked Git account to link it, and keeps the retry', () => {
    const retry = vi.fn();
    handoff.begin('chal-1', { retry, leave: vi.fn() });
    handoff.fail('Debés configurar tu cuenta de GitHub primero.', true);
    render();

    query('[data-testid="preparing-link-git"] button')?.click();
    expect(navigate).toHaveBeenCalledWith(['/profile'], { queryParams: { tab: 'account' } });
    expect(query('[data-testid="preparing-retry"]')).not.toBeNull();
  });

  it('shows an unavailable challenge without a waiting promise and with a secondary retry', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    handoff.fail(
      'Este desafío todavía no está disponible para empezar un intento. Si sigue igual, pedile a tu docente que lo publique.',
      false,
      true,
    );
    render();

    expect(query('[data-testid="preparing-failure"]')?.textContent).not.toMatch(/minuto/i);
    const retry = query('[data-testid="preparing-retry"]');
    expect(retry?.querySelector('.tpi-btn-secondary')).not.toBeNull();
    expect(retry?.querySelector('.tpi-btn-primary')).toBeNull();
  });

  it('keeps the retry primary for an ordinary refusal', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    handoff.fail('Ya usaste todos tus intentos');
    render();

    expect(query('[data-testid="preparing-retry"] .tpi-btn-primary')).not.toBeNull();
  });

  it('offers no Git link for any other refusal, nor after a retry', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    handoff.fail('Ya usaste todos tus intentos');
    render();
    expect(query('[data-testid="preparing-link-git"]')).toBeNull();

    handoff.fail('Debés configurar tu cuenta de GitHub primero.', true);
    handoff.resume();
    expect(handoff.progress()?.gitLinkRequired).toBe(false);
  });

  it('keeps the help at hand while the attempt is being prepared', () => {
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();
    press('wizard-help');

    expect(textOf(fixture)).toContain('Si la terminal muestra un error');
    expect(query('app-launch-help [data-testid="pair-code-pending"]')).not.toBeNull();
  });

  it('tells the starter the page was left, without dropping anything', () => {
    const leave = vi.fn();
    handoff.begin('chal-1', { retry: vi.fn(), leave });
    render();

    fixture.destroy();

    expect(leave).toHaveBeenCalledTimes(1);
    expect(handoff.progress()).toBeNull();
  });

  it('says nothing is in progress when opened directly, and reads nothing', () => {
    render();

    expect(textOf(fixture)).toContain('No se pudo abrir el intento');
    expect(
      elementOf(fixture).querySelectorAll('h1, [role="heading"][aria-level="1"]'),
    ).toHaveLength(1);
    expect(query('app-page')?.classList.contains('viewport')).toBe(false);
    expect(query('[data-testid="link-pending"]')).toBeNull();
    expect(requested()).toBeUndefined();
  });

  it('ignores a request that belongs to another challenge', () => {
    handoff.begin('other', { retry: vi.fn(), leave: vi.fn() });
    render('chal-1');

    expect(query('[data-testid="link-pending"]')).toBeNull();
  });

  it('shows the desktop-only notice on a phone', () => {
    isDesktop.set(false);
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(textOf(fixture)).toContain('Requiere una computadora');
  });

  it('shows a loading state, never the desktop launch, while an inline attempt is created', () => {
    challenge = { ...CHALLENGE, type: ChallengeType.BugHunting };
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('[data-testid="preparing-inline"]')).not.toBeNull();
    expect(query('[data-testid="preparing-command"]')).toBeNull();
    expect(query('app-launch-wizard')).toBeNull();
    expect(textOf(fixture)).not.toContain('app de escritorio');
  });

  it('does not show the desktop-only notice on a phone for an inline challenge', () => {
    challenge = { ...CHALLENGE, type: ChallengeType.CodeCompletion };
    isDesktop.set(false);
    handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
    render();

    expect(query('[data-testid="preparing-inline"]')).not.toBeNull();
    expect(textOf(fixture)).not.toContain('Requiere una computadora');
  });

  it('offers a way out to the courses when opened directly, with no request behind it', () => {
    render();

    query('[data-testid="preparing-courses"]')?.click();

    expect(navigate).toHaveBeenCalledWith(['/courses']);
  });

  describe('retry flow and semantics', () => {
    it('goes failed -> retry -> preparing again, and fails again with the new reason', () => {
      const retry = vi.fn(() => handoff.resume());
      handoff.begin('chal-1', { retry, leave: vi.fn() });
      TestBed.inject(LaunchWizardProgressService).save('chal-1', 3);
      render();
      expect(query('[data-testid="link-pending"]')).not.toBeNull();

      handoff.fail('No te quedan intentos disponibles para este desafío.');
      fixture.detectChanges();
      expect(query('[data-testid="link-pending"]')).toBeNull();
      expect(query('[data-testid="preparing-failure"]')?.textContent).toContain('No te quedan');

      query('[data-testid="preparing-retry"]')?.click();
      fixture.detectChanges();

      expect(retry).toHaveBeenCalledTimes(1);
      expect(query('[data-testid="preparing-failure"]')).toBeNull();
      expect(query('[data-testid="preparing-retry"]')).toBeNull();
      expect(query('[data-testid="link-pending"]')).not.toBeNull();

      handoff.fail('El servicio de desafíos no responde en este momento.');
      fixture.detectChanges();

      expect(query('[data-testid="preparing-failure"]')?.textContent).toContain('no responde');
    });

    it('announces the failure as an alert and moves focus to the retry only on that swap', () => {
      handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
      TestBed.inject(LaunchWizardProgressService).save('chal-1', 3);
      render();
      expect(query('[data-testid="link-pending"]')?.getAttribute('role')).toBe('status');
      expect(elementOf(fixture).contains(document.activeElement)).toBe(false);

      handoff.fail('No pudimos abrir el intento.');
      fixture.detectChanges();

      const callout = query('generic-callout [role="alert"]');
      expect(callout).not.toBeNull();
      expect(document.activeElement).toBe(query('[data-testid="preparing-retry"] button'));
    });

    it('does not take the focus when the page opens already failed', () => {
      handoff.begin('chal-1', { retry: vi.fn(), leave: vi.fn() });
      handoff.fail('No pudimos abrir el intento.');
      render();
      fixture.detectChanges();

      expect(elementOf(fixture).contains(document.activeElement)).toBe(false);
    });
  });
});
