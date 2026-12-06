import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import { LaunchShortCommandComponent, detectLaunchOs } from './launch-short-command.component';

const WINDOWS = "irm 'https://x.test/run.ps1?code=7KQX-M2XP' | iex";
const UNIX = "curl -fsSL 'https://x.test/run.sh?code=7KQX-M2XP' | sh";

describe('detectLaunchOs', () => {
  it('recognises Windows, Linux and macOS', () => {
    expect(detectLaunchOs({ platform: 'Win32', userAgent: 'Mozilla/5.0 (Windows NT 10.0)' })).toBe(
      'windows',
    );
    expect(
      detectLaunchOs({ platform: 'Linux x86_64', userAgent: 'Mozilla/5.0 (X11; Linux)' }),
    ).toBe('linux');
    expect(detectLaunchOs({ platform: 'MacIntel', userAgent: 'Mozilla/5.0 (Macintosh)' })).toBe(
      'macos',
    );
  });

  it('falls back to Windows when the navigator is missing or empty (SSR, tests)', () => {
    expect(detectLaunchOs(undefined)).toBe('windows');
    expect(detectLaunchOs(null)).toBe('windows');
    expect(detectLaunchOs({})).toBe('windows');
  });

  it('does not send phones to the Linux or macOS command', () => {
    expect(
      detectLaunchOs({ platform: 'Linux armv81', userAgent: 'Mozilla/5.0 (Linux; Android 14)' }),
    ).toBe('windows');
    expect(
      detectLaunchOs({ userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 17 like Mac OS X)' }),
    ).toBe('windows');
  });

  it('does not send ChromeOS to the Linux command', () => {
    expect(
      detectLaunchOs({
        platform: 'Linux x86_64',
        userAgent: 'Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) Chrome/120.0',
      }),
    ).toBe('windows');
  });

  it('does not send iPadOS, which reports a Mac, to the macOS message', () => {
    expect(
      detectLaunchOs({
        platform: 'MacIntel',
        userAgent: 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)',
        maxTouchPoints: 5,
      }),
    ).toBe('windows');
    expect(
      detectLaunchOs({
        platform: 'MacIntel',
        userAgent: 'Mozilla/5.0 (Macintosh)',
        maxTouchPoints: 0,
      }),
    ).toBe('macos');
  });
});

