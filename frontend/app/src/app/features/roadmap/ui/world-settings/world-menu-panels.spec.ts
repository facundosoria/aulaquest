import { anonymousAlias } from '../../../ranking/domain/anonymous-alias';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { By } from '@angular/platform-browser';
import {
  HarborAvatarHudComponent,
  applyArchetype,
} from '../../../harbor/ui/harbor-avatar-hud/harbor-avatar-hud.component';
import { Component, input, signal, type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { of, throwError, type Observable } from 'rxjs';
import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { AvatarModularService } from '../../../harbor/data-access/avatar-modular.service';
import { AudioService } from '../../engine/audio.service';
import {
  sanitizeModularConfig,
  type AvatarModularConfig,
} from '../../../harbor/data-access/avatar-config';
import { WellbeingService } from '../../../notifications/wellbeing/data-access/wellbeing.service';
import type { Wellbeing } from '../../../notifications/wellbeing/data-access/wellbeing.models';
import { RankingDataPort } from '../../../ranking/data-access/ranking-data.port';
import type { RankingView } from '../../../ranking/data-access/ranking.models';
import { MentorPreviewComponent } from '../mentor-preview/mentor-preview.component';
import { WorldSettingsComponent } from './world-settings.component';
import { MenuProfileComponent } from './menu-profile.component';
import { MenuWellbeingComponent } from './menu-wellbeing.component';
import { MenuRankingComponent } from './menu-ranking.component';
import { MenuPetPreviewComponent } from './menu-pet-preview.component';
import { WELLBEING_FIGMA } from '../../../notifications/wellbeing/data-access/wellbeing.fixtures';

@Component({ selector: 'app-menu-pet-preview', template: '<span>3D pet</span>' })
class PetPreviewStub {}

/** Keep WebGL out of the profile form tests; the real preview is checked separately. */
@Component({ selector: 'app-mentor-preview', template: '' })
class AvatarPreviewStub {
  readonly avatarConfig = input<AvatarModularConfig | null>(null);
  readonly name = input('');
  readonly transparent = input(false);
}

interface ResourceStub<T> {
  readonly value: WritableSignal<T | undefined>;
  hasValue(): boolean;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  readonly reload: Mock<() => void>;
}
interface RankingPortStub {
  getRanking: Mock<(course: string, group: string | null) => Observable<RankingView>>;
  getRoadmapRanking: Mock<(roadmap: string, group: string | null) => Observable<RankingView>>;
}
interface ProfileAvatarsStub {
  read(): AvatarModularConfig;
  load: Mock<() => Promise<void>>;
  save: Mock<(config: AvatarModularConfig) => AvatarModularConfig>;
  flush: Mock<() => void>;
  readonly saveFailed: WritableSignal<boolean>;
}
interface MenuBalance {
  availableBalance: number;
  currentLives: number;
  maxLives: number;
}

function resource<T>(initial: T | undefined): ResourceStub<T> {
  const value = signal(initial);
  return {
    value,
    hasValue: (): boolean => value() !== undefined,
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    reload: vi.fn<() => void>(),
  };
}

const i18n = { provide: I18nPort, useClass: FakeI18nPort };
const text = (fixture: ComponentFixture<unknown>): string =>
  (fixture.nativeElement as HTMLElement).textContent ?? '';

afterEach(() => TestBed.resetTestingModule());

describe('WorldMenu wellbeing', () => {
  beforeEach(() => {
    TestBed.overrideComponent(MenuWellbeingComponent, {
      remove: { imports: [MenuPetPreviewComponent] },
      add: { imports: [PetPreviewStub] },
    });
  });
  it('shows one of four accessible panels at a time and paginates complete improvement messages', () => {
    const data = resource<Wellbeing>({
      ...WELLBEING_FIGMA,
      improvements: [
        ...WELLBEING_FIGMA.improvements,
        {
          ...WELLBEING_FIGMA.improvements[0],
          title: 'Otra sugerencia',
          text: 'Segunda sugerencia completa',
        },
        { ...WELLBEING_FIGMA.improvements[0], text: 'Tercera sugerencia completa' },
        { ...WELLBEING_FIGMA.improvements[0], text: 'Cuarta sugerencia completa' },
      ],
    });
    TestBed.configureTestingModule({
      providers: [
        i18n,
        {
          provide: WellbeingService,
          useValue: { getMyWellbeing: (): ResourceStub<Wellbeing> => data },
        },
      ],
    });
    const fixture = TestBed.createComponent(MenuWellbeingComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const tabs = [...root.querySelectorAll<HTMLButtonElement>('[role=tab]')];
    expect(tabs).toHaveLength(4);
    expect(root.querySelector('app-wellbeing-hero')).not.toBeNull();
    expect(root.querySelector('app-wellbeing-trend')).toBeNull();
    tabs[1].click();
    fixture.detectChanges();
    expect(root.querySelector('app-wellbeing-hero')).toBeNull();
    expect(root.querySelector('app-menu-pet-preview')).toBeNull();
    expect(root.querySelector('app-wellbeing-trend')).not.toBeNull();
    const panel = root.querySelector('[role=tabpanel]')!;
    expect(panel.getAttribute('aria-labelledby')).toBe(tabs[1].id);
    tabs[2].click();
    fixture.detectChanges();
    expect(root.querySelectorAll('.world-menu-wellbeing-pillar')).toHaveLength(1);
    expect(root.querySelectorAll('.world-menu-page-number')).toHaveLength(4);
    tabs[3].click();
    fixture.detectChanges();
    expect(root.querySelector('.world-menu-improvement')?.textContent).toContain(
      WELLBEING_FIGMA.improvements[0].text,
    );
    expect(root.querySelectorAll('.world-menu-improvement')).toHaveLength(1);
    const pageButtons = (): HTMLButtonElement[] =>
      Array.from(root.querySelectorAll<HTMLButtonElement>('.world-menu-page-number'));
    expect(pageButtons().map(button => button.textContent?.trim())).toEqual(['1', '2', '3', '4']);
    expect(root.querySelector('generic-pagination')).toBeNull();
    expect(root.querySelector('.world-menu-improvements')?.lastElementChild?.classList).toContain(
      'world-menu-improvement-pager',
    );
    pageButtons()[1].click();
    fixture.detectChanges();
    expect(root.querySelector('.world-menu-improvement')?.textContent).toContain(
      'Segunda sugerencia completa',
    );
    pageButtons()[2].click();
    fixture.detectChanges();
    expect(root.querySelector('.world-menu-improvement')?.textContent).toContain(
      'Tercera sugerencia completa',
    );
    expect(pageButtons()).toHaveLength(4);
    pageButtons()[3].click();
    fixture.detectChanges();
    expect(root.querySelector('.world-menu-improvement')?.textContent).toContain(
      'Cuarta sugerencia completa',
    );
    expect(pageButtons()).toHaveLength(4);
    pageButtons()[0].click();
    fixture.detectChanges();
    expect(pageButtons()).toHaveLength(4);
    data.value.set({ ...WELLBEING_FIGMA, improvements: [] });
    fixture.detectChanges();
    expect(root.textContent).toContain('wellbeing.feedback.emptyImprove');
    expect(root.querySelector('generic-pagination')).toBeNull();
    tabs[3].dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
    fixture.detectChanges();
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
    expect(root.querySelector('app-wellbeing-hero')).not.toBeNull();
    tabs[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('app-wellbeing-trend')).not.toBeNull();
    fixture.componentRef.setInput('courseId', 'course-b');
    fixture.detectChanges();
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
  });
  it('reads the current course and shows its actual wellbeing without inventing missing scores', () => {
    const value: Wellbeing = {
      courseId: 'course-a',
      score: 72,
      state: 'feliz',
      pointsToNextState: null,
      components: [],
      weakest: null,
      strengths: [
        { metric: 'activity', title: null, text: 'Buen progreso', action: null, comparison: null },
      ],
      improvements: [],
      calculatedAt: null,
      reason: null,
      weeklySummary: null,
      evolution: null,
      pillarBalance: null,
    };
    const data = resource<Wellbeing>(value);
    let course: (() => string | undefined) | undefined;
    TestBed.configureTestingModule({
      providers: [
        i18n,
        {
          provide: WellbeingService,
          useValue: {
            getMyWellbeing: (read: () => string | undefined): ResourceStub<Wellbeing> => {
              course = read;
              return data;
            },
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(MenuWellbeingComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    expect(course?.()).toBe('course-a');
    expect(text(fixture)).toContain('72');
    expect(text(fixture)).toContain('wellbeing.summary.outOf');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-wellbeing-hero'),
    ).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-wellbeing-trend')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-menu-pet-preview'),
    ).not.toBeNull();
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-menu-pet-preview')).toBeNull();
    data.value.set({ ...value, score: null });
    fixture.detectChanges();
    expect(text(fixture)).toContain('worldMenu.noWellbeing');
    expect(text(fixture)).not.toContain('0 / 100');
  });

  it('announces loading and errors and offers a working retry', () => {
    const data = resource<Wellbeing>(undefined);
    data.isLoading.set(true);
    TestBed.configureTestingModule({
      providers: [
        i18n,
        {
          provide: WellbeingService,
          useValue: { getMyWellbeing: (): ResourceStub<Wellbeing> => data },
        },
      ],
    });
    const fixture = TestBed.createComponent(MenuWellbeingComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-spinner')).not.toBeNull();
    data.isLoading.set(false);
    data.error.set(new Error('offline'));
    fixture.detectChanges();
    expect(text(fixture)).toContain('worldMenu.loadError');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-error-state [role=alert]'),
    ).not.toBeNull();
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')?.click();
    expect(data.reload).toHaveBeenCalledOnce();
  });
});

describe('WorldMenu ranking', () => {
  it('matches full-page consecutive places, zones and source metrics for teacher ties', async () => {
    const { fixture, port } = await create();
    port.getRoadmapRanking.mockReturnValue(
      of({
        role: 'TEACHER',
        totalEnrolled: 20,
        rows: [
          {
            position: 1,
            name: 'A',
            lastName: '',
            xpTotal: 30,
            badges: 9,
            mandatoryPassedPct: 100,
            lostLives: 0,
          },
          {
            position: 2,
            name: 'B',
            lastName: '',
            xpTotal: 20,
            badges: 8,
            mandatoryPassedPct: 100,
            lostLives: 0,
          },
          {
            position: 2,
            name: 'C',
            lastName: '',
            xpTotal: 20,
            badges: 7,
            mandatoryPassedPct: 100,
            lostLives: 0,
          },
        ],
      } as unknown as RankingView),
    );
    fixture.componentRef.setInput('roadmapId', 'another-roadmap');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const state = fixture.componentInstance as unknown as {
      tableRows(): { position: string; percentile: number; state: string; badges: number }[];
    };
    expect(
      state.tableRows().map(row => [row.position, row.percentile, row.state, row.badges]),
    ).toEqual([
      ['1', 100, 'ranking.page.state.promo', 9],
      ['2', 95, 'ranking.page.state.promo', 8],
      ['3', 90, 'ranking.page.state.regular', 7],
    ]);
  });
  const view = {
    role: 'STUDENT',
    top3: [
      {
        position: 1,
        pseudonym: 'Estudiante A',
        xpTotal: 100,
        badges: 7,
        tiebreak: 'BADGES',
        nodeLevel: 4,
        percentile: 100,
      },
    ],
    me: { position: 8, name: 'Ana', lastName: 'Pérez', xpTotal: 20 },
    totalEnrolled: 12,
  } as unknown as RankingView;

  async function create(
    failure = false,
    rankingView: RankingView = view,
  ): Promise<{ fixture: ComponentFixture<MenuRankingComponent>; port: RankingPortStub }> {
    const port: RankingPortStub = {
      getRanking: vi.fn((_course: string, _group: string | null): Observable<RankingView> =>
        of(rankingView),
      ),
      getRoadmapRanking: vi.fn(
        (_roadmap: string, _group: string | null): Observable<RankingView> =>
          failure ? throwError(() => new Error('offline')) : of(rankingView),
      ),
    };
    TestBed.configureTestingModule({
      providers: [
        i18n,
        { provide: AuthService, useValue: { roles: (): string => 'teacher' } },
        {
          provide: CourseRoadmapsService,
          useValue: {
            listResource: (): unknown =>
              resource([
                { roadmapId: 'roadmap-b', visibleToAll: false, progressScope: 'ROADMAP' },
                { roadmapId: 'another-roadmap', visibleToAll: false, progressScope: 'ROADMAP' },
              ]),
          },
        },
      ],
    });
    TestBed.overrideComponent(MenuRankingComponent, {
      set: { providers: [{ provide: RankingDataPort, useValue: port }] },
    });
    const fixture = TestBed.createComponent(MenuRankingComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.componentRef.setInput('roadmapId', 'roadmap-b');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return { fixture, port };
  }

  it('uses the eligible roadmap without silently filtering the course by map group', async () => {
    const { fixture, port } = await create();
    expect(port.getRoadmapRanking).toHaveBeenCalledWith('roadmap-b', null);
    expect(port.getRanking).not.toHaveBeenCalled();
    expect(text(fixture)).toContain(anonymousAlias('course-a', 1, 'es'));
    expect(text(fixture)).toContain('Ana Pérez');
    const metricCells = (fixture.nativeElement as HTMLElement).querySelectorAll(
      '.world-menu-top-ten tbody tr:first-child td',
    );
    const scrollBox = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.world-menu-top-ten .tpi-table-wrap',
    );
    expect(scrollBox?.classList.contains('has-sticky-header')).toBe(true);
    expect(scrollBox?.style.maxHeight).toBe('100cqh');
    expect(metricCells[2]?.textContent).toContain('4');
    expect(metricCells[4]?.textContent).toContain('7');
    expect(metricCells[1]?.querySelector('generic-badge')?.textContent).toContain(
      'ranking.tiebreak.BADGES',
    );
    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        '.world-menu-top-ten tbody tr:last-child generic-badge',
      )?.textContent,
    ).toContain('worldMenu.you');
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.world-menu-top-ten tbody tr'),
    ).toHaveLength(2);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[aria-current=true]')?.textContent,
    ).toContain('Ana');
  });

  it('keeps each tied top-three row metrics attached to its anonymous student', async () => {
    const tiedView = {
      role: 'STUDENT',
      totalEnrolled: 20,
      top3: [
        { position: 1, pseudonym: 'Primero', xpTotal: 100, badges: 3 },
        { position: 2, pseudonym: 'Empate A', xpTotal: 50, badges: 5 },
        { position: 2, pseudonym: 'Empate B', xpTotal: 50, badges: 7 },
      ],
      me: {
        studentId: 'me',
        position: 2,
        name: 'Ana',
        lastName: 'Pérez',
        xpTotal: 50,
        badges: 9,
      },
    } as unknown as RankingView;
    const { fixture } = await create(false, tiedView);
    const state = fixture.componentInstance as unknown as {
      tableRows(): { position: string; label: string; badges: number; own: boolean }[];
    };
    const rows = state.tableRows();

    expect(rows.slice(0, 3).map(row => [row.position, row.badges, row.own])).toEqual([
      ['1', 3, false],
      ['2', 5, false],
      ['3', 7, false],
    ]);
    expect(rows[3]).toMatchObject({ position: '2', label: 'Ana Pérez', badges: 9, own: true });
  });

  it('retries a failed read and falls back to the course source when there is no roadmap', async () => {
    const { fixture, port } = await create(true);
    expect(text(fixture)).toContain('worldMenu.loadError');
    port.getRoadmapRanking.mockReturnValue(of(view));
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(text(fixture)).toContain(anonymousAlias('course-a', 1, 'es'));
    fixture.componentRef.setInput('roadmapId', '');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(port.getRanking).toHaveBeenCalledWith('course-a', null);
  });

  it('places the top three on podium steps and keeps the own position outside it', async () => {
    const { fixture, port } = await create();
    port.getRoadmapRanking.mockReturnValue(
      of({
        ...view,
        top3: [
          { position: 1, pseudonym: 'Primero', xpTotal: 100 },
          { position: 2, pseudonym: 'Segundo', xpTotal: 80 },
          { position: 3, pseudonym: 'Tercero', xpTotal: 70 },
        ],
      } as unknown as RankingView),
    );
    fixture.componentRef.setInput('roadmapId', 'another-roadmap');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const steps = [...root.querySelectorAll('.world-menu-podium > .world-menu-podium-step')];
    expect(steps.map(step => step.getAttribute('data-position'))).toEqual(['1', '2', '3']);
    expect(root.querySelector('.world-menu-top-ten [aria-current=true]')?.textContent).toContain(
      'Ana',
    );
    expect(root.querySelectorAll('.world-menu-top-ten tbody tr')).toHaveLength(4);
  });
});

describe('WorldMenu profile', () => {
  it('renders profile feedback and balance retry in the real menu footer with external actions', async () => {
    const { avatars, account } = await create();
    const menu = TestBed.createComponent(WorldSettingsComponent);
    menu.componentRef.setInput('courseId', 'course-a');
    menu.componentInstance.open.set(true);
    menu.detectChanges();
    const root = menu.nativeElement as HTMLElement;
    [...root.querySelectorAll<HTMLButtonElement>('nav button')]
      .find(button => button.textContent?.includes('worldMenu.profile'))!
      .click();
    menu.detectChanges();
    await menu.whenStable();
    menu.detectChanges();
    const profile = menu.debugElement.query(By.directive(MenuProfileComponent))
      .componentInstance as MenuProfileComponent;
    const editor = menu.debugElement.query(By.directive(HarborAvatarHudComponent))
      .componentInstance as HarborAvatarHudComponent;
    editor.configChange.emit(applyArchetype(editor.config(), 'Mage'));
    menu.detectChanges();
    root
      .querySelector<HTMLButtonElement>('.world-settings-footer [data-world-sound=save] button')!
      .click();
    menu.detectChanges();
    const footer = root.querySelector<HTMLElement>('.world-settings-footer')!;
    expect(footer.querySelector('[role=status]')?.textContent).toContain('worldMenu.avatarApplied');
    expect(footer.querySelectorAll('[data-world-sound=save]')).toHaveLength(1);
    avatars.saveFailed.set(true);
    menu.detectChanges();
    expect(footer.textContent).toContain('worldMenu.avatarLocalOnly');
    account.value.set(undefined);
    account.error.set(new Error('offline'));
    menu.detectChanges();
    expect(footer.textContent).toContain('worldMenu.balanceUnavailable');
    [...footer.querySelectorAll<HTMLButtonElement>('button')]
      .find(button => button.textContent?.includes('worldMenu.retry'))!
      .click();
    expect(account.reload).toHaveBeenCalledOnce();
    expect(profile.dirty()).toBe(false);
  });
  it('keeps local choices when the persisted avatar finishes loading late', async () => {
    let finish!: () => void;
    const pending = new Promise<void>(resolve => {
      finish = resolve;
    });
    const { fixture, avatars } = await create(pending);
    const profile = fixture.componentInstance as unknown as {
      updateDraft(config: AvatarModularConfig): void;
      draft(): AvatarModularConfig;
    };
    const chosen = applyArchetype(avatars.read(), 'Mage');
    profile.updateDraft(chosen);
    expect(profile.draft().characterClass).toBe('Mage');
    expect(fixture.componentInstance.dirty()).toBe(true);
    finish();
    await pending;
    await Promise.resolve();
    fixture.detectChanges();
    expect(profile.draft().characterClass).toBe('Mage');
    expect(fixture.componentInstance.dirty()).toBe(true);
    fixture.componentInstance.save();
    expect(avatars.save).toHaveBeenCalledWith(expect.objectContaining({ characterClass: 'Mage' }));
  });
  it('keeps the saved choice when load resolves after Save', async () => {
    let finish!: () => void;
    const pending = new Promise<void>(resolve => {
      finish = resolve;
    });
    const { fixture, avatars } = await create(pending);
    const profile = fixture.componentInstance as unknown as {
      updateDraft(config: AvatarModularConfig): void;
      draft(): AvatarModularConfig;
    };
    const chosen = applyArchetype(avatars.read(), 'Mage');
    profile.updateDraft(chosen);
    fixture.componentInstance.save();

    expect(fixture.componentInstance.dirty()).toBe(false);
    finish();
    await pending;
    await Promise.resolve();
    fixture.detectChanges();

    expect(profile.draft().characterClass).toBe('Mage');
    expect(fixture.componentInstance.dirty()).toBe(false);
    expect(avatars.save).toHaveBeenCalledWith(expect.objectContaining({ characterClass: 'Mage' }));
  });
  it('shows the cached avatar editor while the persisted avatar request is still pending', async () => {
    const pending = new Promise<void>(() => undefined);
    const { fixture } = await create(pending);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('app-harbor-avatar-hud')).not.toBeNull();
    expect(root.querySelector('app-mentor-preview')).not.toBeNull();
    expect(root.querySelector('generic-spinner')).toBeNull();
    expect(root.querySelector('app-harbor-avatar-hud')?.getAttribute('aria-busy')).toBeNull();
    expect(root.querySelector('[role="status"]')?.textContent).toContain('worldMenu.loading');
  });
  it('shows course level progress above a Fall Guys style editor with preview beside options', async () => {
    const { fixture } = await create();
    fixture.componentRef.setInput('xpTotal', 828);
    fixture.componentRef.setInput('level', {
      level: 2,
      totalXp: 828,
      currentLevelXp: 500,
      nextLevelXp: 1000,
      xpToNextLevel: 172,
      maxLevel: false,
    });
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const header = root.querySelector('.world-menu-profile-summary')!;
    expect(header.textContent).toContain('328 / 500');
    expect(header.textContent).toContain('worldMenu.level');
    expect(header.textContent.indexOf('worldMenu.lives')).toBeLessThan(
      header.textContent.indexOf('worldMenu.coins'),
    );
    expect(
      root.querySelector('app-harbor-avatar-hud .hud-editor-preview app-mentor-preview'),
    ).not.toBeNull();
    expect(root.querySelector('app-harbor-avatar-hud .hud-rail.inline')).not.toBeNull();
    expect(root.querySelector('app-harbor-avatar-hud .hud-tray')).not.toBeNull();
    expect(root.querySelector('.world-menu-profile-xp-ring')?.getAttribute('aria-valuenow')).toBe(
      '66',
    );
    expect(
      root.querySelector(
        'app-harbor-avatar-hud .hud-editor-actions .world-menu-profile-actions [data-world-sound=save]',
      ),
    ).not.toBeNull();
    expect(root.querySelector('[data-world-sound=save]')?.textContent).toContain(
      'worldMenu.saveAvatar',
    );
  });
  async function create(pendingLoad?: Promise<void>): Promise<{
    fixture: ComponentFixture<MenuProfileComponent>;
    avatars: ProfileAvatarsStub;
    account: ResourceStub<MenuBalance>;
  }> {
    let stored = sanitizeModularConfig(null);
    const avatars: ProfileAvatarsStub = {
      read: (): AvatarModularConfig => stored,
      load: vi.fn<() => Promise<void>>().mockImplementation(() => pendingLoad ?? Promise.resolve()),
      save: vi.fn((config: AvatarModularConfig): AvatarModularConfig => {
        stored = config;
        return config;
      }),
      flush: vi.fn<() => void>(),
      saveFailed: signal(false),
    };
    const account = resource({ availableBalance: 40, currentLives: 2, maxLives: 5 });
    TestBed.configureTestingModule({
      providers: [
        i18n,
        { provide: AvatarModularService, useValue: avatars },
        { provide: AudioService, useValue: { playClick: vi.fn() } },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ firstName: 'Ana', lastName: 'Pérez' }),
            roles: (): string => 'student',
          },
        },
        {
          provide: AccountingApiService,
          useValue: { myAccountResource: (): ResourceStub<MenuBalance> => account },
        },
      ],
    });
    TestBed.overrideComponent(MenuProfileComponent, {
      remove: { imports: [MentorPreviewComponent] },
      add: { imports: [AvatarPreviewStub] },
    });
    const fixture = TestBed.createComponent(MenuProfileComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return { fixture, avatars, account };
  }

  it('shows real coins and lives, edits only the avatar and applies it through the shared service', async () => {
    const { fixture, avatars } = await create();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('app-harbor-avatar-hud')).not.toBeNull();
    expect(text(fixture)).toContain('40');
    expect(text(fixture)).toContain('2 / 5');
    expect(root.querySelector('input[type=email]')).toBeNull();
    const editor = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      .componentInstance as HarborAvatarHudComponent;
    editor.configChange.emit(applyArchetype(editor.config(), 'Mage'));
    fixture.detectChanges();
    const changed = vi.fn();
    fixture.componentInstance.avatarChanged.subscribe(changed);
    root.querySelector<HTMLButtonElement>('[data-world-sound=save] button')?.click();
    expect(avatars.save).toHaveBeenCalledWith(
      expect.objectContaining({
        characterClass: 'Mage',
        headStyle: 'Mage',
        topStyle: 'Mage',
        pantsStyle: 'Mage',
        shoesStyle: 'Mage',
      }),
    );
    expect(avatars.flush).toHaveBeenCalledOnce();
    expect(changed).toHaveBeenCalledOnce();
  });

  it('stops the 3D preview while hidden, retains edits, and distinguishes unknown balances', async () => {
    const { fixture, account } = await create();
    const root = fixture.nativeElement as HTMLElement;
    const editor = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      .componentInstance as HarborAvatarHudComponent;
    editor.configChange.emit(applyArchetype(editor.config(), 'Ranger'));
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();
    expect(root.querySelector('app-mentor-preview')).toBeNull();
    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();
    expect(editor.config().characterClass).toBe('Ranger');
    account.value.set(undefined);
    account.error.set(new Error('offline'));
    fixture.detectChanges();
    expect(text(fixture)).toContain('worldMenu.balanceUnavailable');
    expect(text(fixture)).not.toContain('0 / 0');
  });
});
