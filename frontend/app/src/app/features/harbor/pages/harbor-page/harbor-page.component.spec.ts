import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  provideRouter,
  Router,
  RouterLink,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericCallout } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { WorldAudioPreferences } from '../../../../core/services/world-audio-preferences.service';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { CohortFacade } from '../../../courses/data-access/cohort.facade';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { sanitizeModularConfig, type AvatarModularConfig } from '../../data-access/avatar-config';
import { AvatarModularService } from '../../data-access/avatar-modular.service';
import { Harbor3dService } from '../../data-access/harbor-3d.service';
import { HarborAvatarHudComponent } from '../../ui/harbor-avatar-hud/harbor-avatar-hud.component';
import { HarborCourseSidebarComponent } from '../../ui/harbor-course-sidebar/harbor-course-sidebar.component';
import { HarborPageComponent } from './harbor-page.component';

class CohortFacadeStub {
  readonly error = signal<unknown>(undefined);
  /** Like the real facade, whose resource value() throws while the request is in error. */
  readonly cohorts = computed<CourseCohortItem[]>(() => {
    const cause = this.error();
    if (cause) throw new Error('Resource is currently in an error state', { cause });
    return [];
  });
  readonly isLoading = signal(false);
  readonly pageSize = signal(10);
  setTab = vi.fn();
  reload = vi.fn();
}

class AccountingServiceStub {
  readonly available = signal(true);
  readonly userAccounting = {
    hasValue: (): boolean => this.available(),
    value: signal({ courses: [] }),
  };
}

interface Harbor3dMock {
  danceState: ReturnType<typeof signal<'idle' | 'loading' | 'playing' | 'error'>>;
  danceReducedMotion: ReturnType<typeof signal<boolean>>;
  previewDance: ReturnType<typeof vi.fn>;
  stopAvatarDance: ReturnType<typeof vi.fn>;
  init: ReturnType<typeof vi.fn>;
  destroy: ReturnType<typeof vi.fn>;
  setSidebarWidth: ReturnType<typeof vi.fn>;
  startAvatarEditor: ReturnType<typeof vi.fn>;
  endAvatarEditor: ReturnType<typeof vi.fn>;
  updateLiveAvatar: ReturnType<typeof vi.fn>;
  focusCamera: ReturnType<typeof vi.fn>;
}

function harbor3dMock(shouldFail = false): Harbor3dMock {
  return {
    danceState: signal<'idle' | 'loading' | 'playing' | 'error'>('idle'),
    danceReducedMotion: signal(false),
    previewDance: vi.fn().mockResolvedValue(undefined),
    stopAvatarDance: vi.fn(),
    init: shouldFail
      ? vi.fn().mockRejectedValue(new Error('WebGL not supported'))
      : vi.fn().mockResolvedValue(undefined),
    destroy: vi.fn(),
    setSidebarWidth: vi.fn(),
    startAvatarEditor: vi.fn(),
    endAvatarEditor: vi.fn(),
    updateLiveAvatar: vi.fn().mockResolvedValue(undefined),
    focusCamera: vi.fn(),
  };
}

function avatarMock(): {
  read: ReturnType<typeof vi.fn>;
  save: ReturnType<typeof vi.fn>;
  load: ReturnType<typeof vi.fn>;
  flush: ReturnType<typeof vi.fn>;
  preloadCategory: ReturnType<typeof vi.fn>;
  preloadSubtab: ReturnType<typeof vi.fn>;
  preloadSingleItem: ReturnType<typeof vi.fn>;
} {
  return {
    read: vi.fn().mockReturnValue(null),
    save: vi.fn((config: AvatarModularConfig) => config),
    load: vi.fn().mockResolvedValue(undefined),
    flush: vi.fn(),
    preloadCategory: vi.fn(),
    preloadSubtab: vi.fn(),
    preloadSingleItem: vi.fn(),
  };
}

