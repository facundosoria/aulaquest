import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  provideSystemSettingsTesting,
} from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { tooltipOf } from '../../../../testing/tooltip.testing';
import { PracticalEnvironmentService } from '../../../challenges/practical-challenges/data-access/practical-environment.service';
import { AgentChatBubbleService } from '../course-agent-chat/agent-chat-bubble.service';
import { StudentCourseStats } from '../../data-access/student-courses.models';
import { AGENT_HIGHLIGHT_MS, CohortStudentPanelComponent } from './cohort-student-panel.component';

describe('CohortStudentPanelComponent', () => {
  let fixture: ComponentFixture<CohortStudentPanelComponent>;

  const pinnedImage = `registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5`;
  const environmentValue = signal<{ imageRef: string | null } | undefined>({
    imageRef: pinnedImage,
  });
  const environmentStub = {
    environment: {
      value: environmentValue,
      hasValue: (): boolean => environmentStub.environment.value() !== undefined,
      isLoading: signal(false),
      error: signal<unknown>(undefined),
      reload: vi.fn<() => void>(),
    },
    reload: vi.fn<() => void>(),
  };

  const stats: StudentCourseStats = {
    lives: 3,
    maxLives: 5,
    coins: 1250,
    xp: 120,
    level: 2,
    currentXp: 120,
    levelXp: 300,
  };

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** The backpack and badges links, in the order the panel draws them. */
  function links(): HTMLAnchorElement[] {
    return Array.from(host().querySelectorAll<HTMLAnchorElement>('.hud-inventory-item a'));
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortStudentPanelComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideRouter([]),
        { provide: PracticalEnvironmentService, useValue: environmentStub },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortStudentPanelComponent);
    fixture.componentRef.setInput('courseId', 'cohort-1');
    fixture.detectChanges();
  });

  it('draws the backpack and the badges as kit buttons, so they follow the appearance', () => {
    expect(links().length).toBe(2);
    for (const link of links()) {
      expect(link.classList).toContain('tpi-btn');
      expect(link.classList).toContain('tpi-btn-secondary');
      expect(link.classList).toContain('tpi-btn-sm');
    }
  });

  it('opens the backpack of this course and the badges of this course', () => {
    const [backpack, badges] = links();

    expect(backpack.getAttribute('href')).toBe('/courses/cohort-1/inventory/equipment');
    expect(badges.getAttribute('href')).toBe('/roadmap/badges/cohort-1');
  });

  it('names each link by the text it shows, with no native tooltip', () => {
    const [backpack, badges] = links();

    expect(backpack.textContent?.trim()).toBe('Mochila');
    expect(badges.textContent?.trim()).toBe('Mis insignias');
    for (const link of links()) {
      expect(link.hasAttribute('aria-label')).toBe(false);
      expect(link.hasAttribute('title')).toBe(false);
    }
  });

  it('formats the coins with the number locale the admin configures (SYS-04)', () => {
    const coins = (): string | undefined =>
      host().querySelector('.hud-val.gold-text')?.textContent?.trim();
    fixture.componentRef.setInput('stats', stats);
    fixture.detectChanges();
    expect(coins()).toBe('1.250');

    const settings = TestBed.inject(SystemSettingsService) as unknown as SystemSettingsStub;
    settings.settings.update(current => ({ ...current, numberLocale: 'en-US' }));
    fixture.detectChanges();
    expect(coins()).toBe('1,250');
  });

  it('keeps a held life on its own line, without moving the other stats', () => {
    fixture.componentRef.setInput('stats', { ...stats, reservedLives: 1 });
    fixture.detectChanges();

    const lives = host().querySelector('.hud-item');
    const hearts = lives?.querySelector('.hud-hearts');

    expect(lives?.querySelector('.hud-reserved')?.textContent).toContain('Reservadas: 1');
    // Its own row: the panel top-aligns the items, so the stats beside it do not move.
    expect(hearts?.querySelector('.hud-reserved')).toBeNull();
  });

  describe('lives held by unresolved attempts (#2434)', () => {
    function reservedLine(): string {
      return host().querySelector('.hud-reserved')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    }

    /** Opens the tooltip of the lives as a pointer does and reads its bubble. */
    function livesTooltip(): string {
      const item = host().querySelector('generic-tooltip.hud-item');
      item?.dispatchEvent(new MouseEvent('mouseenter', { bubbles: false }));
      fixture.detectChanges();
      const text = tooltipOf(item)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
      item?.dispatchEvent(new MouseEvent('mouseleave', { bubbles: false }));
      fixture.detectChanges();
      return text;
    }

    it('says there are no free lives when every life is held, not only «3/3»', () => {
      fixture.componentRef.setInput('stats', { ...stats, lives: 3, maxLives: 3, reservedLives: 3 });
      fixture.detectChanges();

      expect(host().textContent).toContain('3/3');
      expect(reservedLine()).toContain('Libres: 0 · Reservadas: 3');
    });

    it('counts the free lives as the current ones minus the held ones', () => {
      fixture.componentRef.setInput('stats', { ...stats, lives: 3, maxLives: 5, reservedLives: 1 });
      fixture.detectChanges();

      expect(reservedLine()).toContain('Libres: 2 · Reservadas: 1');
    });

    it('never shows negative free lives when the holds outnumber the current lives', () => {
      fixture.componentRef.setInput('stats', { ...stats, lives: 1, maxLives: 3, reservedLives: 2 });
      fixture.detectChanges();

      expect(reservedLine()).toContain('Libres: 0 · Reservadas: 2');
    });

    it('explains the held lives in the tooltip only while there are some', () => {
      fixture.componentRef.setInput('stats', { ...stats, reservedLives: 1 });
      fixture.detectChanges();
      expect(livesTooltip()).toContain('esperando la corrección del profesor');

      fixture.componentRef.setInput('stats', stats);
      fixture.detectChanges();
      expect(livesTooltip()).toBe('Vidas disponibles para intentar desafíos del curso');
      expect(host().querySelector('.hud-reserved')).toBeNull();
    });

    it('says why with a help button that keyboard and touch reach, not only the tooltip', () => {
      fixture.componentRef.setInput('stats', { ...stats, reservedLives: 1 });
      fixture.detectChanges();

      const help = host().querySelector<HTMLButtonElement>(
        '.hud-reserved app-help-hint button[aria-haspopup]',
      );
      expect(help?.getAttribute('aria-label')).toBe('Ayuda: Vidas');
      expect(help?.tabIndex).toBe(0);
    });

    it('keeps the help button out of the tooltip, so focusing it opens one bubble only', () => {
      fixture.componentRef.setInput('stats', { ...stats, reservedLives: 1 });
      fixture.detectChanges();

      const help = host().querySelector<HTMLButtonElement>('.hud-reserved app-help-hint button');
      // The tooltip opens on any focus inside it and describes what got the focus.
      expect(help?.closest('generic-tooltip')).toBeNull();
      help?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();
      expect(tooltipOf(help)).toBeNull();
    });
  });

  it('keeps the links while the course economy has not answered yet', () => {
    expect(host().querySelector('generic-progress')).toBeNull();
    expect(links().length).toBe(2);
  });

  it('shows the lives, the coins and the level once the economy answers', () => {
    fixture.componentRef.setInput('stats', stats);
    fixture.detectChanges();

    expect(host().querySelector('generic-progress')).not.toBeNull();
    expect(host().textContent).toContain('3/5');
    expect(host().textContent).toContain('1.250');
    expect(host().querySelector('.xp-fill')?.getAttribute('style')).toContain('width: 40%');
  });

  it('leaves out the level bar when the course does not report the level', () => {
    fixture.componentRef.setInput('stats', { lives: 1, maxLives: 3, coins: 0, xp: 0 });
    fixture.detectChanges();

    expect(host().querySelector('.xp-item')).toBeNull();
    expect(host().textContent).toContain('1/3');
  });

  describe('the hidden agent bubble', () => {
    const slot = (): HTMLElement => host().querySelector<HTMLElement>('.hud-agent-slot')!;
    const withAgent = (): void => {
      TestBed.inject(AgentChatBubbleService).available.set(true);
      fixture.detectChanges();
    };

    it('offers no way back in a course without an agent, even with the bubble hidden', () => {
      TestBed.inject(AgentChatBubbleService).hide();
      fixture.detectChanges();

      expect(host().querySelector('.hud-agent-slot')).toBeNull();
    });

    const showAgentButton = (): HTMLButtonElement =>
      slot().querySelector<HTMLButtonElement>('button')!;

    afterEach(() => {
      sessionStorage.clear();
      vi.useRealTimers();
    });

    it('reserves the place of the button while the bubble is shown, so nothing shifts later', () => {
      withAgent();
      expect(slot().classList).toContain('is-reserved');
      expect(slot().inert).toBe(true);
    });

    it('hands the stylesheet the duration of the flash, so the two never drift', () => {
      withAgent();

      expect(slot().style.getPropertyValue('--agent-highlight-ms')).toBe(`${AGENT_HIGHLIGHT_MS}ms`);
    });

    it('marks the button for a moment when the bubble gets stored, not when the page opens hidden', () => {
      vi.useFakeTimers();
      withAgent();
      expect(slot().classList).not.toContain('is-highlighted');

      TestBed.inject(AgentChatBubbleService).hide();
      fixture.detectChanges();
      expect(slot().classList).toContain('is-highlighted');

      vi.advanceTimersByTime(AGENT_HIGHLIGHT_MS);
      fixture.detectChanges();
      expect(slot().classList).not.toContain('is-highlighted');
    });

    it('takes the focus when the bubble is hidden from inside the chat', async () => {
      withAgent();
      const bubble = TestBed.inject(AgentChatBubbleService);
      bubble.hide();
      bubble.requestRestoreFocus();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(showAgentButton());
    });

    it('does not take the focus for a request made before this panel existed', async () => {
      TestBed.inject(AgentChatBubbleService).requestRestoreFocus();
      fixture.destroy();
      fixture = TestBed.createComponent(CohortStudentPanelComponent);
      fixture.componentRef.setInput('courseId', 'cohort-1');
      withAgent();
      await fixture.whenStable();

      expect(document.activeElement).not.toBe(showAgentButton());
    });

    it('asks for the focus on the bubble when the button is used by keyboard, not by pointer', () => {
      withAgent();
      const bubble = TestBed.inject(AgentChatBubbleService);
      bubble.hide();
      fixture.detectChanges();

      showAgentButton().dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
      expect(bubble.launcherFocus()).toBe(0);

      bubble.hide();
      fixture.detectChanges();
      showAgentButton().click();
      expect(bubble.launcherFocus()).toBe(1);
    });

    it('shows the button once the student hid the bubble, and brings it back', () => {
      withAgent();
      const bubble = TestBed.inject(AgentChatBubbleService);
      bubble.hide();
      fixture.detectChanges();

      expect(slot().classList).not.toContain('is-reserved');
      expect(slot().inert).toBe(false);
      expect(showAgentButton().getAttribute('aria-label')).toBe('Agente');
      expect(showAgentButton().classList).toContain('tpi-btn-secondary');

      showAgentButton().click();
      fixture.detectChanges();

      expect(bubble.hidden()).toBe(false);
      expect(slot().classList).toContain('is-reserved');
    });
  });

  it('offers the IDE download only when the course works with GitHub', () => {
    expect(host().querySelector('app-practical-environment-button')).toBeNull();

    fixture.componentRef.setInput('hasGitOrganization', true);
    fixture.detectChanges();

    const button = host().querySelector<HTMLButtonElement>(
      'app-practical-environment-button button',
    );
    expect(button?.textContent?.trim()).toBe('IDE');
    expect(button?.classList).toContain('tpi-btn-secondary');
    // In the HUD it keeps its own look, apart from "Mochila" and "Mis insignias".
    expect(host().querySelector('app-practical-environment-button')?.classList).toContain('in-hud');
  });

  it('opens the practical environment with the pinned pull command', () => {
    fixture.componentRef.setInput('hasGitOrganization', true);
    fixture.detectChanges();

    host().querySelector<HTMLButtonElement>('app-practical-environment-button button')?.click();
    fixture.detectChanges();

    const dialog = host().querySelector('generic-modal [role="dialog"]');
    expect(dialog?.textContent).toContain('Entorno de prácticos');
    expect(dialog?.textContent).toContain('docker pull');
    expect(dialog?.textContent).toContain(pinnedImage);
    expect(dialog?.textContent).toContain('Docker Desktop');
  });
});