describe('LaunchShortCommandComponent', () => {
  const i18n = spanishI18n();
  let defaultViewDescriptor: PropertyDescriptor | undefined;

  beforeEach(() => {
    defaultViewDescriptor = Object.getOwnPropertyDescriptor(document, 'defaultView');
  });

  afterEach(() => {
    vi.restoreAllMocks();
    if (defaultViewDescriptor) {
      Object.defineProperty(document, 'defaultView', defaultViewDescriptor);
    } else {
      Reflect.deleteProperty(document, 'defaultView');
    }
  });

  function render(
    inputs: { windows?: string | null; unix?: string | null; platform?: string } = {},
  ): ComponentFixture<LaunchShortCommandComponent> {
    if (inputs.platform !== undefined) {
      vi.spyOn(window.navigator, 'platform', 'get').mockReturnValue(inputs.platform);
      vi.spyOn(window.navigator, 'userAgent', 'get').mockReturnValue(inputs.platform);
    }
    TestBed.configureTestingModule({
      imports: [LaunchShortCommandComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(LaunchShortCommandComponent);
    fixture.componentRef.setInput('windowsCommand', inputs.windows ?? null);
    fixture.componentRef.setInput('unixCommand', inputs.unix ?? null);
    fixture.detectChanges();
    return fixture;
  }

  function host(fixture: ComponentFixture<LaunchShortCommandComponent>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(fixture: ComponentFixture<LaunchShortCommandComponent>): string {
    return host(fixture).textContent?.replace(/\s+/g, ' ') ?? '';
  }

  function option(
    fixture: ComponentFixture<LaunchShortCommandComponent>,
    label: string,
  ): HTMLButtonElement {
    const found = Array.from(host(fixture).querySelectorAll<HTMLButtonElement>('button')).find(
      element => element.textContent?.trim() === label,
    );
    expect(found).toBeDefined();
    return found!;
  }

  function pick(fixture: ComponentFixture<LaunchShortCommandComponent>, label: string): void {
    option(fixture, label).click();
    fixture.detectChanges();
  }

  it('shows the title and the three operating systems', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });

    const content = text(fixture);
    expect(content).toContain(i18n.t('attemptLaunch.shortCommand.title'));
    expect(content).toContain(i18n.t('attemptLaunch.shortCommand.os.windows'));
    expect(content).toContain(i18n.t('attemptLaunch.shortCommand.os.linux'));
    expect(content).toContain(i18n.t('attemptLaunch.shortCommand.os.macos'));
  });

  it('defaults to the detected system: Windows command with a copy button', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });

    const block = host(fixture).querySelector('[data-testid="short-command-code"]');
    expect(block?.textContent).toContain(WINDOWS);
    expect(block?.textContent).not.toContain(UNIX);
    expect(block?.querySelector('button')).not.toBeNull();
    expect(block?.textContent).toContain('PowerShell');
    expect(host(fixture).querySelector('[data-testid="short-linux-note"]')).toBeNull();
  });

  it('defaults to Linux when the browser says so, with the experimental note', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Linux x86_64' });

    const block = host(fixture).querySelector('[data-testid="short-command-code"]');
    expect(block?.textContent).toContain(UNIX);
    expect(text(fixture)).toContain(i18n.t('attemptLaunch.shortCommand.linuxExperimental'));
  });

  it('defaults to macOS and says the launcher is not available there, without a command', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'MacIntel' });
    const content = text(fixture);

    expect(host(fixture).querySelector('[data-testid="short-macos"]')?.textContent).toContain(
      i18n.t('attemptLaunch.shortCommand.macosUnavailable'),
    );
    expect(host(fixture).querySelector('[data-testid="short-command-code"]')).toBeNull();
    expect(host(fixture).querySelector('[data-testid="short-unavailable"]')).toBeNull();
    expect(content.toLowerCase()).not.toContain('xquartz');
    expect(content).not.toContain(UNIX);
  });

  it('says macOS is not available whether or not the backend sent a Unix command', () => {
    const detected = render({ windows: WINDOWS, platform: 'MacIntel' });
    expect(host(detected).querySelector('[data-testid="short-macos"]')).not.toBeNull();
    expect(host(detected).querySelector('[data-testid="short-command-code"]')).toBeNull();

    TestBed.resetTestingModule();
    const selected = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });
    pick(selected, i18n.t('attemptLaunch.shortCommand.os.macos'));
    expect(host(selected).querySelector('[data-testid="short-macos"]')).not.toBeNull();
    expect(host(selected).querySelector('[data-testid="short-command-code"]')).toBeNull();
  });

  it('lets the student switch the system', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });

    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.linux'));
    expect(
      host(fixture).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(UNIX);

    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.macos'));
    expect(host(fixture).querySelector('[data-testid="short-macos"]')).not.toBeNull();

    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.windows'));
    expect(
      host(fixture).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(WINDOWS);
  });

  it('says there is no command for a system the backend did not send one for', () => {
    const fixture = render({ windows: WINDOWS, unix: null, platform: 'Win32' });
    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.linux'));

    expect(host(fixture).querySelector('[data-testid="short-command-code"]')).toBeNull();
    expect(host(fixture).querySelector('[data-testid="short-unavailable"]')).not.toBeNull();
  });

  it('keeps the system selector usable after a phone default', () => {
    const fixture = render({
      windows: WINDOWS,
      unix: UNIX,
      platform: 'Mozilla/5.0 (Linux; Android 14)',
    });
    expect(
      host(fixture).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(WINDOWS);

    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.linux'));

    expect(
      host(fixture).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(UNIX);
  });

  it('lets the student pick the system with the keyboard', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });
    const linux = option(fixture, i18n.t('attemptLaunch.shortCommand.os.linux'));

    // Native buttons: reachable with Tab, activated by Enter or Space (both fire a click).
    expect(linux.tabIndex).toBeGreaterThanOrEqual(0);
    expect(linux.disabled).toBe(false);
    linux.focus();
    expect(document.activeElement).toBe(linux);
    linux.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    linux.click();
    fixture.detectChanges();

    expect(linux.getAttribute('aria-pressed')).toBe('true');
    expect(
      option(fixture, i18n.t('attemptLaunch.shortCommand.os.windows')).getAttribute('aria-pressed'),
    ).toBe('false');
    expect(
      host(fixture).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(UNIX);
  });

  it('renders without a browser window (SSR) and defaults to Windows', () => {
    // A server render has a document without a window.
    Object.defineProperty(document, 'defaultView', { configurable: true, get: () => null });
    TestBed.configureTestingModule({
      imports: [LaunchShortCommandComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(LaunchShortCommandComponent);
    fixture.componentRef.setInput('windowsCommand', WINDOWS);
    fixture.componentRef.setInput('unixCommand', UNIX);

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(
      option(fixture, i18n.t('attemptLaunch.shortCommand.os.windows')).getAttribute('aria-pressed'),
    ).toBe('true');
  });

  it('defaults to the system that has a command when the guess has none', () => {
    const onlyUnix = render({ unix: UNIX, platform: 'Win32' });
    expect(
      host(onlyUnix).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(UNIX);
    expect(
      option(onlyUnix, i18n.t('attemptLaunch.shortCommand.os.linux')).getAttribute('aria-pressed'),
    ).toBe('true');
    TestBed.resetTestingModule();

    const onlyWindows = render({ windows: WINDOWS, platform: 'Linux x86_64' });
    expect(
      host(onlyWindows).querySelector('[data-testid="short-command-code"]')?.textContent,
    ).toContain(WINDOWS);
  });

  it('keeps macOS as its own default', () => {
    const fixture = render({ unix: UNIX, platform: 'MacIntel' });

    expect(host(fixture).querySelector('[data-testid="short-macos"]')).not.toBeNull();
  });

  it('announces the system politely only after the student picks one', () => {
    const fixture = render({ windows: WINDOWS, unix: UNIX, platform: 'Win32' });
    const live = (): HTMLElement =>
      host(fixture).querySelector<HTMLElement>('[data-testid="short-announcement"]')!;

    expect(live().getAttribute('aria-live')).toBe('polite');
    expect(live().textContent?.trim()).toBe('');

    pick(fixture, i18n.t('attemptLaunch.shortCommand.os.linux'));

    expect(live().textContent?.trim()).toBe(
      i18n.t('attemptLaunch.shortCommand.shown', {
        os: i18n.t('attemptLaunch.shortCommand.os.linux'),
      }),
    );
  });
});