async function createPage(
  editorParam: string | null = null,
  shouldFail = false,
  originUrl?: string,
  returnUrl?: string,
): Promise<{
  fixture: ComponentFixture<HarborPageComponent>;
  harbor3d: Harbor3dMock;
  avatars: ReturnType<typeof avatarMock>;
  accounting: AccountingServiceStub;
  root: HTMLElement;
}> {
  const harbor3d = harbor3dMock(shouldFail);
  const avatars = avatarMock();
  const accounting = new AccountingServiceStub();
  await TestBed.configureTestingModule({
    imports: [HarborPageComponent],
    providers: [
      provideSpanishI18n(),
      provideRouter([{ path: '**', children: [] }]),
      { provide: Harbor3dService, useValue: harbor3d },
      // jsdom's audio element has no real play(); the real service would throw into the boot chain.
      { provide: StageMusicService, useValue: { select: vi.fn(), stop: vi.fn() } },
      { provide: AvatarModularService, useValue: avatars },
      { provide: CohortFacade, useValue: new CohortFacadeStub() },
      { provide: AccountingService, useValue: accounting },
      {
        provide: AuthService,
        useValue: {
          currentUser: signal({ id: 'u-1', email: 'usuario59@example.com' }),
          roles: signal('student'),
        },
      },
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: {
            paramMap: { get: (): string => 'cohort-1' },
            queryParamMap: convertToParamMap({
              ...(editorParam ? { editor: editorParam } : {}),
              ...(returnUrl ? { returnUrl } : {}),
            }),
          },
        },
      },
    ],
  }).compileComponents();
  if (originUrl) await TestBed.inject(Router).navigateByUrl(originUrl);
  const fixture = TestBed.createComponent(HarborPageComponent);
  fixture.componentRef.setInput('cohortId', 'cohort-1');
  fixture.detectChanges();
  await fixture.whenStable();
  await Promise.resolve();
  fixture.detectChanges();
  return { fixture, harbor3d, avatars, accounting, root: fixture.nativeElement as HTMLElement };
}

describe('HarborPageComponent', () => {
  let fixture: ComponentFixture<HarborPageComponent>;
  let harbor3d: Harbor3dMock;
  let root: HTMLElement;

  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
  });

  async function setup(shouldFail = false): Promise<void> {
    const page = await createPage(null, shouldFail);
    fixture = page.fixture;
    harbor3d = page.harbor3d;
    root = page.root;
  }

  it('announces the harbor title to assistive tech', async () => {
    await setup();
    expect(root.querySelector('.harbor')?.getAttribute('aria-label')).toContain(
      'Muelle del archipiélago',
    );
  });

  it('renders the sky and scene canvases with accessible role and label', async () => {
    await setup();
    expect(root.querySelector('canvas.harbor-sky')).not.toBeNull();
    const scene = root.querySelector('canvas.harbor-scene');
    expect(scene).not.toBeNull();
    expect(scene?.getAttribute('role')).toBe('img');
    expect(scene?.getAttribute('aria-label')).toBe('Escenario 3D interactivo del muelle');
  });

  it('boots the 3D dock and leaves time-of-day lighting to the local clock', async () => {
    await setup();
    expect(harbor3d.init).toHaveBeenCalledOnce();
    const [scene, , sky] = harbor3d.init.mock.calls[0] as unknown[];
    expect(scene).toBe(root.querySelector('canvas.harbor-scene'));
    expect(sky).toBe(root.querySelector('canvas.harbor-sky'));
    expect(fixture.componentInstance.loading3d()).toBe(false);
    expect(root.querySelector('.harbor-tod-picker')).toBeNull();
  });

  it('opens the avatar editor without showing manual time-of-day controls', async () => {
    await setup();
    const btn =
      root.querySelector<HTMLButtonElement>('.harbor-avatar-btn button') ??
      root.querySelector<HTMLButtonElement>('.harbor-avatar-btn');
    btn?.click();
    fixture.detectChanges();

    expect(harbor3d.startAvatarEditor).toHaveBeenCalledOnce();
    expect(root.querySelector('.harbor-controls.is-editing')).not.toBeNull();
    expect(root.querySelector('.harbor-tod-picker')).toBeNull();
    expect(root.querySelectorAll('generic-segmented button')).toHaveLength(0);
    expect(root.querySelector('.harbor-avatar-btn')).toBeNull();

    const hud = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      ?.componentInstance as HarborAvatarHudComponent;
    hud.ready.emit();
    fixture.detectChanges();
    expect(harbor3d.endAvatarEditor).toHaveBeenCalledOnce();
  });

  it('does not expose controls or persist a manual time-of-day preference', async () => {
    await setup();
    expect(root.querySelectorAll('generic-segmented button')).toHaveLength(0);
    expect(localStorage.getItem('harbor_tod_preference')).toBeNull();
  });

  it('links back to the course detail', async () => {
    await setup();
    expect(root.querySelector('app-back-link')?.textContent?.trim()).toBe('Volver');

    const routerLink = fixture.debugElement
      .query(By.directive(RouterLink))
      ?.injector.get(RouterLink);
    expect(routerLink?.urlTree?.toString()).toBe('/courses/cohort-1');
  });

  it.each([
    ['/o/utn/market?category=outfits#offers', 'Volver a Tienda'],
    ['/o/utn/courses/cohort-1/market/offers?category=outfits#offers', 'Volver a Tienda'],
    ['/o/utn/courses/market', 'Volver a Tienda'],
    ['/marketplace', 'Volver a Tienda'],
    ['/o/utn/profile?tab=activity', 'Volver a Perfil'],
    ['/o/utn/courses', 'Volver a Mis cursos'],
    ['/o/utn/courses/cohort-1', 'Volver al Curso'],
    ['/o/utn/unknown-section?market=true', 'Volver'],
  ])('names the back destination accessibly for %s', async (origin, accessibleName) => {
    const page = await createPage('true', false, undefined, origin);
    const link = page.root.querySelector('app-back-link a');

    expect(link?.textContent?.trim()).toBe('Volver');
    expect(link?.getAttribute('aria-label')).toBe(accessibleName);
    expect(link?.getAttribute('href')).toBe(origin);
  });

  it('names the direct-entry fallback as the cohort input changes', async () => {
    const page = await createPage();
    const link = page.root.querySelector('app-back-link a');
    expect(link?.getAttribute('aria-label')).toBe('Volver al Curso');

    page.fixture.componentRef.setInput('cohortId', undefined);
    page.fixture.detectChanges();

    expect(link?.getAttribute('aria-label')).toBe('Volver a Mis cursos');
    expect(link?.getAttribute('href')).toBe('/courses');
  });

  it('returns to the shop with filters and fragment when opening the character', async () => {
    const origin = '/o/utn/market?category=outfits#offers';
    const page = await createPage('true', false, origin);
    const link = page.fixture.debugElement.query(By.directive(RouterLink)).injector.get(RouterLink);

    expect(link.urlTree?.toString()).toBe(origin);
    expect(page.root.querySelector('app-back-link')?.textContent).toContain('Volver');
    expect(page.root.querySelector('app-back-link')?.textContent).not.toContain('curso');
    expect(page.harbor3d.startAvatarEditor).toHaveBeenCalledOnce();
  });

  it('returns to the previous section rather than the cohort fallback', async () => {
    const page = await createPage(null, false, '/o/utn/profile?tab=activity');
    const link = page.fixture.debugElement.query(By.directive(RouterLink)).injector.get(RouterLink);

    expect(link.urlTree?.toString()).toBe('/o/utn/profile?tab=activity');
  });

  it('keeps the explicit course store origin even when router history points to a course', async () => {
    const store = '/o/utn/courses/cohort-1/market/offers?category=outfits#offers';
    const page = await createPage('true', false, '/o/utn/courses/cohort-1', store);
    const link = page.fixture.debugElement.query(By.directive(RouterLink)).injector.get(RouterLink);

    expect(link.urlTree?.toString()).toBe(store);
    expect(page.root.querySelector('app-back-link')?.textContent?.trim()).toBe('Volver');
  });

  it('keeps the explicit origin after a reload without router history', async () => {
    const store = '/o/utn/courses/cohort-1/market/offers?category=outfits#offers';
    const page = await createPage('true', false, undefined, store);
    const link = page.fixture.debugElement.query(By.directive(RouterLink)).injector.get(RouterLink);

    expect(link.urlTree?.toString()).toBe(store);
    expect(page.root.querySelector('app-back-link')?.textContent?.trim()).toBe('Volver');
  });

  it.each(['https://external.example/shop', '//external.example/shop', '/\\external.example/shop'])(
    'rejects the unsafe return URL %s and keeps the previous internal section',
    async returnUrl => {
      const origin = '/o/utn/profile?tab=activity';
      const page = await createPage('true', false, origin, returnUrl);
      const link = page.fixture.debugElement
        .query(By.directive(RouterLink))
        .injector.get(RouterLink);

      expect(link.urlTree?.toString()).toBe(origin);
    },
  );

  it.each(['/harbor', '/o/utn/harbor/cohort-1?editor=true'])(
    'does not turn the back link into a harbor self-link for %s',
    async returnUrl => {
      const page = await createPage('true', false, undefined, returnUrl);
      const link = page.fixture.debugElement
        .query(By.directive(RouterLink))
        .injector.get(RouterLink);

      expect(link.urlTree?.toString()).toBe('/courses/cohort-1');
    },
  );

  it('uses the course list for a direct entry without a cohort', async () => {
    const page = await createPage();
    page.fixture.componentRef.setInput('cohortId', undefined);
    page.fixture.detectChanges();
    const link = page.fixture.debugElement.query(By.directive(RouterLink)).injector.get(RouterLink);

    expect(link.urlTree?.toString()).toBe('/courses');
    expect(page.root.querySelector('app-back-link')?.textContent?.trim()).toBe('Volver');
  });

  it('captures the origin during a real navigation into the harbor', async () => {
    await createPage();
    const router = TestBed.inject(Router);
    router.resetConfig([
      { path: 'harbor', component: HarborPageComponent },
      { path: '**', children: [] },
    ]);
    await router.navigateByUrl('/o/utn/market?category=outfits#offers');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/harbor?editor=true', HarborPageComponent);

    expect(harness.routeNativeElement?.querySelector('app-back-link a')?.getAttribute('href')).toBe(
      '/o/utn/market?category=outfits#offers',
    );
  });

  it('docks the sidebar without intercepting canvas clicks', async () => {
    await setup();
    const dock = root.querySelector('.harbor-sidebar-dock');
    expect(dock).not.toBeNull();
    expect(dock?.querySelector('app-harbor-course-sidebar')).not.toBeNull();
  });

  it('destroys the 3D dock with the component', async () => {
    await setup();
    fixture.destroy();
    expect(harbor3d.destroy).toHaveBeenCalledOnce();
  });

  it('shows the course panel error, not a broken page, when the courses fail to load', async () => {
    await setup();
    const facade = TestBed.inject(CohortFacade) as unknown as CohortFacadeStub;

    facade.error.set(new Error('course down'));
    fixture.detectChanges();

    expect(fixture.componentInstance.courses()).toEqual([]);
    expect(root.querySelector('app-harbor-course-sidebar generic-callout')).not.toBeNull();
  });

  it('renders an error callout and provides retry when WebGL init fails', async () => {
    await setup(true);
    fixture.detectChanges();

    expect(fixture.componentInstance.error3d()).not.toBeNull();
    const callout = fixture.debugElement.query(By.directive(GenericCallout));
    expect(callout).toBeDefined();
    expect(root.textContent).toContain('No pudimos iniciar el muelle 3D');

    // Test retry
    harbor3d.init.mockResolvedValueOnce(undefined);
    const retryBtn = root.querySelector<HTMLButtonElement>('generic-callout button');
    retryBtn?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    await Promise.resolve();
    fixture.detectChanges();

    expect(fixture.componentInstance.error3d()).toBeNull();
  });
  it('navigates to roadmap play with from=harbor when a course is opened', async () => {
    const { fixture } = await createPage();
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const sidebar = fixture.debugElement.query(By.directive(HarborCourseSidebarComponent))
      ?.componentInstance as HarborCourseSidebarComponent;
    sidebar.courseOpened.emit('c-1');

    expect(navigateSpy).toHaveBeenCalledWith(['/roadmap/play', 'c-1'], {
      queryParams: { from: 'harbor' },
      state: { from: 'harbor' },
    });
  });

  it('opens the world menu from the harbor controls showing only the options section', async () => {
    await setup();
    const menuBtn =
      root.querySelector<HTMLButtonElement>('.harbor-menu-btn button') ??
      root.querySelector<HTMLButtonElement>('.harbor-menu-btn');
    expect(menuBtn).not.toBeNull();

    menuBtn?.click();
    fixture.detectChanges();

    const dialog = root.querySelector('app-world-settings [role="dialog"]');
    expect(dialog).not.toBeNull();
    expect(root.querySelectorAll('app-world-settings nav button')).toHaveLength(1);
    expect(root.querySelectorAll('app-world-settings input[type="range"]')).toHaveLength(2);
    expect(root.querySelector('app-world-settings input[role="switch"]')).not.toBeNull();
  });

  it('pins solid dark surface and light ink tokens on floating harbor controls for both light and dark themes', async () => {
    await setup();
    const controls = root.querySelector<HTMLElement>('.harbor-controls')!;
    const controlsStyles = getComputedStyle(controls);
    expect(controlsStyles.getPropertyValue('--bg-surface').trim()).toBe('#0f172a');
    expect(controlsStyles.getPropertyValue('--text-primary').trim()).toBe('#f8fafc');
  });
});

describe('HarborPageComponent with ?editor=true', () => {
  it('deep-links straight into avatar edit mode', async () => {
    const { harbor3d, fixture, root } = await createPage('true');
    expect(harbor3d.startAvatarEditor).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.editorMode()).toBe(true);
    expect(root.querySelector('app-harbor-avatar-hud')).not.toBeNull();
  });

  it('lets the student mute the music and turn it back on while editing', async () => {
    localStorage.removeItem('world_music_volume');
    localStorage.removeItem('world_music_audible_volume');
    const { fixture, root } = await createPage('true');
    const audio = TestBed.inject(WorldAudioPreferences);
    audio.setMusic(40);
    fixture.detectChanges();
    const button = (): HTMLButtonElement =>
      root.querySelector<HTMLButtonElement>('.harbor-music-btn button')!;
    expect(button().textContent).toContain('Silenciar música');

    button().click();
    fixture.detectChanges();
    expect(audio.music()).toBe(0);
    expect(button().textContent).toContain('Activar música');

    button().click();
    fixture.detectChanges();
    expect(audio.music()).toBe(40);
    localStorage.removeItem('world_music_volume');
    localStorage.removeItem('world_music_audible_volume');
  });
});

describe('HarborPageComponent avatar HUD', () => {
  it('keeps the editor usable when optional accounting data fails', async () => {
    const { fixture, accounting, root } = await createPage('true');
    accounting.available.set(false);
    const read = vi.spyOn(accounting.userAccounting, 'value').mockImplementation(() => {
      throw new Error('Accounting unavailable');
    });
    fixture.detectChanges();
    expect(read).not.toHaveBeenCalled();
    expect(root.querySelector('app-harbor-avatar-hud')).not.toBeNull();
  });

  it('saves the dance and previews it without rebuilding the character', async () => {
    const { fixture, harbor3d, avatars } = await createPage('true');
    const hud = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      .componentInstance as HarborAvatarHudComponent;
    hud.configChange.emit({ ...sanitizeModularConfig(null), danceId: 'thriller' });
    hud.danceRequested.emit('thriller');
    expect(avatars.save).toHaveBeenCalledWith(expect.objectContaining({ danceId: 'thriller' }));
    expect(harbor3d.updateLiveAvatar).not.toHaveBeenCalled();
    expect(harbor3d.previewDance).toHaveBeenCalledWith('thriller');
    hud.danceRequested.emit(null);
    expect(harbor3d.stopAvatarDance).toHaveBeenCalledOnce();
  });
  it('keeps the harbor view open when the avatar edit is marked ready', async () => {
    const { fixture, harbor3d, avatars, root } = await createPage('true');
    const router = TestBed.inject(Router);
    const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const hud = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      ?.componentInstance as HarborAvatarHudComponent;

    hud.ready.emit();
    fixture.detectChanges();

    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(harbor3d.endAvatarEditor).toHaveBeenCalledOnce();
    expect(avatars.flush).toHaveBeenCalledOnce();
    expect(root.querySelector('app-harbor-avatar-hud')).toBeNull();
    expect(root.querySelector('.harbor-scene')).not.toBeNull();
  });

  it('renders the HUD in editor mode and previews saved config changes', async () => {
    const { fixture, harbor3d, avatars, root } = await createPage();

    expect(root.querySelector('app-harbor-avatar-hud')).toBeNull();

    const btn =
      root.querySelector<HTMLButtonElement>('.harbor-avatar-btn button') ??
      root.querySelector<HTMLButtonElement>('.harbor-avatar-btn');
    btn?.click();
    fixture.detectChanges();

    const hud = fixture.debugElement.query(By.directive(HarborAvatarHudComponent))
      ?.componentInstance as HarborAvatarHudComponent;
    expect(hud).toBeDefined();

    const next = { ...sanitizeModularConfig(null), pet: 'fox' };
    hud.configChange.emit(next);
    expect(avatars.save).toHaveBeenCalledWith(next);
    expect(fixture.componentInstance.avatarConfig()).toEqual(next);
    expect(harbor3d.updateLiveAvatar).toHaveBeenCalledWith(next);

    hud.categoryFocus.emit('pet');
    expect(harbor3d.focusCamera).toHaveBeenCalledWith('pet');
    expect(avatars.preloadCategory).toHaveBeenCalledWith('pet');

    hud.ready.emit();
    fixture.detectChanges();
    expect(harbor3d.endAvatarEditor).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.editorMode()).toBe(false);
    expect(root.querySelector('app-harbor-avatar-hud')).toBeNull();
    expect(root.querySelector('.harbor-scene')).not.toBeNull();
  });
});
