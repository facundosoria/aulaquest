import { AttemptLifeOutcomeService } from '../../../challenges/data-access/attempt-life-outcome.service';
import { AttemptLifeOutcomeState } from '../../../challenges/data-access/attempt-life-outcome.models';
import { AttemptEconomicBreakdownService } from '../../../challenges/data-access/attempt-economic-breakdown.service';
import type { AttemptEconomicBreakdownState } from '../../../challenges/data-access/attempt-economic-breakdown.models';
import { Injectable, Signal, Type, computed, signal } from '@angular/core';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { GenericTooltip } from '@2026-p4-fe/ui';
import { Observable, Subject, delayWhen, map, of, throwError } from 'rxjs';
import { HexWorldPageComponent } from './hex-world-page.component';
import type {
  AttachmentMarker,
  ModulePlaced,
  NpcSpot,
  WorldLayout,
} from '../../domain/world-gen/world-gen';
import { World3dService } from '../../engine/world-3d.service';
import { DungeonShop3dService } from '../../engine/dungeon-shop-3d.service';
import { ShopInteriorComponent } from '../../ui/shop-interior/shop-interior.component';
import { ToastService } from '../../../../core/services/toast.service';
import { AvatarModularService } from '../../engine/avatar-modular.service';
import { COURSE_SEED_ID, roadmapSeed } from '../../data-access/mocks/seed';
import type {
  NodeDetail,
  NodeMaterial,
  Progress,
  Roadmap,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import { countableActivityCountOf } from '../../data-access/roadmap/roadmap.models';
import { ChallengeAttemptService } from '../../data-access/challenge-attempt/challenge-attempt.service';
import { VisitService } from '../../data-access/roadmap/visit.service';
import { ChallengeIntroService } from '../../../courses/data-access/challenge-intro.service';
import { ChallengeEntryItemsService } from '../../data-access/challenge-attempt/challenge-entry-items.service';
import { ReservedLivesService } from '../../data-access/lives/reserved-lives.service';
import { NodeFeedbackService } from '../../../challenges/data-access/node-feedback.service';
import { PracticalLaunchHandoff } from '../../../challenges/practical-challenges/data-access/practical-launch-handoff';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { InMemoryRoadmapAdapter } from '../../data-access/roadmap/in-memory-roadmap.adapter';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { ChallengeAudienceService } from '../../../challenges/theoretical-challenges/data-access/challenge-audience.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { afterEach, beforeEach, describe, expect, it, type MockInstance, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { tooltipOf } from '../../../../testing/tooltip.testing';
import { WORLD_BIOMES } from '../../domain/world-gen/world-gen';

/**
 * Engine double shared by the inventory specs. It has to answer `toggleView`, because the page
 * copies the engine's own camera cycle, and the reading calls, because opening the Market
 * finishes the reading in progress.
 */
function worldStub(): Record<string, ReturnType<typeof vi.fn>> {
  return {
    setInStore: vi.fn().mockResolvedValue(undefined),
    refreshAvatar: vi.fn().mockResolvedValue(undefined),
    setControlsBlocked: vi.fn(),
    setRewardChestAvailable: vi.fn(),
    focusNode: vi.fn(),
    setSelectedNode: vi.fn(),
    init: vi.fn().mockResolvedValue(undefined),
    applyTheme: vi.fn(),
    setEffectsEnabled: vi.fn(),
    setGuideNode: vi.fn(),
    refreshVisibility: vi.fn(),
    toggleView: vi.fn().mockReturnValue('first' as const),
    setView: vi.fn().mockImplementation((v: unknown) => v),
    characterPose: vi.fn().mockReturnValue(null),
    placeCharacter: vi.fn().mockReturnValue(true),
    startReading: vi.fn(),
    finishReading: vi.fn(),
    destroy: vi.fn(),
    dispose: vi.fn(),
    celebrateUnlockNode: vi.fn().mockReturnValue(false),
    cancelUnlockCelebration: vi.fn(),
    unlockBannerAnchor: vi.fn().mockReturnValue(null),
  };
}

/** Lets the page finish finding its section, which waits for the data port. */
async function settle(): Promise<void> {
  await new Promise(resolve => setTimeout(resolve, 0));
}

/** Root element of a rendered page. */
function html(fixture: ComponentFixture<HexWorldPageComponent>): HTMLElement {
  return fixture.nativeElement as HTMLElement;
}

async function mountWorldForFeedback(): Promise<ComponentFixture<HexWorldPageComponent>> {
  const mockWorld3d = {
    refreshAvatar: vi.fn().mockResolvedValue(undefined),
    setControlsBlocked: vi.fn(),
    setRewardChestAvailable: vi.fn(),
    focusNode: vi.fn(),
    setSelectedNode: vi.fn(),
    init: vi.fn().mockResolvedValue(undefined),
    setView: vi.fn(),
    applyTheme: vi.fn(),
    setEffectsEnabled: vi.fn(),
    refreshVisibility: vi.fn(),
    finishDialogue: vi.fn(),
    destroy: vi.fn(),
    dispose: vi.fn(),
  };
  await TestBed.configureTestingModule({
    imports: [HexWorldPageComponent],
    providers: [
      {
        provide: AttemptLifeOutcomeService,
        useValue: {
          resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
            of({
              kind: 'confirmed',
              attemptId,
              status: 'CONFIRMED_NO_LOSS',
              outcome: 'no-loss',
              lifeDelta: 0,
              reason: null,
              resultRevision: 1,
              confirmedAt: null,
            }),
        },
      },
      {
        provide: AttemptEconomicBreakdownService,
        useValue: {
          resolve: vi.fn(() =>
            of({ kind: 'unavailable', reason: 'not-found', retryable: true } as const),
          ),
        },
      },
      provideSpanishI18n(),
      provideRouter([]),
      { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
      {
        provide: AuthService,
        useValue: {
          currentUser: signal({ id: 'student-1', role: 'student' }),
          roles: computed(() => 'student'),
        },
      },
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: {
            queryParamMap: { get: (): string | null => null },
            paramMap: {
              get: (key: string): string | null =>
                key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
            },
          },
        },
      },
    ],
  })
    .overrideComponent(HexWorldPageComponent, {
      set: { providers: [{ provide: World3dService, useValue: mockWorld3d }] },
    })
    .compileComponents();
  const fixture = TestBed.createComponent(HexWorldPageComponent);
  fixture.detectChanges();
  if (vi.isFakeTimers()) await vi.advanceTimersByTimeAsync(0);
  else await settle();
  fixture.detectChanges();
  return fixture;
}

describe('PlayComponent', () => {
  it('mounts the world radar with accessible zoom and recenter controls', async () => {
    const fixture = await mountWorldForFeedback();
    await settle();
    fixture.detectChanges();
    const radar = html(fixture).querySelector('app-world-minimap');
    expect(radar).not.toBeNull();
    expect(radar!.querySelector('canvas[role="img"]')).not.toBeNull();
    expect(radar!.querySelector('[aria-label="Acercar minimapa"]')).not.toBeNull();
    expect(radar!.querySelector('[aria-label="Alejar minimapa"]')).not.toBeNull();
    expect(radar!.querySelector('[aria-label="Centrar en mi personaje"]')).not.toBeNull();
  });

  // The world only needs the avatar lookup to resolve; the global avatar itself is covered by
  // `avatar-modular-save.spec.ts` and the harbor specs.
  const avatarStub = {
    load: vi.fn().mockResolvedValue(undefined),
    read: vi.fn().mockReturnValue(null),
    buildAvatar: vi.fn().mockResolvedValue('Knight'),
  };

  // The HUD renders the level through the t pipe (HU-38).
  beforeEach(() =>
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: avatarStub },
        { provide: StageMusicService, useValue: { select: vi.fn(), stop: vi.fn() } },
      ],
    }),
  );

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });
  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it.each(['light', 'dark'])(
    'keeps building and Menu surfaces on the %s app theme',
    async theme => {
      const documentRoot = document.documentElement;
      const previous = documentRoot.dataset['theme'];
      documentRoot.dataset['theme'] = theme;
      try {
        const fixture = await mountWorldForFeedback();
        const root = html(fixture).querySelector<HTMLElement>('.hex')!;
        expect(root.dataset['theme']).toBeUndefined();
        expect(root.classList.contains('rm-dark')).toBe(false);
        expect(root.querySelector('.node-menu-surface.rm-dark')).toBeNull();
        expect(documentRoot.dataset['theme']).toBe(theme);
      } finally {
        if (previous === undefined) delete documentRoot.dataset['theme'];
        else documentRoot.dataset['theme'] = previous;
      }
    },
  );

  it('allows a challenge while its content chests remain unread', async () => {
    const fixture = await mountWorldForFeedback();
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    const layout = comp.currentLayout()!;
    const unrelatedAttachment = layout.attachments[0];
    if (!unrelatedAttachment)
      throw new Error('the unit seed should include an unread content chest');
    comp.currentLayout.set({
      ...layout,
      attachments: layout.attachments.map(attachment =>
        attachment.attachmentId === unrelatedAttachment.attachmentId
          ? { ...attachment, moduleId: tower.moduleId }
          : attachment,
      ),
    });
    const unreadAttachments = comp
      .currentLayout()!
      .attachments.filter(attachment => attachment.moduleId === tower.moduleId);
    expect(unreadAttachments.length).toBeGreaterThan(0);
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: tower.moduleId,
      type: 'theoretical-challenge',
      challengeId: 'challenge-1',
    } as never);
    const open = vi
      .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
      .mockImplementation(() => undefined);

    comp.openChallenge(tower);

    expect(open).toHaveBeenCalledOnce();
  });

  it('shows what a locked tower is missing, without its name', async () => {
    const fixture = await mountWorldForFeedback();
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    Object.defineProperty(comp, 'unitEntries', {
      value: () => [
        {
          id: tower.moduleId,
          type: 'theoretical-challenge',
          status: 'locked',
          isMandatory: true,
          blockReason: 'prerequisite_pending',
          missing: { op: 'AND', missingElements: [], missingGroups: [], missingXp: 50 },
        },
      ],
    });

    comp.nearTower.set(tower);
    fixture.detectChanges();
    const panel = (fixture.nativeElement as HTMLElement).querySelector('.hud-panel-center');

    expect(panel?.textContent).toContain('Desafío bloqueado');
    expect(panel?.textContent).toContain('50');
    expect(panel?.textContent).not.toContain(tower.title);
  });

  it('does not name a locked tower that has no challenge to open', async () => {
    const fixture = await mountWorldForFeedback();
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    Object.defineProperty(comp, 'unitEntries', {
      value: () => [
        {
          id: tower.moduleId,
          type: 'theoretical-challenge',
          status: 'locked',
          isMandatory: true,
          blockReason: 'prerequisite_pending',
        },
      ],
    });

    comp.challenge.set(tower);
    fixture.detectChanges();
    const panel = (fixture.nativeElement as HTMLElement).querySelector('.hud-panel-center');

    expect(panel?.textContent).toContain('Desafío bloqueado');
    expect(panel?.textContent).not.toContain(tower.title);
  });

  it('opens an exam with the modality the Motor reports, never a guessed one', async () => {
    const fixture = await mountWorldForFeedback();
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: tower.moduleId,
      type: 'boss',
      challengeId: 'challenge-exam',
    } as never);
    const read = vi
      .spyOn(TestBed.inject(ChallengeIntroService), 'modality')
      .mockReturnValue(of('PRACTICAL'));
    const open = vi
      .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
      .mockImplementation(() => undefined);

    comp.openChallenge(tower);

    expect(read).toHaveBeenCalledWith(expect.any(String), 'challenge-exam');
    expect(open).toHaveBeenCalledWith(
      expect.objectContaining({ nodeType: 'practical-challenge', isExam: true }),
    );
  });

  it('refuses to open an exam when its modality cannot be read', async () => {
    const fixture = await mountWorldForFeedback();
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: tower.moduleId,
      type: 'boss',
      challengeId: 'challenge-exam',
    } as never);
    vi.spyOn(TestBed.inject(ChallengeIntroService), 'modality').mockReturnValue(
      throwError(() => new Error('503')),
    );
    const open = vi
      .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
      .mockImplementation(() => undefined);
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');

    comp.openChallenge(tower);

    // Guessing would send a practical exam to the theoretical screen.
    expect(open).not.toHaveBeenCalled();
    expect(toast.mock.calls[0][0]).toContain('modalidad');
  });

  it('marks an unread content objective as reachable', async () => {
    const fixture = await mountWorldForFeedback();
    const objective = fixture.componentInstance.nextObjective();

    expect(objective).not.toBeNull();
    expect(objective?.status).toBe('ready');
  });

  async function mountStudentWorld(
    init: () => Promise<void>,
    role = 'student',
    options: {
      biome?: string;
      canPreviewChallenges?: boolean;
      reservedLife?: { count: number; title: string };
      /** Lives the student owns, for the tests that depend on the gate's lives rule. */
      lives?: number;
      /** Simulates progress that has not arrived yet: the free lives are still unknown. */
      livesUnknown?: boolean;
      /** Changes the roadmap of the data port before the page reads it. */
      prepare?: (port: RoadmapDataPort) => void;
    } = {},
  ): Promise<{
    fixture: ComponentFixture<HexWorldPageComponent>;
    init: MockInstance;
    setBoundarySigns: MockInstance;
  }> {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn(init),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
      setBoundarySigns: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role }),
            roles: computed(() => role),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
        // The read-only challenge preview needs a capability; the test decides whether it has one.
        ...(options.canPreviewChallenges
          ? [{ provide: PermissionsService, useValue: { can: (): boolean => true } }]
          : []),
        // Lives held by open attempts: the real service reads Accounting, which no test mounts.
        {
          provide: ReservedLivesService,
          useValue: {
            reserved: signal(options.reservedLife?.count ?? 0),
            free: signal(0),
            holders: signal(
              options.reservedLife
                ? [{ challengeId: 'chal-open', title: options.reservedLife.title }]
                : [],
            ),
            load: vi.fn().mockResolvedValue(undefined),
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    if (options.lives !== undefined) {
      TestBed.inject(RoadmapDataPort)
        .registerProgress('student-1', COURSE_SEED_ID, 0, undefined, options.lives)
        .subscribe();
    }

    options.prepare?.(TestBed.inject(RoadmapDataPort));

    if (options.livesUnknown) {
      // No progress yet: the screen must not decide anything that depends on the free lives.
      vi.spyOn(TestBed.inject(RoadmapDataPort), 'getProgress').mockReturnValue(
        of(undefined) as never,
      );
    }

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    if (options.biome) fixture.componentRef.setInput('biome', options.biome);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    return { fixture, init: mockWorld3d.init, setBoundarySigns: mockWorld3d.setBoundarySigns };
  }

  describe('signs of the start and end of the unit (HU-64)', () => {
    /** Gives unit u1 its start and end, with a text of the teacher on the start. */
    function withBoundaries(port: RoadmapDataPort): void {
      port.restoreBoundaries(COURSE_SEED_ID, 'u1').subscribe(nodes => {
        const start = nodes.find(node => node.boundary === 'start');
        if (!start) return;
        port
          .updateBoundaryText(COURSE_SEED_ID, 'u1', start.id, {
            name: 'Bienvenidos a Fundamentos',
            description: 'Arrancá por la biblioteca.',
          })
          .subscribe();
      });
    }

    function nearBoundary(init: MockInstance): (boundary: 'start' | 'end' | null) => void {
      const callbacks = init.mock.calls[0][3] as {
        onNearBoundary: (boundary: 'start' | 'end' | null) => void;
      };
      return callbacks.onNearBoundary;
    }

    it('puts the start sign at the first node of the route and the end sign at the last', async () => {
      const { setBoundarySigns } = await mountStudentWorld(() => Promise.resolve(), 'student', {
        prepare: withBoundaries,
      });

      const signs = setBoundarySigns.mock.calls.at(-1)?.[0] as Record<
        'start' | 'end',
        { label: string; anchorId?: string }
      >;
      expect(signs.start.label).toBe('Bienvenidos a Fundamentos');
      expect(signs.end.label).toBe('Felicitaciones');
      // Each sign is tied to a node of the route, a different one for the start and the end.
      expect(signs.start.anchorId).toBeTruthy();
      expect(signs.end.anchorId).toBeTruthy();
      expect(signs.start.anchorId).not.toBe(signs.end.anchorId);
    });

    it('raises no sign in a unit without start or end', async () => {
      const { setBoundarySigns } = await mountStudentWorld(() => Promise.resolve());

      expect(setBoundarySigns.mock.calls.at(-1)?.[0]).toEqual({});
    });

    it("shows the teacher's text by the start sign and the default text by an end without one", async () => {
      const { fixture, init } = await mountStudentWorld(() => Promise.resolve(), 'student', {
        prepare: withBoundaries,
      });
      const near = nearBoundary(init);

      near('start');
      fixture.detectChanges();
      expect(html(fixture).textContent).toContain('Bienvenidos a Fundamentos');
      expect(html(fixture).querySelector('.hud-boundary-text')?.textContent).toContain(
        'Arrancá por la biblioteca.',
      );

      near('end');
      fixture.detectChanges();
      expect(html(fixture).textContent).toContain('Felicitaciones');
      expect(html(fixture).textContent).toContain('Llegaste al final del camino de esta unidad.');

      near(null);
      fixture.detectChanges();
      expect(html(fixture).textContent).not.toContain(
        'Llegaste al final del camino de esta unidad.',
      );
    });
  });

  it('resolves section by ID and configures the biome and title without missing values', async () => {
    const { fixture, init } = await mountStudentWorld(() => Promise.resolve());

    const comp = fixture.componentInstance;
    expect(comp.missing()).toBe(false);
    expect(comp.title()).toContain('Fundamentos');
    expect(init).toHaveBeenCalled();
  });

  it.each(WORLD_BIOMES)(
    'loads the organic hex terrain in the actual %s course world',
    async biome => {
      const { fixture, init } = await mountStudentWorld(() => Promise.resolve(), 'student', {
        biome,
      });
      const layout = fixture.componentInstance.currentLayout()!;

      expect(layout.terrain?.style).toBe(biome);
      expect(layout.terrain!.cells.length).toBeGreaterThan(0);
      expect(layout.terrain!.stairs.length).toBeGreaterThan(0);
      expect(init).toHaveBeenCalledWith(
        expect.any(HTMLCanvasElement),
        layout,
        expect.anything(),
        expect.anything(),
        expect.anything(),
      );
    },
  );

  it('announces a failed reading-progress query and retries the read without restarting the world', async () => {
    const { fixture, init } = await mountStudentWorld(() => Promise.resolve());
    const port = TestBed.inject(RoadmapDataPort);
    const read = vi
      .spyOn(port, 'getSectionReadingProgress')
      .mockReturnValueOnce(throwError(() => new Error('PRIVATE')));
    fixture.componentInstance.retryReadingProgress();
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    expect(html(fixture).textContent).toContain('No pudimos consultar tu progreso de lectura');
    expect(html(fixture).textContent).not.toContain('PRIVATE');
    const callout = Array.from(html(fixture).querySelectorAll('generic-callout')).find(el =>
      el.textContent?.includes('No pudimos consultar tu progreso de lectura'),
    );
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    expect(read).toHaveBeenCalledTimes(2);
    expect(html(fixture).textContent).not.toContain('No pudimos consultar tu progreso de lectura');
    expect(init).toHaveBeenCalledTimes(1);
  });

  it('treats an expected 403 reading-progress answer as no data, not as a failed read', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve());
    const port = TestBed.inject(RoadmapDataPort);
    vi.spyOn(port, 'getSectionReadingProgress').mockReturnValueOnce(
      throwError(() => ({ status: 403, code: 'student.not-enrolled' })),
    );
    fixture.componentInstance.retryReadingProgress();
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    expect(html(fixture).textContent).not.toContain('No pudimos consultar tu progreso de lectura');
  });

  it('does not ask the student-only reading-progress endpoint in a teacher preview', async () => {
    const read = vi.spyOn(InMemoryRoadmapAdapter.prototype, 'getSectionReadingProgress');
    await mountStudentWorld(() => Promise.resolve(), 'teacher');
    expect(read).not.toHaveBeenCalled();
  });

  it('opens the challenge of a tower directly for a teacher, with no detail panel in between', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'teacher', {
      canPreviewChallenges: true,
    });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const button = Array.from(
      html(fixture).querySelectorAll<HTMLElement>('aside.hud-panel-center generic-button'),
    ).find(candidate => candidate.textContent?.includes('Ver desafío'));
    expect(button).toBeDefined();
    button!.querySelector('button')!.click();

    expect(navigate.mock.calls[0]?.[0]).toEqual(['/challenges', expect.any(String), 'preview']);
    expect(navigate.mock.calls[0]?.[1]?.queryParams).toEqual(
      expect.objectContaining({ origin: 'roadmap', nodeId: 'u1-a3' }),
    );
  });

  it('lets a student play the recovery node again after passing it, with the heart challenge', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', { lives: 0 });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'towerDisplayState').mockReturnValue('passed');
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Recuperar vida');
    expect(panel?.textContent).not.toContain('Repetir');
    expect(panel?.textContent).not.toContain('Torre superada');
    expect(panel?.textContent).not.toContain('Ver intentos');
    expect(panel?.textContent).not.toContain('Ver feedback');
  });

  it('offers the recovery again after a failed attempt, without its attempts list', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', { lives: 0 });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'towerDisplayState').mockReturnValue('failed');
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Recuperar vida');
    expect(panel?.textContent).not.toContain('Ver intentos');
    expect(panel?.textContent).not.toContain('Repetir');
  });

  it('waits for the free lives before offering the recovery of a passed tower', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', {
      livesUnknown: true,
    });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'towerDisplayState').mockReturnValue('passed');
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Cargando tus vidas');
    expect(panel?.textContent).not.toContain('Recuperar vida');
    expect(panel?.textContent).not.toContain('Solo sin vidas');
  });

  it('keeps the recovery of a failed tower disabled until the free lives are known', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', {
      livesUnknown: true,
    });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'towerDisplayState').mockReturnValue('failed');
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Cargando tus vidas');
    expect(panel?.textContent).not.toContain('Solo sin vidas');
    const recover = [...(panel?.querySelectorAll('generic-button') ?? [])].find(button =>
      button.textContent?.includes('Recuperar vida'),
    );
    expect(recover?.querySelector('button')?.disabled).toBe(true);
  });

  it('explains a recovery tower before entry and disables it while the student still has lives', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve());
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: tower.moduleId,
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    vi.spyOn(comp, 'recoveryChallengeWaitsForNoLives').mockReturnValue(true);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Recuperación de vida');
    expect(panel?.textContent).toContain('Se habilita cuando te quedás sin vidas');
    const recover = [...(panel?.querySelectorAll('generic-button') ?? [])].find(button =>
      button.textContent?.includes('Recuperar vida'),
    );
    expect(recover?.querySelector('button')?.disabled).toBe(true);
  });

  it('names the challenge holding a reserved life instead of only saying there are no lives', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', {
      reservedLife: { count: 1, title: 'Prueba facil' },
    });
    const comp = fixture.componentInstance;
    comp.nearTower.set(comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('1 vida reservada en «Prueba facil»');
    expect(panel?.textContent).toContain('Ver mis intentos');
  });

  it('no longer offers to repeat a challenge of a normal node once passed', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve());
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'towerDisplayState').mockReturnValue('passed');
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Desafío práctico',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-1',
    } as never);
    comp.nearTower.set(tower);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).toContain('Torre superada');
    expect(panel?.textContent).toContain('Ver feedback');
    expect(panel?.textContent).not.toContain('Repetir');
  });

  it('opens a recovery attempt with the challenge of the node, which the gate may replace', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'student', { lives: 0 });
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    vi.spyOn(comp, 'activityOf').mockReturnValue({
      id: 'u1-a3',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    } as never);
    const attempts = TestBed.inject(ChallengeAttemptService);
    const open = vi.spyOn(attempts, 'open').mockImplementation(() => undefined);

    comp.openChallenge(tower);

    expect(open).toHaveBeenCalledTimes(1);
    const sent = open.mock.calls[0]?.[0] as { challengeId: string; nodeId: string };
    expect(sent.nodeId).toBe('u1-a3');
    // The gate is the one that names the rotated challenge when the attempt is created.
    expect(sent.challengeId).toBe('chal-recovery');
  });

  it('keeps the challenge of the node on a node that is not the recovery one', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve());
    const comp = fixture.componentInstance;
    const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
    const attempts = TestBed.inject(ChallengeAttemptService);
    const open = vi.spyOn(attempts, 'open').mockImplementation(() => undefined);

    comp.openChallenge(tower);

    const sent = open.mock.calls[0]?.[0] as { challengeId: string };
    expect(sent.challengeId).toBe(comp.activityOf('u1-a3')?.challengeId);
  });

  it('keeps the read-only detail as the way in when the teacher cannot preview challenges', async () => {
    const { fixture } = await mountStudentWorld(() => Promise.resolve(), 'teacher');
    const comp = fixture.componentInstance;
    comp.nearTower.set(comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!);
    fixture.detectChanges();

    const panel = html(fixture).querySelector('aside.hud-panel-center');
    expect(panel?.textContent).not.toContain('Ver desafío');
    expect(panel?.textContent).toContain('Ver detalle');
  });

  it('shows the running avatar while the world loads, with the spinner as fallback', async () => {
    const { fixture } = await mountStudentWorld(() => new Promise<void>(() => undefined));
    const el = fixture.nativeElement as HTMLElement;

    expect(el.hasAttribute('data-worlds-header')).toBe(true);
    const loader = el.querySelector('.hex-overlay app-avatar-run-loader');
    expect(loader?.getAttribute('aria-busy')).toBe('true');
    // The world is the backdrop: the loader floats over it without its own card.
    expect(loader?.classList.contains('is-bare')).toBe(true);
    expect(loader?.querySelector('.message')?.textContent?.trim()).toBe('Cargando…');
    // jsdom has no WebGL context: the screen must still say something is happening.
    expect(loader?.querySelector('generic-spinner')).not.toBeNull();
  });

  it('never shows the loader error to the user and offers to retry', async () => {
    const { fixture } = await mountStudentWorld(() =>
      Promise.reject(new Error('WebGL: shader compilation failed at 0x1f')),
    );

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('escenario 3D');
    expect(text).not.toContain('WebGL');
    expect(text).toContain('Reintentar');
  });

  it('says that the challenge is opening while the attempt service is busy', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };
    const opening = signal(false);
    const checkingEntry = signal(false);

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening,
            checkingEntry,
            open: vi.fn(),
            isLocked: (): boolean => opening() || checkingEntry(),
            entryConfirmation: signal(null),
            entryConfirmationItems: signal([]),
            entryConfirmationBlocked: signal([]),
            confirmEntry: vi.fn(),
            cancelEntry: vi.fn(),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: { providers: [{ provide: World3dService, useValue: mockWorld3d }] },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    // The live region is there before the text, so a screen reader announces it when it comes.
    const status = html(fixture).querySelector('[data-testid="challenge-opening-status"]');
    expect(status?.getAttribute('role')).toBe('status');
    expect(html(fixture).querySelector('[data-testid="challenge-opening"]')).toBeNull();

    opening.set(true);
    fixture.detectChanges();

    expect(status?.isConnected).toBe(true);
    expect(status?.textContent).toContain('Abriendo el desafío');

    // The read of the gate and the items, before any question, says it too.
    opening.set(false);
    fixture.detectChanges();
    expect(status?.textContent).not.toContain('Abriendo el desafío');

    checkingEntry.set(true);
    fixture.detectChanges();
    expect(status?.textContent).toContain('Abriendo el desafío');
  });

  describe('tower action while an attempt is being created', () => {
    let routeRoadmapId: string | null = null;
    let routeGroupId: string | null = null;
    const intentos = (req: { url: string }): boolean => req.url.endsWith('/intentos');
    const eligibility = {
      data: { eligible: true, reason: null, challengeId: null, attemptType: 'NORMAL' },
      success: true,
      timestamp: '2026-10-21T00:00:00Z',
    };

    /**
     * @param restrictedIds challenges the audience leaves out for this student; when given, the
     * eligibility batch is replaced by a fake that reports them, so the screen never asks the API.
     */
    async function renderWithRealAttempts(restrictedIds?: readonly string[]): Promise<{
      fixture: ComponentFixture<HexWorldPageComponent>;
      navigate: MockInstance;
      http: HttpTestingController;
    }> {
      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideRouter([]),
          provideHttpClient(),
          provideHttpClientTesting(),
          {
            provide: AttemptLifeOutcomeService,
            useValue: {
              resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
                of({
                  kind: 'confirmed',
                  attemptId,
                  status: 'CONFIRMED_NO_LOSS',
                  outcome: 'no-loss',
                  lifeDelta: 0,
                  reason: null,
                  resultRevision: 1,
                  confirmedAt: null,
                }),
            },
          },
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          ...(restrictedIds
            ? [
                {
                  provide: ChallengeAudienceService,
                  useValue: {
                    restrictedChallenges: (): Signal<ReadonlySet<string>> =>
                      signal(new Set(restrictedIds)).asReadonly(),
                  },
                },
              ]
            : []),
          // No equipped items: the attempt opens without the entry question.
          {
            provide: ChallengeEntryItemsService,
            useValue: {
              forChallenge: (): Observable<{ items: never[]; blocked: never[] }> =>
                of({ items: [], blocked: [] }),
              hasOpenAttempt: (): Observable<boolean> => of(false),
            },
          },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: {
                  get: (key: string): string | null =>
                    key === 'roadmap' ? routeRoadmapId : key === 'group' ? routeGroupId : null,
                },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: { providers: [{ provide: World3dService, useValue: worldStub() }] },
        })
        .compileComponents();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return { fixture, navigate, http: TestBed.inject(HttpTestingController) };
    }

    it('leaves the notice back to the same unit, roadmap and commission', async () => {
      routeRoadmapId = 'r-practice';
      routeGroupId = 'g-2';
      const { fixture, navigate } = await renderWithRealAttempts();
      const comp = fixture.componentInstance as unknown as {
        outOfLives: { set(value: { sectionId: string } | null): void };
        backToRoadmapFromNotice(): void;
      };
      fixture.componentRef.setInput('roadmap', 'r-1');
      await fixture.whenStable();

      comp.outOfLives.set({ sectionId: 'u1-fundamentals' });
      comp.backToRoadmapFromNotice();

      // Without both params the return opens the primary roadmap and another commission.
      expect(navigate).toHaveBeenCalledWith([`/roadmap/play/${COURSE_SEED_ID}/u1-fundamentals`], {
        queryParams: { roadmap: 'r-1', group: 'g-2' },
      });
    });

    it('keeps a challenge the audience leaves out locked on the map, with the notice and no attempt', async () => {
      const { fixture } = await renderWithRealAttempts(['challenge-1']);
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'theoretical-challenge',
        challengeId: 'challenge-1',
      } as never);
      const open = vi.spyOn(TestBed.inject(ChallengeAttemptService), 'open');
      comp.nearTower.set(tower);
      fixture.detectChanges();

      expect(comp.isOpenNode(tower.moduleId)).toBe(false);
      expect(html(fixture).querySelector('.hud-hint')?.textContent?.trim()).toBe(
        'Este desafío está habilitado solo para algunos alumnos del curso. Si creés que es un error, consultá con tu profesor.',
      );
      expect(towerButton(fixture).disabled).toBe(true);
      comp.openChallenge(tower);
      expect(open).not.toHaveBeenCalled();
    });

    /** The native button of the tower action, the one a student actually clicks. */
    function towerButton(fixture: ComponentFixture<HexWorldPageComponent>): HTMLButtonElement {
      const button = html(fixture).querySelector<HTMLButtonElement>(
        'aside.hud-panel-center generic-button button',
      );
      expect(button).not.toBeNull();
      return button!;
    }

    it('re-enters the pending attempt from the rendered button and never repeats the Motor call', async () => {
      const { fixture, navigate, http } = await renderWithRealAttempts();
      const comp = fixture.componentInstance;
      comp.nearTower.set(comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!);
      fixture.detectChanges();

      towerButton(fixture).click();
      // The gate read next to the items, before the question, lets the student in.
      http
        .expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'))
        .flush(eligibility);
      // The student confirms the entry question.
      TestBed.inject(ChallengeAttemptService).confirmEntry();
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledTimes(1);
      http
        .expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'))
        .flush(eligibility);
      expect(http.match(intentos)).toHaveLength(1);

      // The preparing screen is up: the control waits, a click is not a second attempt.
      fixture.detectChanges();
      expect(towerButton(fixture).disabled).toBe(true);

      // The student leaves the screen while the Motor is still creating the attempt.
      TestBed.inject(PracticalLaunchHandoff).leave();
      fixture.detectChanges();
      expect(towerButton(fixture).disabled).toBe(false);

      navigate.mockClear();
      towerButton(fixture).click();

      // reattach() ran: the click went back to the preparing screen, with no second Motor POST.
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate.mock.calls[0][0]).toEqual(['/challenges/practical/attempts', 'pending']);
      http.expectNone(intentos);
      http.expectNone(req => req.method === 'GET' && req.url.endsWith('/eligibility'));
    });

    it('enters without the items when the student declines them, and asks the attempt', async () => {
      const { fixture, navigate, http } = await renderWithRealAttempts();
      const comp = fixture.componentInstance;
      comp.nearTower.set(comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!);
      fixture.detectChanges();

      towerButton(fixture).click();
      // The gate read next to the items, before the question, lets the student in.
      http
        .expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'))
        .flush(eligibility);
      // The student declines the items: the attempt is asked for without them.
      TestBed.inject(ChallengeAttemptService).enterWithoutItems();
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledTimes(1);
      http
        .expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'))
        .flush(eligibility);
      expect(http.match(intentos)).toHaveLength(1);
      expect(TestBed.inject(ChallengeAttemptService).entryConfirmation()).toBeNull();
    });

    it('keeps another tower disabled while a different node is being created', async () => {
      const { fixture, http } = await renderWithRealAttempts();
      const comp = fixture.componentInstance;
      const layout = comp.currentLayout()!;
      comp.nearTower.set(layout.modules.find(m => m.moduleId === 'u1-a3')!);
      fixture.detectChanges();
      towerButton(fixture).click();
      // The gate read next to the items, before the question, lets the student in.
      http
        .expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'))
        .flush(eligibility);
      // The student confirms the entry question.
      TestBed.inject(ChallengeAttemptService).confirmEntry();
      await Promise.resolve();
      http.expectOne(req => req.method === 'GET' && req.url.endsWith('/eligibility'));
      TestBed.inject(PracticalLaunchHandoff).leave();

      const other = layout.modules.find(m => m.moduleId === 'u1-a4');
      expect(other).toBeDefined();
      comp.nearTower.set(other!);
      fixture.detectChanges();

      expect(towerButton(fixture).disabled).toBe(true);
    });
  });

  it('refreshes progress when the world opens, so returning from an attempt updates the island', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const refresh = vi.spyOn(TestBed.inject(RoadmapStore), 'refreshProgress');
    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();

    expect(refresh).toHaveBeenCalled();
  });

  it('forces the biome from ?biome= (preview while the backend does not store it, D4)', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (key: string): string | null => (key === 'biome' ? 'space' : null),
              },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();

    const comp = fixture.componentInstance;
    expect(comp.currentBiome()).toBe('space');
    expect(mockWorld3d.init).toHaveBeenCalledWith(
      expect.anything(),
      expect.objectContaining({ biome: 'space' }),
      expect.anything(),
      expect.anything(),
      expect.anything(),
    );
  });

  it('rebuilds the world when the biome input changes (component input binding)', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: { providers: [{ provide: World3dService, useValue: mockWorld3d }] },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    expect(mockWorld3d.init).toHaveBeenCalledTimes(1);
    const firstCanvas = mockWorld3d.init.mock.calls[0]?.[0] as HTMLCanvasElement;

    // A new biome (e.g. the teacher changed it, or `?biome=` preview) rebuilds the island once.
    fixture.componentRef.setInput('biome', 'lava');
    fixture.detectChanges();
    await settle();

    expect(mockWorld3d.destroy).toHaveBeenCalledTimes(1);
    expect(mockWorld3d.init).toHaveBeenCalledTimes(2);
    expect(fixture.componentInstance.currentBiome()).toBe('lava');
    // The teardown loses the WebGL context of the canvas, so the new island gets a fresh one.
    const nextCanvas = mockWorld3d.init.mock.calls[1]?.[0] as HTMLCanvasElement;
    const host = fixture.nativeElement as HTMLElement;
    expect(nextCanvas).not.toBe(firstCanvas);
    expect(host.querySelectorAll('canvas.hex-canvas')).toHaveLength(1);
    expect(host.contains(nextCanvas)).toBe(true);
  });

  it('retries a failed world build in place without reloading the document', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi
        .fn()
        .mockRejectedValueOnce(new Error('WebGL context lost'))
        .mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: { providers: [{ provide: World3dService, useValue: mockWorld3d }] },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    expect(fixture.componentInstance.error()).not.toBe('');

    fixture.componentInstance.retryWorld();
    await settle();

    expect(mockWorld3d.destroy).toHaveBeenCalledTimes(1);
    expect(mockWorld3d.init).toHaveBeenCalledTimes(2);
    expect(fixture.componentInstance.error()).toBe('');
  });

  it('the guide is Archibaldo, the same in every course and biome, also on the pirate island', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      startDialogue: vi.fn(),
      finishDialogue: vi.fn(),
      npcReact: vi.fn(),
      startReading: vi.fn(),
      finishReading: vi.fn(),
      startCelebration: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };
    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (key: string): string | null => (key === 'biome' ? 'pirate' : null),
              },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    const el = fixture.nativeElement as HTMLElement;
    const layout = mockWorld3d.init.mock.calls[0][1] as WorldLayout;
    const callbacks = mockWorld3d.init.mock.calls[0][3] as {
      onNearNpc: (npc: NpcSpot | null) => void;
    };
    const librarian = layout.npcs.find(n => n.role === 'librarian')!;

    // The guide of the pirate island is Archibaldo too (no captain any more)
    expect(librarian.character.name).toBe('npc.name.archibaldo');

    mockWorld3d.startDialogue.mockReturnValue(librarian);
    callbacks.onNearNpc(librarian);
    fixture.detectChanges();
    expect(el.querySelector('.npc-prompt')?.textContent).toContain('Archibaldo');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
    fixture.detectChanges();
    expect(el.querySelector('.npc-dialogue-name')?.textContent).toContain('Archibaldo');
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.npc-dialogue-text')?.textContent).toContain('Soy Archibaldo');
  });

  it('interacts with a wandering professor NPC and displays a random dialogue line', async () => {
    const mockWorld3d = {
      setInteractionTarget: vi.fn(),
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      toggleView: vi.fn().mockReturnValue('first' as const),
      setView: vi.fn().mockImplementation((v: unknown) => v),
      startDialogue: vi.fn(),
      finishDialogue: vi.fn(),
      npcReact: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      startReading: vi.fn(),
      finishReading: vi.fn(),
      startCelebration: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };
    const profCharacter = {
      professorId: 'prof-777',
      professorName: 'Carlos Gómez',
      avatar: null,
      dialogues: ['¡Hola, qué tal el práctico!'],
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    const el = fixture.nativeElement as HTMLElement;
    const callbacks = mockWorld3d.init.mock.calls[0][3] as {
      onNearNpc: (npc: NpcSpot | null) => void;
    };

    const profSpot: NpcSpot = {
      q: 0,
      r: 0,
      patrolTo: { q: 1, r: 0 },
      model: '',
      role: 'professor',
      moduleId: 'prof-777',
      character: {
        name: 'professor',
        displayName: 'Prof. Carlos Gómez',
        kind: 'adventurer',
        file: '',
        emoji: '🎓',
        greeting: '¡Hola!',
      },
    };
    profSpot.professor = profCharacter;
    profSpot.dialogues = profCharacter.dialogues;

    mockWorld3d.startDialogue.mockReturnValue(profSpot);
    const layout = mockWorld3d.init.mock.calls[0][1] as WorldLayout;
    const tower = layout.modules.find(m => !m.moduleId.startsWith('__'))!;
    fixture.componentInstance.nearTower.set(tower);
    fixture.componentInstance.nearMarket.set(
      layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    callbacks.onNearNpc(profSpot);
    fixture.detectChanges();

    expect(el.querySelector('.npc-prompt')?.textContent).toContain('Carlos Gómez');

    expect(mockWorld3d.setInteractionTarget).toHaveBeenLastCalledWith({
      kind: 'npc',
      id: profSpot.moduleId,
    });

    callbacks.onNearNpc(null);
    fixture.detectChanges();
    expect(el.querySelector('.npc-prompt')).toBeNull();
    callbacks.onNearNpc(profSpot);
    fixture.detectChanges();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
    fixture.detectChanges();

    expect(el.querySelector('.npc-dialogue-name')?.textContent).toContain('Carlos Gómez');
    expect(mockWorld3d.setInteractionTarget).toHaveBeenLastCalledWith(null);
    el.querySelector<HTMLButtonElement>('.npc-dialogue-body')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.npc-dialogue-text')?.textContent).toContain(
      '¡Hola, qué tal el práctico!',
    );

    el.querySelector<HTMLButtonElement>('.npc-dialogue-close')!.click();
    fixture.detectChanges();
    expect(mockWorld3d.finishDialogue).toHaveBeenCalled();
  });

  it('space: the librarian talk works with the keyboard only (T-69.1)', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      startDialogue: vi.fn(),
      finishDialogue: vi.fn(),
      npcReact: vi.fn(),
      startReading: vi.fn(),
      finishReading: vi.fn(),
      startCelebration: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (key: string): string | null => (key === 'biome' ? 'space' : null),
              },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();
    await settle();
    const el = fixture.nativeElement as HTMLElement;
    const layout = mockWorld3d.init.mock.calls[0][1] as WorldLayout;
    const callbacks = mockWorld3d.init.mock.calls[0][3] as {
      onNearNpc: (npc: NpcSpot | null) => void;
    };
    const librarian = layout.npcs.find(n => n.role === 'librarian')!;
    mockWorld3d.startDialogue.mockReturnValue(librarian);
    const openChallenge = vi.spyOn(component, 'openChallenge').mockImplementation(() => undefined);
    const text = (): string => el.querySelector('.npc-dialogue-text')?.textContent?.trim() ?? '';
    const options = (): HTMLButtonElement[] => [
      ...el.querySelectorAll<HTMLButtonElement>('.npc-dialogue-options button'),
    ];
    const press = (key: string, target: EventTarget = document): KeyboardEvent => {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };

    // E opens the talk; Enter does not: it only continues a talk that is already open
    callbacks.onNearNpc(librarian);
    fixture.detectChanges();
    press('Enter');
    expect(el.querySelector('app-npc-dialogue')).toBeNull();
    press('e');
    expect(el.querySelector('app-npc-dialogue')).not.toBeNull();
    await fixture.whenStable();
    const box = el.querySelector<HTMLElement>('[role="dialog"]')!;
    expect(document.activeElement).toBe(box);

    // With the contents list open the box makes room for it instead of covering it
    const talkHost = (): Element => el.querySelector('app-npc-dialogue')!;
    component.contentsOpen.set(false);
    fixture.detectChanges();
    expect(talkHost().classList).not.toContain('hud-dialogue-beside-contents');
    component.contentsOpen.set(true);
    fixture.detectChanges();
    expect(talkHost().classList).toContain('hud-dialogue-beside-contents');

    // Enter shows the whole line, then "Seguir" moves on to the next one
    const first = (press('Enter'), text());
    expect(options().some(b => b.textContent?.includes('Seguir'))).toBe(true);
    press('Enter');
    expect(text()).not.toBe(first);

    // No key along the way opened the shop or the challenge; Escape leaves the talk
    expect(component.inShop()).toBe(false);
    expect(openChallenge).not.toHaveBeenCalled();
    press('Escape');
    expect(mockWorld3d.finishDialogue).toHaveBeenCalled();
    expect(el.querySelector('app-npc-dialogue')).toBeNull();
  });

  it('says «not found» for an id that is no unit, instead of picking one by its number', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'unidad-2' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();

    const comp = fixture.componentInstance;
    expect(comp.missing()).toBe(true);
    expect(comp.activeUnitId()).toBe('');
    expect(mockWorld3d.init).not.toHaveBeenCalled();
  });

  it('plays a section of a course created in the node model (not in the legacy model)', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };
    let courseId = '';
    let sectionId = '';

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? courseId : key === 'sectionId' ? sectionId : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();
    const port = TestBed.inject(RoadmapDataPort);
    port.createCourse('Álgebra').subscribe(c => (courseId = c.courseCohortId));
    port
      .addSection(courseId, { name: 'Matrices', xpThreshold: 0 })
      .subscribe(s => (sectionId = s.id));

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();

    const comp = fixture.componentInstance;
    expect(comp.missing()).toBe(false);
    expect(comp.title()).toBe('Matrices');
    expect(comp.aid()).toBe(courseId);
    expect(mockWorld3d.init).toHaveBeenCalled();
  });

  it('the way back from the world points to My courses, not to the 3D city', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();

    const html = fixture.nativeElement as HTMLElement;
    const returns = [...html.querySelectorAll('[routerlink="/courses"]')];
    expect(returns.length).toBeGreaterThan(0);
    expect(returns.some(a => a.textContent?.includes('Mis cursos'))).toBe(true);
    expect(html.textContent).not.toContain('Ciudad 3D');
  });

  it('has one level 1 heading and the HUD panels below it at level 2 (a11y, T-26.2)', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    fixture.componentInstance.contentsOpen.set(true);
    fixture.detectChanges();

    const html = fixture.nativeElement as HTMLElement;
    const pageHeadings = html.querySelectorAll('[role="heading"][aria-level="1"]');
    const panelHeadings = [...document.querySelectorAll('.hud-title [role="heading"]')];
    expect(pageHeadings).toHaveLength(1);
    expect(pageHeadings[0].textContent?.trim()).not.toBe('');
    expect(panelHeadings.length).toBeGreaterThan(0);
    expect(panelHeadings.every(h => h.getAttribute('aria-level') === '2')).toBe(true);
  });

  it('keeps the character and the camera free while the unit node list is open', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      setView: vi.fn(),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    component.contentsOpen.set(true);
    fixture.detectChanges();
    expect(mockWorld3d.setControlsBlocked).toHaveBeenLastCalledWith(false);

    // A click on the map (outside the panel) leaves the list open: it drags the camera instead.
    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    document.body.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    expect(component.contentsOpen()).toBe(true);
    expect(document.querySelector('#unit-contents-panel')).not.toBeNull();
  });

  it('toggles the visual effects when clicking the FX button', async () => {
    const mockWorld3d = {
      refreshAvatar: vi.fn().mockResolvedValue(undefined),
      setControlsBlocked: vi.fn(),
      setRewardChestAvailable: vi.fn(),
      focusNode: vi.fn(),
      setSelectedNode: vi.fn(),
      init: vi.fn().mockResolvedValue(undefined),
      applyTheme: vi.fn(),
      setEffectsEnabled: vi.fn(),
      refreshVisibility: vi.fn(),
      destroy: vi.fn(),
      dispose: vi.fn(),
      toggleView: vi.fn().mockReturnValue('first'),
      setView: vi.fn().mockImplementation((v: unknown) => v),
      celebrateUnlockNode: vi.fn().mockReturnValue(false),
      cancelUnlockCelebration: vi.fn(),
      unlockBannerAnchor: vi.fn().mockReturnValue(null),
    };

    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: {
          providers: [{ provide: World3dService, useValue: mockWorld3d }],
        },
      })
      .compileComponents();

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();

    const comp = fixture.componentInstance;
    expect(comp.theme.effects()).toBe(true);

    // The effects switch lives in the HUD's Settings menu.
    const html = fixture.nativeElement as HTMLElement;
    const openSettings = (): void => {
      [...html.querySelectorAll('button')]
        .find(b => b.getAttribute('aria-label') === 'Menú')
        ?.click();
      fixture.detectChanges();
    };
    openSettings();
    [...html.querySelectorAll<HTMLButtonElement>('app-world-settings nav button')]
      .find(button => button.textContent?.includes('Efectos'))
      ?.click();
    fixture.detectChanges();
    const fxSwitch = html.querySelector<HTMLInputElement>(
      'app-world-settings input[type=checkbox]',
    )!;
    expect(fxSwitch.checked).toBe(true);
    fxSwitch.click();
    fixture.detectChanges();
    expect(comp.theme.effects()).toBe(false);
    expect(mockWorld3d.setEffectsEnabled).toHaveBeenCalledWith(false);
    fxSwitch.click();
    fixture.detectChanges();
    expect(comp.theme.effects()).toBe(true);
    expect(mockWorld3d.setEffectsEnabled).toHaveBeenCalledWith(true);
  });

  describe('content chest detail (HU-05)', () => {
    async function openSection(
      sectionId: string,
      adapter: Type<RoadmapDataPort> = InMemoryRoadmapAdapter,
      role = 'student',
    ): Promise<ComponentFixture<HexWorldPageComponent>> {
      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: adapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role }),
              roles: computed(() => role),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? sectionId : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [
              {
                provide: World3dService,
                useValue: {
                  ...worldStub(),
                  setSelectedNode: vi.fn(),
                  init: vi.fn().mockResolvedValue(undefined),
                  setView: vi.fn(),
                  applyTheme: vi.fn(),
                  setEffectsEnabled: vi.fn(),
                  refreshVisibility: vi.fn(),
                  startReading: vi.fn(),
                  finishReading: vi.fn(),
                  startCelebration: vi.fn(),
                  destroy: vi.fn(),
                  dispose: vi.fn(),
                },
              },
            ],
          },
        })
        .compileComponents();
      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      return fixture;
    }

    /** The chest of a node, as the 3D engine reports it when the avatar walks up to it. */
    function chestOf(nodeId: string, sectionId: string): AttachmentMarker {
      return {
        q: 0,
        r: 0,
        model: 'chest',
        ox: 0,
        oz: 0,
        rotY: 0,
        sectionId,
        moduleId: `${sectionId}-a2`,
        attachmentId: nodeId,
        title: 'Introducción de la unidad',
        description: '',
        type: 'document',
      };
    }

    async function walkUpTo(
      fixture: ComponentFixture<HexWorldPageComponent>,
      chest: AttachmentMarker,
    ): Promise<HTMLElement> {
      fixture.componentInstance.near.set(chest);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('shows title, type and a pending status in text for an unlocked chest', async () => {
      const fixture = await openSection('u1');

      const html = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      expect(html.textContent).toContain('Introducción de la unidad');
      expect(html.textContent).toContain('Obligatorio');
      expect(html.textContent).toContain('Pendiente');
      expect(html.textContent).toContain('Leer');
    });

    it('shows a read-only preview for a teacher, without reading or solving', async () => {
      const fixture = await openSection('u1', InMemoryRoadmapAdapter, 'teacher');

      const html = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      expect(html.textContent).toContain('Vista previa del docente');
      expect(html.textContent).not.toContain('Leer');
    });

    it('shows a teacher the detail of the chest and a button to see its content', async () => {
      const fixture = await openSection('u1', InMemoryRoadmapAdapter, 'teacher');

      const html = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      expect(html.textContent).toContain('Ver contenido');
      expect(html.textContent).toContain('Vista previa del docente');
      // A student reads; a teacher only looks.
      expect(html.textContent).not.toContain('Leer');
    });

    it('marks a chest read only once the backend confirms it, and retries a failed one', async () => {
      const fixture = await openSection('u1');
      const component = fixture.componentInstance;
      const confirms: (() => void)[] = [];
      const markContentRead = vi
        .spyOn(TestBed.inject(RoadmapStore), 'markContentRead')
        .mockImplementation((_nodeId: string, onOk?: () => void) => {
          confirms.push(onOk ?? ((): void => undefined));
        });
      const chest = chestOf('u1-a1', 'u1');
      const element = await walkUpTo(fixture, chest);
      const nodeStatus = (): string =>
        element.querySelector('.node-status-badge')?.textContent?.trim() ?? '';
      expect(component.visitedIds()).not.toContain('u1-a1');
      expect(nodeStatus()).toBe('Pendiente de lectura');

      component.startReading(chest);
      component.finishReading();
      fixture.detectChanges();

      // The POST has not answered: nothing says it was read yet.
      expect(markContentRead).toHaveBeenCalledTimes(1);
      expect(component.visitedIds()).not.toContain('u1-a1');
      expect(nodeStatus()).toBe('Pendiente de lectura');

      // It failed (the store says why): finishing the reading again registers it again.
      component.startReading(chest);
      component.finishReading();
      expect(markContentRead).toHaveBeenCalledTimes(2);

      confirms[1]();
      fixture.detectChanges();
      expect(component.visitedIds()).toContain('u1-a1');
      expect(nodeStatus()).toBe('Leído');
    });

    it('says a tower without a challenge is not available instead of playing a local quiz', async () => {
      const fixture = await openSection('u1');
      const component = fixture.componentInstance;
      const tower = component.currentLayout()!.modules.find(m => !m.moduleId.startsWith('__'));
      if (!tower) throw new Error('the unit has no tower');
      vi.spyOn(component, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'boss',
      } as never);

      component.openChallenge(tower);
      fixture.detectChanges();

      const html = fixture.nativeElement as HTMLElement;
      expect(html.textContent).toContain('Este desafío todavía no está disponible');
      expect(component.passedIds()).not.toContain(tower.moduleId);
    });

    it('lets a teacher open the content and close it without registering a reading', async () => {
      const fixture = await openSection('u1', InMemoryRoadmapAdapter, 'teacher');
      const markContentRead = vi.spyOn(TestBed.inject(RoadmapStore), 'markContentRead');
      const chest = chestOf('u1-a1', 'u1');
      await walkUpTo(fixture, chest);

      fixture.componentInstance.startReading(chest);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      const html = fixture.nativeElement as HTMLElement;
      const button = html.querySelector<HTMLElement>('.hud-panel-reading .hud-btn');
      expect(button?.textContent).toContain('Cerrar');
      expect(html.textContent).not.toContain('Finalizar');

      fixture.componentInstance.finishReading();
      fixture.detectChanges();

      expect(markContentRead).not.toHaveBeenCalled();
      expect(fixture.componentInstance.visitedIds()).not.toContain('u1-a1');
      expect(html.querySelector('.hud-panel-reading')).toBeNull();
    });

    /** A port that records every reading-progress read. */
    const countingReads = (reads: (...args: unknown[]) => void): Type<RoadmapDataPort> =>
      class Counting extends InMemoryRoadmapAdapter {
        override getSectionReadingProgress(
          ...args: Parameters<InMemoryRoadmapAdapter['getSectionReadingProgress']>
        ): ReturnType<InMemoryRoadmapAdapter['getSectionReadingProgress']> {
          reads(...args);
          return super.getSectionReadingProgress(...args);
        }
      };

    it('asks Roadmap for the reading progress of the unit a student plays', async () => {
      const reads = vi.fn();
      const fixture = await openSection('u1', countingReads(reads));
      // The resource starts its stream on a later tick than the one that set the unit.
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(reads).toHaveBeenCalled();
      });
    });

    it('does not ask Roadmap for a reading progress in a teacher preview, which only a student has', async () => {
      const reads = vi.fn();
      const fixture = await openSection('u1', countingReads(reads), 'teacher');
      fixture.detectChanges();
      await settle();
      expect(reads).not.toHaveBeenCalled();
    });

    it('falls back to the roadmap data for a teacher when the backend refuses the detail', async () => {
      class Refusing extends InMemoryRoadmapAdapter {
        override getNodeDetail(): Observable<NodeDetail> {
          return throwError(() => ({ status: 403 }));
        }
      }
      const fixture = await openSection('u1', Refusing, 'teacher');

      const html = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      expect(html.textContent).toContain('Introducción de la unidad');
      expect(html.textContent).toContain('Vista previa del docente');
      expect(html.textContent).not.toContain('No se pudo cargar el contenido');
    });

    it('completes a unit without challenges by reading its chests: it has no tower to pass', async () => {
      class ContentOnly extends InMemoryRoadmapAdapter {
        override getRoadmap(courseId: string): Observable<Roadmap> {
          return super.getRoadmap(courseId).pipe(
            map(roadmap => ({
              ...roadmap,
              sections: roadmap.sections.map(section =>
                section.id === 'u1'
                  ? { ...section, activities: section.activities.filter(a => a.type === 'theory') }
                  : section,
              ),
            })),
          );
        }
      }
      const fixture = await openSection('u1', ContentOnly);
      const component = fixture.componentInstance;
      const layout = (component as unknown as { layout: WorldLayout }).layout;

      expect(component.towerIds()).toEqual([]);
      expect(layout.attachments.length).toBeGreaterThan(0);
      // Its stretch needs nothing to open, and the unit is not done before reading.
      expect(component.isOpenNode('__content_u1')).toBe(true);
      expect(component.allComplete()).toBe(false);

      for (const chest of layout.attachments) {
        component.startReading(chest);
        component.finishReading();
      }
      fixture.detectChanges();

      expect(component.allComplete()).toBe(true);
    });

    it('keeps an already read chest open after the teacher adds an unmet prerequisite', async () => {
      @Injectable()
      class ChangedRule extends InMemoryRoadmapAdapter {
        override getRoadmap(courseId: string): Observable<Roadmap> {
          return super.getRoadmap(courseId).pipe(
            map(roadmap => ({
              ...roadmap,
              connections: [
                ...roadmap.connections,
                { id: 'late-rule', nodeOriginId: 'u1-a7', nodeDestinationId: 'u1-a1' },
              ],
            })),
          );
        }

        override getProgress(studentId: string, courseId: string): Observable<Progress> {
          return super.getProgress(studentId, courseId).pipe(
            map(progress => ({
              ...progress,
              nodes: progress.nodes.map(node =>
                node.nodeId === 'u1-a1' ? { ...node, status: 'completed' as const } : node,
              ),
            })),
          );
        }
      }
      const fixture = await openSection('u1', ChangedRule);
      // The store opens with the roadmap the world already looked up, so the progress read only
      // starts then: one more round lets it answer.
      fixture.detectChanges();
      await settle();
      const component = fixture.componentInstance;
      const store = TestBed.inject(RoadmapStore);

      expect(store.connections()).toContainEqual({
        id: 'late-rule',
        nodeOriginId: 'u1-a7',
        nodeDestinationId: 'u1-a1',
      });
      expect(store.completedNodeIds().has('u1-a1')).toBe(true);
      expect(component.passedIds()).not.toContain('u1-a7');
      expect(component.isOpenNode('u1-a1')).toBe(true);
    });

    it('never shows a chest of a locked unit: the island is blocked instead', async () => {
      const fixture = await openSection('u2');

      fixture.componentInstance.near.set(chestOf('u2-a1', 'u2'));
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      const html = fixture.nativeElement as HTMLElement;
      expect(html.querySelector('generic-empty-state')).toBeTruthy();
      expect(html.textContent).toContain('Esta unidad todavía está bloqueada');
      expect(html.textContent).not.toContain('Introducción de la unidad');
      expect(html.textContent).not.toContain('Leer');
    });

    describe('reading asked from the node list', () => {
      /** The page's list handlers and its pending request, which are not part of its public API. */
      interface NodeMenuApi {
        readFromNodeMenu(nodeId: string): void;
        pickNode(nodeId: string): void;
        pendingRead(): string | null;
      }
      const menu = (fixture: ComponentFixture<HexWorldPageComponent>): NodeMenuApi =>
        fixture.componentInstance as unknown as NodeMenuApi;

      it('opens it on arrival, once the detail of the node is unlocked', async () => {
        const fixture = await openSection('u1');
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        menu(fixture).readFromNodeMenu('u1-a1');
        expect(menu(fixture).pendingRead()).toBe('u1-a1');
        expect(fixture.componentInstance.reading()).toBeNull();
        await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

        expect(fixture.componentInstance.reading()?.attachmentId).toBe('u1-a1');
        expect(menu(fixture).pendingRead()).toBeNull();
      });

      it('opens it right away when the character already stands at the chest', async () => {
        const fixture = await openSection('u1');
        await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

        menu(fixture).readFromNodeMenu('u1-a1');
        fixture.detectChanges();
        await settle();

        expect(fixture.componentInstance.reading()?.attachmentId).toBe('u1-a1');
      });

      it('never opens a reading the node detail does not unlock, and says nothing is pending', async () => {
        class Closed extends InMemoryRoadmapAdapter {
          override getNodeDetail(_courseId: string, nodeId: string): Observable<NodeDetail> {
            return of({ id: nodeId, status: 'locked' });
          }
        }
        const fixture = await openSection('u1', Closed);
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        menu(fixture).readFromNodeMenu('u1-a1');
        await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

        expect(fixture.componentInstance.reading()).toBeNull();
        expect(menu(fixture).pendingRead()).toBeNull();
      });

      it('drops it when another row of the list is picked before arriving', async () => {
        const fixture = await openSection('u1');
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        menu(fixture).readFromNodeMenu('u1-a1');
        menu(fixture).pickNode('u1-a3');
        expect(menu(fixture).pendingRead()).toBeNull();
        // The way to the other node passes by the first chest: nothing opens by surprise.
        await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

        expect(fixture.componentInstance.reading()).toBeNull();
      });

      it('keeps it when the same row is picked again', async () => {
        const fixture = await openSection('u1');
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        menu(fixture).readFromNodeMenu('u1-a1');
        menu(fixture).pickNode('u1-a1');

        expect(menu(fixture).pendingRead()).toBe('u1-a1');
      });
    });

    /** In-memory port whose unlocked node details carry the material the test queues. */
    function adapterServing(materials: (NodeMaterial | undefined)[]): Type<RoadmapDataPort> {
      let calls = 0;
      return class extends InMemoryRoadmapAdapter {
        override getNodeDetail(courseId: string, nodeId: string): Observable<NodeDetail> {
          const material = materials[Math.min(calls++, materials.length - 1)];
          return super
            .getNodeDetail(courseId, nodeId)
            .pipe(
              map(detail =>
                detail.status === 'unlocked'
                  ? { ...detail, material, resourceUrl: 'https://local.example/resource-url' }
                  : detail,
              ),
            );
        }
      };
    }

    const fresh = (accessUrl: string): NodeMaterial => ({
      contentId: 'c-1',
      status: 'published',
      title: 'Guía de Courses',
      type: 'FILE',
      accessUrl,
      accessUrlExpiresAt: '2099-01-01T00:00:00Z',
    });

    function materialLinks(html: HTMLElement): string[] {
      return Array.from(html.querySelectorAll('app-material-access a[href]')).map(
        link => link.getAttribute('href') ?? '',
      );
    }

    /** Walks up to the chest and presses "Leer": the material lives in the reading panel (T-33.4). */
    async function walkUpAndRead(
      fixture: ComponentFixture<HexWorldPageComponent>,
      chest: AttachmentMarker,
    ): Promise<HTMLElement> {
      const html = await walkUpTo(fixture, chest);
      fixture.componentInstance.startReading(chest);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return html;
    }

    it.each(['zone-a', 'zone-a1'])(
      'shows the material of a content inside %s and waits for it before finishing',
      async zoneId => {
        const content = (id: string): Section['activities'][number] => ({
          id,
          name: `Lectura de ${id}`,
          type: 'theory',
          isMandatory: true,
          allowedRetries: 1,
          positionX: 0,
          positionY: 0,
        });
        const seed = roadmapSeed();
        seed.sections[0].subsections = [
          {
            id: 'zone-a',
            name: 'Bosque',
            xpThreshold: 0,
            order: 1,
            parentSectionId: 'u1',
            activities: [content('zone-a-content')],
            subsections: [
              {
                id: 'zone-a1',
                name: 'Claro',
                xpThreshold: 0,
                order: 1,
                parentSectionId: 'zone-a',
                activities: [content('zone-a1-content')],
              },
            ],
          },
        ];
        localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));
        const fixture = await openSection(
          zoneId,
          adapterServing([fresh('https://files.example/zone-guide')]),
        );
        const component = fixture.componentInstance as unknown as {
          activityOf: (id: string) => Section['activities'][number] | undefined;
          canFinishReading: () => boolean;
        };

        const page = await walkUpAndRead(fixture, chestOf(`${zoneId}-content`, zoneId));

        expect(component.activityOf(`${zoneId}-content`)?.type).toBe('theory');
        expect(materialLinks(page)).toEqual(['https://files.example/zone-guide']);
        expect(component.canFinishReading()).toBe(false);
      },
    );

    it('opens the material with the Courses URL and never the local resourceUrl (T-42.3)', async () => {
      const fixture = await openSection(
        'u1',
        adapterServing([fresh('https://files.example/courses-guide')]),
      );

      const card = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      // The card has a single action, "Leer"; the material opens from the reading panel (T-33.4).
      expect(card.textContent).toContain('Leer');
      expect(materialLinks(card)).toEqual([]);

      const html = await walkUpAndRead(fixture, chestOf('u1-a1', 'u1'));

      expect(html.querySelector('.hud-panel-reading')).not.toBeNull();
      expect(html.textContent).toContain('Guía de Courses');
      expect(materialLinks(html)).toEqual(['https://files.example/courses-guide']);
      expect(html.innerHTML).not.toContain('local.example');
    });

    it('shows no material block for a chest without material', async () => {
      const fixture = await openSection('u1', adapterServing([undefined]));

      const html = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));

      expect(html.textContent).toContain('Pendiente');
      expect(html.querySelector('app-material-access section')).toBeNull();
      expect(materialLinks(html)).toEqual([]);
    });

    it('does not break on a material the front does not know', async () => {
      const fixture = await openSection(
        'u1',
        adapterServing([{ contentId: 'c-1', status: 'not-available' }]),
      );

      const card = await walkUpTo(fixture, chestOf('u1-a1', 'u1'));
      expect(card.textContent).toContain('Leer');

      const html = await walkUpAndRead(fixture, chestOf('u1-a1', 'u1'));
      expect(html.textContent).toContain('Material no disponible por ahora');
    });

    it('fetches the detail again when the URL is expired and opens the new one', async () => {
      const open = vi.spyOn(window, 'open').mockReturnValue({} as Window);
      const expired = {
        ...fresh('https://files.example/old'),
        accessUrlExpiresAt: '2000-01-01T00:00:00Z',
      };
      const fixture = await openSection(
        'u1',
        adapterServing([expired, fresh('https://files.example/new')]),
      );
      const html = await walkUpAndRead(fixture, chestOf('u1-a1', 'u1'));

      html.querySelector<HTMLAnchorElement>('app-material-access a[href]')?.click();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      await settle();

      expect(open).toHaveBeenCalledTimes(1);
      expect(open).toHaveBeenCalledWith('https://files.example/new', '_blank');
      open.mockRestore();
    });

    describe('when the student walks away while the URL is being renewed', () => {
      /**
       * Details have an expired URL until `armed`; from then on they carry a fresh one and wait
       * for `release`. Other callers (the unit content list) also ask for details, so the switch is
       * flipped by the test right before the click instead of counting calls.
       */
      function slowRenewalAdapter(
        release: Subject<void>,
        state: { armed: boolean },
      ): Type<RoadmapDataPort> {
        return class extends InMemoryRoadmapAdapter {
          override getNodeDetail(courseId: string, nodeId: string): Observable<NodeDetail> {
            const armed = state.armed;
            const material = armed
              ? fresh('https://files.example/new')
              : {
                  ...fresh('https://files.example/old'),
                  accessUrlExpiresAt: '2000-01-01T00:00:00Z',
                };
            return super.getNodeDetail(courseId, nodeId).pipe(
              delayWhen(() => (armed ? release : of(undefined))),
              map(detail => (detail.status === 'unlocked' ? { ...detail, material } : detail)),
            );
          }
        };
      }

      async function startRenewal(release: Subject<void>): Promise<{
        fixture: ComponentFixture<HexWorldPageComponent>;
        html: HTMLElement;
      }> {
        const state = { armed: false };
        const fixture = await openSection('u1', slowRenewalAdapter(release, state));
        const html = await walkUpAndRead(fixture, chestOf('u1-a1', 'u1'));
        state.armed = true;
        html.querySelector<HTMLAnchorElement>('app-material-access a[href]')?.click();
        fixture.detectChanges();
        await settle();
        return { fixture, html };
      }

      it('keeps the detail and its link on screen while the URL is renewed', async () => {
        const open = vi.spyOn(window, 'open').mockReturnValue({} as Window);
        const release = new Subject<void>();
        const { fixture, html } = await startRenewal(release);

        expect(html.querySelector('app-material-access a[href]')).not.toBeNull();

        release.next();
        await settle();
        fixture.detectChanges();

        expect(open).toHaveBeenCalledWith('https://files.example/new', '_blank');
        open.mockRestore();
      });

      it('opens nothing if it moved away from the chest before the new URL arrived', async () => {
        const open = vi.spyOn(window, 'open').mockReturnValue({} as Window);
        const release = new Subject<void>();
        const { fixture, html } = await startRenewal(release);

        // Leaving means closing the reading panel and walking away from the chest.
        fixture.componentInstance.finishReading();
        fixture.componentInstance.near.set(null);
        fixture.detectChanges();
        await settle();
        release.next();
        await settle();
        // Back at the chest: the old renewal must not fire by itself.
        await walkUpTo(fixture, chestOf('u1-a1', 'u1'));
        release.next();
        await settle();
        fixture.detectChanges();

        expect(open).not.toHaveBeenCalled();
        expect(html.textContent).not.toContain('No pudimos abrir el material');
        open.mockRestore();
      });
    });

    it('says it could not open the material when the new URL is still expired', async () => {
      const open = vi.spyOn(window, 'open').mockReturnValue({} as Window);
      const expired = {
        ...fresh('https://files.example/old'),
        accessUrlExpiresAt: '2000-01-01T00:00:00Z',
      };
      const fixture = await openSection('u1', adapterServing([expired]));
      const html = await walkUpAndRead(fixture, chestOf('u1-a1', 'u1'));

      html.querySelector<HTMLAnchorElement>('app-material-access a[href]')?.click();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(open).not.toHaveBeenCalled();
      expect(html.textContent).toContain('No pudimos abrir el material.');
      open.mockRestore();
    });

    it('shows the bar over the count of done nodes under the title, with no percentage', async () => {
      const fixture = await openSection('u1');
      fixture.detectChanges();
      fixture.componentInstance.contentsOpen.set(true);
      fixture.detectChanges();
      const panel = document.querySelector('#unit-contents-panel');
      const progress = panel?.querySelector('.hud-unit-progress');

      expect(progress?.previousElementSibling?.classList).toContain('hud-contents-head');
      expect(progress?.firstElementChild?.tagName.toLowerCase()).toBe('generic-progress');
      expect(progress?.lastElementChild?.textContent?.trim()).toBe(
        `0/${countableActivityCountOf([roadmapSeed().sections[0]])} nodos`,
      );
      expect(progress?.textContent).not.toContain('%');
      // The bar carries no visible label: the count under it already says what it measures.
      expect(progress?.textContent).not.toContain('Progreso de la unidad');
      expect(progress?.querySelector('generic-progress')?.getAttribute('aria-hidden')).toBe('true');
    });

    it('titles the node list "Contenidos", next to its close control', async () => {
      const fixture = await openSection('u1');
      fixture.detectChanges();
      fixture.componentInstance.contentsOpen.set(true);
      fixture.detectChanges();
      const panel = document.querySelector('#unit-contents-panel')!;
      const head = panel.querySelector('.hud-contents-head')!;

      expect(head.firstElementChild?.tagName.toLowerCase()).toBe('generic-title');
      expect(head.firstElementChild?.textContent?.trim()).toBe('Contenidos');
      expect(head.querySelector('button[aria-label="Ocultar la lista de nodos"]')).toBeTruthy();
      expect(panel.textContent).not.toContain('Nodos de la unidad');
      expect(panel.getAttribute('aria-label')).toBe('Contenidos');
    });
  });

  describe('unit content list panel (HU-05, T-05.4)', () => {
    const seedUnitSize = roadmapSeed().sections[0].activities.length;

    const goToNode = vi.fn().mockReturnValue('walking');

    async function openSection(
      sectionId: string,
      openContents = true,
    ): Promise<ComponentFixture<HexWorldPageComponent>> {
      goToNode.mockClear();
      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? sectionId : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [
              {
                provide: World3dService,
                useValue: {
                  ...worldStub(),
                  setSelectedNode: vi.fn(),
                  init: vi.fn().mockResolvedValue(undefined),
                  applyTheme: vi.fn(),
                  setEffectsEnabled: vi.fn(),
                  refreshVisibility: vi.fn(),
                  goToNode,
                  destroy: vi.fn(),
                  dispose: vi.fn(),
                },
              },
            ],
          },
        })
        .compileComponents();
      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      fixture.componentInstance.contentsOpen.set(openContents);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return fixture;
    }

    function panelOf(fixture: ComponentFixture<HexWorldPageComponent>): HTMLElement | null {
      return fixture.componentInstance.contentsOpen()
        ? document.querySelector(
            'aside[aria-label="Contenidos"], aside[aria-label="Nodos de la zona"]',
          )
        : null;
    }

    it('starts collapsed and Escape closes only the menu and restores its trigger', async () => {
      const fixture = await openSection('u1', false);
      const trigger = html(fixture).querySelector<HTMLButtonElement>('.node-menu-toggle button')!;
      expect(fixture.componentInstance.contentsOpen()).toBe(false);
      expect(panelOf(fixture)).toBeNull();
      trigger.click();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      expect(panelOf(fixture)).not.toBeNull();
      panelOf(fixture)?.querySelector<HTMLButtonElement>('.node-details')?.focus();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      expect(fixture.componentInstance.contentsOpen()).toBe(false);
      expect(document.activeElement).toBe(trigger);
      expect(html(fixture).querySelector('app-world-settings [role="dialog"]')).toBeNull();
    });

    it('opens a detail without navigating and restores focus after closing it', async () => {
      const fixture = await openSection('u1');
      const trigger = html(fixture).querySelector<HTMLButtonElement>('.node-menu-toggle button')!;
      const navigation = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      panelOf(fixture)?.querySelector<HTMLButtonElement>('.node-details')?.click();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      expect(fixture.componentInstance.contentsOpen()).toBe(false);
      const detail = html(fixture).querySelector<HTMLElement>(
        'app-node-menu-detail [role="dialog"]',
      )!;
      expect(detail).toBeTruthy();
      expect(navigation).not.toHaveBeenCalled();
      expect(detail.contains(document.activeElement)).toBe(true);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      expect(html(fixture).querySelector('app-node-menu-detail [role="dialog"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });

    it('lists the unit content with its status and a link to each chest (CA1, CA3)', async () => {
      const fixture = await openSection('u1');

      const panel = panelOf(fixture);

      expect(panel?.textContent).toContain('Introducción de la unidad');
      expect(panel?.textContent).toContain('Pendiente');
      expect(panel?.textContent).not.toContain('Leíste 0 de 1');
      expect(panel?.querySelector('a')?.getAttribute('href')).toBe(
        `/roadmap/play/${COURSE_SEED_ID}/u1?node=u1-a1`,
      );
    });

    it('blocks a locked unit and never lists its content panel (CA2)', async () => {
      const fixture = await openSection('u2');

      const html = fixture.nativeElement as HTMLElement;
      expect(html.querySelector('generic-empty-state')).toBeTruthy();
      expect(html.textContent).toContain('Esta unidad todavía está bloqueada');
      expect(panelOf(fixture)).toBeNull();
      expect(html.textContent).not.toContain('Introducción de la unidad');
    });

    it('uses zone wording for an empty zone contents panel', async () => {
      const seed = roadmapSeed();
      seed.sections[0].subsections = [
        {
          id: 'zone-empty',
          name: 'Rincón',
          xpThreshold: 0,
          order: 1,
          parentSectionId: 'u1',
          activities: [],
        },
      ];
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));

      const fixture = await openSection('zone-empty');

      const panel = panelOf(fixture);
      expect(panel).toBeTruthy();
      expect(panel!.textContent).toContain('Esta zona todavía no tiene nodos.');
      expect(panel!.textContent).not.toContain('Esta unidad');
    });

    it('explains a locked zone without unit or teacher editing instructions', async () => {
      const seed = roadmapSeed();
      seed.sections[0].subsections = [
        {
          id: 'zone-a',
          name: 'Bosque',
          xpThreshold: 0,
          order: 1,
          parentSectionId: 'u1',
          activities: [
            {
              id: 'zone-a-node',
              name: 'Lectura pendiente',
              type: 'theoretical-challenge',
              isMandatory: true,
              allowedRetries: 1,
              positionX: 0,
              positionY: 0,
            },
          ],
        },
        {
          id: 'zone-b',
          name: 'Cueva',
          xpThreshold: 0,
          order: 2,
          parentSectionId: 'u1',
          activities: [
            {
              id: 'zone-b-node',
              name: 'Desafío',
              type: 'theoretical-challenge',
              isMandatory: true,
              allowedRetries: 1,
              positionX: 0,
              positionY: 0,
            },
          ],
          prerequisiteSectionIds: ['zone-a'],
        },
      ];
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));

      const fixture = await openSection('zone-b');
      const text = html(fixture).textContent ?? '';

      expect(text).toContain('Esta zona todavía está bloqueada');
      expect(text).toContain('Para entrar, completá: Bosque');
      expect(text).not.toContain('Esta unidad todavía está bloqueada');
      expect(text).not.toContain('se edita en la lista de unidades');
    });

    it.each([
      {
        mode: 'AND' as const,
        expected: 'Completá todos estos requisitos: Bosque, Estructuras de control',
      },
      {
        mode: 'OR' as const,
        expected: 'Completá cualquiera de estos requisitos: Bosque, Estructuras de control',
      },
    ])(
      'uses neutral prerequisite wording for mixed unit and zone rules ($mode)',
      async ({ mode, expected }) => {
        const seed = roadmapSeed();
        seed.sections[0].subsections = [
          {
            id: 'zone-a',
            name: 'Bosque',
            xpThreshold: 0,
            order: 1,
            parentSectionId: 'u1',
            activities: [
              {
                id: 'zone-a-node',
                name: 'Lectura pendiente',
                type: 'theoretical-challenge',
                isMandatory: true,
                allowedRetries: 1,
                positionX: 0,
                positionY: 0,
              },
            ],
          },
          {
            id: 'zone-b',
            name: 'Cueva',
            xpThreshold: 0,
            order: 2,
            parentSectionId: 'u1',
            activities: [
              {
                id: 'zone-b-node',
                name: 'Desafío',
                type: 'theoretical-challenge',
                isMandatory: true,
                allowedRetries: 1,
                positionX: 0,
                positionY: 0,
              },
            ],
            prerequisiteSectionIds: ['u2', 'zone-a'],
            prerequisiteMode: mode,
          },
        ];
        localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));

        const fixture = await openSection('zone-b');
        const text = html(fixture).textContent ?? '';

        expect(text).toContain(expected);
        expect(text).not.toContain('completá la zona:');
        expect(text).not.toContain('completá la unidad:');
      },
    );

    it('names a unit prerequisite neutrally when the locked destination is a zone', async () => {
      const seed = roadmapSeed();
      seed.sections[0].subsections = [
        {
          id: 'zone-b',
          name: 'Cueva',
          xpThreshold: 0,
          order: 2,
          parentSectionId: 'u1',
          activities: [
            {
              id: 'zone-b-node',
              name: 'Desafío',
              type: 'theoretical-challenge',
              isMandatory: true,
              allowedRetries: 1,
              positionX: 0,
              positionY: 0,
            },
          ],
          prerequisiteSectionIds: ['u2'],
        },
      ];
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));

      const fixture = await openSection('zone-b');
      const text = html(fixture).textContent ?? '';

      expect(text).toContain('Para entrar, completá: Estructuras de control');
      expect(text).not.toContain('completá la zona: Estructuras de control');
    });

    it('lists every node of the unit, not only the content ones (HU-14)', async () => {
      const fixture = await openSection('u1');

      const items = panelOf(fixture)?.querySelectorAll('li') ?? [];

      expect(items.length).toBe(seedUnitSize);
    });

    it('says why each locked node of the unit is locked (HU-14)', async () => {
      const fixture = await openSection('u1');

      const panel = panelOf(fixture);
      const locked = [...(panel?.querySelectorAll('li') ?? [])].filter(item =>
        item.textContent?.includes('Bloqueado'),
      );

      expect(locked.length).toBeGreaterThan(0);
      expect(locked[0].textContent).not.toContain('Completá primero');
      locked[0].querySelector<HTMLElement>('.node-details')!.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.contentsOpen()).toBe(false);
      expect(html(fixture).querySelector('app-node-menu-detail')?.textContent).toMatch(
        /Completá primero: |Completá el nodo bloqueante/,
      );
    });

    it('names the required unit in the node details dialog (#2733)', async () => {
      const seed = roadmapSeed();
      seed.sections[1].name = 'Required architecture unit';
      const exam = seed.sections[0].activities.find(activity => activity.type === 'boss')!;
      exam.rule = {
        op: 'AND',
        operands: [{ elementId: seed.sections[1].id, elementType: 'SECTION' }],
      };
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));
      const fixture = await openSection('u1');
      const details = panelOf(fixture)?.querySelector<HTMLButtonElement>(
        `[data-node-id="${exam.id}"] .node-details`,
      );
      expect(details).not.toBeNull();
      details!.click();
      fixture.detectChanges();
      const text =
        html(fixture).querySelector('app-node-menu-detail app-missing-rule')?.textContent ?? '';
      expect(text).toContain('Requiere:');
      expect(text).toContain('Te falta: Required architecture unit');
      expect(text).not.toContain('otro nodo');
      expect(text).not.toContain(seed.sections[1].id);
    });

    it('blocks a unit whose own rules are not met, reaching it by URL too', async () => {
      // The backend never reports `unit_prerequisite_pending`: the lock is derived on the front.
      const rule = roadmapSeed();
      rule.sections[1].prerequisiteSectionIds = [rule.sections[0].id];
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(rule));

      const fixture = await openSection('u2');
      const page = html(fixture);

      expect(page.querySelector('generic-empty-state')).toBeTruthy();
      expect(page.textContent).toContain('Esta unidad todavía está bloqueada');
      expect(page.textContent).toContain('Fundamentos');
      expect(panelOf(fixture)).toBeNull();
    });

    /** u1 with zone-a (holding zone-a1) and zone-b, which waits for zone-a. */
    function seedZones(): void {
      const seed = roadmapSeed();
      const zone = (id: string, name: string, parent: string, order: number): Section => ({
        id,
        name,
        xpThreshold: 0,
        order,
        parentSectionId: parent,
        activities: [
          {
            id: `${id}-challenge`,
            name: `Desafío de ${name}`,
            type: 'theoretical-challenge',
            isMandatory: true,
            allowedRetries: 1,
            positionX: 0,
            positionY: 0,
          },
        ],
      });
      seed.sections[0].subsections = [
        {
          ...zone('zone-a', 'Bosque', 'u1', 1),
          subsections: [zone('zone-a1', 'Claro', 'zone-a', 1)],
        },
        { ...zone('zone-b', 'Cueva', 'u1', 2), prerequisiteSectionIds: ['zone-a'] },
      ];
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(seed));
    }

    function zoneNav(_fixture: ComponentFixture<HexWorldPageComponent>): HTMLElement | null {
      return document.querySelector('nav[aria-label="Zonas de esta isla"]');
    }

    it('links each zone of the island, without walking up to its portal (HU-58)', async () => {
      seedZones();
      const fixture = await openSection('u1');

      const nav = zoneNav(fixture);
      const links = [...(nav?.querySelectorAll('a') ?? [])];
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        `/roadmap/play/${COURSE_SEED_ID}/zone-a`,
      ]);
      // A locked zone says so and why, with no way in
      expect(nav?.textContent).toContain('Cueva (cerrada)');
      const locked = nav?.querySelector<HTMLButtonElement>('button.hud-zone-link');
      expect(locked).toBeTruthy();
      expect(locked?.disabled).toBe(true);
    });

    it('links a zone back to the section that holds it and to its own zones (HU-58)', async () => {
      seedZones();
      const fixture = await openSection('zone-a');

      const links = [...(zoneNav(fixture)?.querySelectorAll('a') ?? [])];
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        `/roadmap/play/${COURSE_SEED_ID}/u1`,
        `/roadmap/play/${COURSE_SEED_ID}/zone-a1`,
      ]);
      expect(links[0].classList.contains('hud-zone-link')).toBe(true);
      expect(links[0].textContent).toContain(`Volver a ${roadmapSeed().sections[0].name}`);
    });

    it('has no zone links on an island without zones nor a section above it', async () => {
      const fixture = await openSection('u1');

      expect(zoneNav(fixture)).toBeNull();
    });

    it('takes the character to the node in the link (a content goes to its chest)', async () => {
      const fixture = await openSection('u1');

      fixture.componentRef.setInput('node', 'u1-a1');
      fixture.detectChanges();
      await settle();

      expect(goToNode).toHaveBeenCalledWith('u1-a1');
      expect(
        fixture.debugElement.injector.get(World3dService).setSelectedNode,
      ).toHaveBeenCalledWith('u1-a1');
    });

    it('takes the character to a challenge too, not only to chests', async () => {
      const fixture = await openSection('u1');

      // u1-a3 is the unit's guided practice (a practical challenge tower)
      fixture.componentRef.setInput('node', 'u1-a3');
      fixture.detectChanges();
      await settle();

      expect(goToNode).toHaveBeenCalledWith('u1-a3');
    });

    it('names the first node the student can see, never the unseen prerequisite, when a node is under the fog', async () => {
      const fixture = await openSection('u1');
      const info = vi.spyOn(TestBed.inject(ToastService), 'info');
      goToNode.mockReturnValueOnce('fogged');

      fixture.componentRef.setInput('node', 'u1-a4');
      fixture.detectChanges();
      await settle();

      // the requirement right behind the node is locked and has no name for the student (HU-05 CA2):
      // the toast points at the first node of the chain they can see and do
      expect(info).toHaveBeenCalledWith(expect.stringContaining('«Introducción de la unidad»'));
      expect(info).not.toHaveBeenCalledWith(expect.stringContaining('Práctica guiada'));
    });

    it('says the node has no place in the map instead of doing nothing', async () => {
      const fixture = await openSection('u1');
      const info = vi.spyOn(TestBed.inject(ToastService), 'info');
      goToNode.mockReturnValueOnce('nowhere');

      fixture.componentRef.setInput('node', 'u1-a1');
      fixture.detectChanges();
      await settle();

      expect(info).toHaveBeenCalledWith(
        '📍 «Introducción de la unidad» no tiene un lugar en este mapa.',
      );
    });

    it.each(['fogged', 'nowhere'] as const)(
      'drops a reading asked from the list when the trip to its node is %s',
      async trip => {
        const fixture = await openSection('u1');
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        fixture.componentRef.setInput('node', 'u1-a1');
        fixture.detectChanges();
        await settle();
        goToNode.mockReturnValueOnce(trip);

        const api = fixture.componentInstance as unknown as {
          readFromNodeMenu(nodeId: string): void;
          pendingRead(): string | null;
        };
        api.readFromNodeMenu('u1-a1');

        expect(goToNode).toHaveBeenLastCalledWith('u1-a1');
        expect(api.pendingRead()).toBeNull();
      },
    );

    it('walks again when the same node is tapped once more (its link leaves the URL as it is)', async () => {
      const fixture = await openSection('u1');
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      fixture.componentRef.setInput('node', 'u1-a1');
      fixture.detectChanges();
      await settle();
      expect(goToNode).toHaveBeenCalledTimes(1);

      // e.g. the student cut the walk short with the keyboard and taps the node again
      panelOf(fixture)?.querySelector<HTMLAnchorElement>('a[href$="node=u1-a1"]')?.click();
      fixture.detectChanges();
      await settle();

      expect(goToNode).toHaveBeenCalledTimes(2);
      expect(goToNode).toHaveBeenLastCalledWith('u1-a1');
    });

    it('leaves a tap on a different node to the URL change, so it does not walk twice', async () => {
      const fixture = await openSection('u1');
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      fixture.componentRef.setInput('node', 'u1-a3');
      fixture.detectChanges();
      await settle();
      goToNode.mockClear();

      panelOf(fixture)?.querySelector<HTMLAnchorElement>('a[href$="node=u1-a1"]')?.click();
      fixture.detectChanges();
      await settle();

      expect(goToNode).not.toHaveBeenCalled();
    });

    it('says nothing while the world or the character are still loading', async () => {
      const fixture = await openSection('u1');
      const info = vi.spyOn(TestBed.inject(ToastService), 'info');
      goToNode.mockReturnValueOnce('notReady');

      fixture.componentRef.setInput('node', 'u1-a1');
      fixture.detectChanges();
      await settle();

      expect(goToNode).toHaveBeenCalledWith('u1-a1');
      expect(info).not.toHaveBeenCalled();
    });

    it('toggles the unit list from "Contenidos" and closes it with the close control', async () => {
      const fixture = await openSection('u1');

      fixture.componentInstance.contentsOpen.set(false);
      fixture.detectChanges();

      expect(panelOf(fixture)).toBeNull();

      const where = html(fixture).querySelector('.node-menu-toggle')!;
      const toggle = where.querySelector<HTMLButtonElement>('button')!;
      // Only the kit's link button and its arrow: the progress lives in the list it opens.
      expect(toggle.textContent).toContain('Nodos ·');
      expect(toggle.querySelector('generic-icon')).toBeTruthy();
      expect(where.querySelector('generic-progress')).toBeNull();
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      toggle.click();
      fixture.detectChanges();

      const panel = panelOf(fixture)!;
      const heading = panel.querySelector('.hud-contents-head')!;
      const close = heading.querySelector<HTMLButtonElement>('button')!;
      expect(heading.lastElementChild?.tagName.toLowerCase()).toBe('generic-tooltip');
      expect(heading.lastElementChild?.contains(close)).toBe(true);
      expect(close.getAttribute('aria-label')).toBe('Ocultar la lista de nodos');
      // Its tooltip opens toward the inside of the panel, which clips what leaves it.
      close.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();
      // The bubble lives in the CDK overlay and its side is resolved from real geometry (jsdom has
      // none), so the requested side is what the page controls.
      const tooltip = fixture.debugElement
        .queryAll(By.directive(GenericTooltip))
        .find(node => node.nativeElement === heading.lastElementChild);
      expect(tooltip?.injector.get(GenericTooltip).position()).toBe('left');
      expect(tooltipOf(close)).not.toBeNull();
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(document.getElementById(toggle.getAttribute('aria-controls')!)?.contains(panel)).toBe(
        true,
      );

      close.click();
      fixture.detectChanges();

      expect(panelOf(fixture)).toBeNull();
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
    });
  });

  describe('market access (T-40.4)', () => {
    async function openSection(
      sectionId: string,
    ): Promise<ComponentFixture<HexWorldPageComponent>> {
      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? sectionId : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [
              {
                provide: World3dService,
                useValue: {
                  ...worldStub(),
                  setSelectedNode: vi.fn(),
                  init: vi.fn().mockResolvedValue(undefined),
                  setView: vi.fn(),
                  applyTheme: vi.fn(),
                  setEffectsEnabled: vi.fn(),
                  refreshVisibility: vi.fn(),
                  startReading: vi.fn(),
                  finishReading: vi.fn(),
                  destroy: vi.fn(),
                  dispose: vi.fn(),
                },
              },
            ],
          },
        })
        .overrideComponent(ShopInteriorComponent, {
          set: {
            providers: [
              {
                provide: DungeonShop3dService,
                useValue: {
                  setSelectedNode: vi.fn(),
                  init: vi.fn().mockResolvedValue(undefined),
                  resize: vi.fn(),
                  destroy: vi.fn(),
                  triggerVendorReaction: vi.fn(),
                },
              },
            ],
          },
        })
        .compileComponents();
      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return fixture;
    }

    /** The market of the world, as the 3D engine reports it when the avatar walks up to it. */
    function marketMarker(): ModulePlaced {
      return {
        q: 0,
        r: 0,
        model: 'market',
        ox: 0,
        oz: 0,
        rotY: 0,
        sectionId: 'u1',
        moduleId: 'u1-market',
        title: 'Mercado',
      };
    }

    async function walkUpToMarket(
      fixture: ComponentFixture<HexWorldPageComponent>,
    ): Promise<HTMLElement> {
      fixture.componentInstance.nearMarket.set(marketMarker());
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('opens the 3D shop interior when the student walks up to the market (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      const html = await walkUpToMarket(fixture);

      const cta = html.querySelector<HTMLElement>('.market-access-cta');
      expect(cta).toBeTruthy();
      expect(html.querySelector('app-market-access')).toBeTruthy();

      cta!.click();
      await settle();
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior'),
      ).toBeTruthy();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('switches the world interior only on explicit shop entry and exit', async () => {
      const fixture = await openSection('u1');
      const world = fixture.debugElement.injector.get(World3dService);
      await walkUpToMarket(fixture);
      expect(world.setInStore).not.toHaveBeenCalled();
      fixture.componentInstance.enterShop();
      expect(world.setInStore).toHaveBeenCalledWith(true);
      fixture.componentInstance.closeShop();
      expect(world.setInStore).toHaveBeenLastCalledWith(false);
    });

    it('opens this course market showcase from the shop, not every course showcase', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      const html = await walkUpToMarket(fixture);
      html.querySelector<HTMLElement>('.market-access-cta')!.click();
      await settle();
      fixture.detectChanges();

      const shop = (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior');
      const openMarket = shop?.querySelector<HTMLElement>('.market-access-cta');
      expect(openMarket).toBeTruthy();

      openMarket!.click();
      await settle();

      expect(navigate).toHaveBeenCalledWith(['/courses', COURSE_SEED_ID, 'market'], {
        queryParams: { returnTo: router.url },
      });
    });

    it('opens the market inside the organization of the route, with the way back', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const world = `/o/tup/roadmap/play/${COURSE_SEED_ID}/u1`;
      vi.spyOn(router, 'url', 'get').mockReturnValue(world);

      fixture.componentInstance.goToMarket();

      expect(navigate).toHaveBeenCalledWith(['/o/tup/courses', COURSE_SEED_ID, 'market'], {
        queryParams: { returnTo: world },
      });
    });

    it('keeps the pose before opening the market so the student comes back where they stood (#1369)', async () => {
      sessionStorage.clear();
      const fixture = await openSection('u1');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const world = fixture.debugElement.injector.get(World3dService) as unknown as Record<
        string,
        unknown
      >;
      world['characterPose'] = vi.fn().mockReturnValue({ x: 4, z: 2, rotY: 1, camYaw: 0.5 });

      fixture.componentInstance.goToMarket();

      expect(navigate).toHaveBeenCalledTimes(1);
      expect(
        JSON.parse(sessionStorage.getItem(`educa_return_pos:${COURSE_SEED_ID}:u1`) ?? 'null'),
      ).toEqual({ x: 4, z: 2, rotY: 1, camYaw: 0.5 });
      sessionStorage.clear();
    });

    it('leaves no simulated purchase anywhere in the world (criterion of T-40.4)', async () => {
      const fixture = await openSection('u1');
      const page = fixture.componentInstance as unknown as Record<string, unknown>;

      const html = await walkUpToMarket(fixture);
      const text = html.textContent ?? '';

      expect(text).not.toContain('Comprar');
      expect(text).not.toContain('🪙');
      expect(html.querySelector('app-dungeon-shop-modal')).toBeNull();
      // The local coin balance, the locally owned list and the local catalog are gone.
      expect(page['coins']).toBeUndefined();
      expect(page['owned']).toBeUndefined();
      expect(page['shop']).toBeUndefined();
      expect(page['inShop']).toBeDefined();
      expect((page['inShop'] as () => boolean)()).toBe(false);
      expect(page['buy']).toBeUndefined();
    });

    it('opens the 3D shop interior with the E key while standing next to the market (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await walkUpToMarket(fixture);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
      await settle();
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior'),
      ).toBeTruthy();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('ignores V and X while the shop owns the screen (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const page = fixture.componentInstance;
      await walkUpToMarket(fixture);

      const cta = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        '.market-access-cta',
      );
      cta!.click();
      await settle();
      fixture.detectChanges();
      expect(page.inShop()).toBe(true);

      const before = page.view();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'v' }));
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'x' }));
      fixture.detectChanges();

      expect(page.view()).toBe(before);
      expect(page.inShop()).toBe(true);
    });

    it('does not open talk with E while the shop owns the screen (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const page = fixture.componentInstance;
      await walkUpToMarket(fixture);
      page.nearNpc.set({
        moduleId: 'u1-a2',
        character: { name: 'Keeper', emoji: '🧙' },
      } as unknown as NpcSpot);

      const cta = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        '.market-access-cta',
      );
      cta!.click();
      await settle();
      fixture.detectChanges();
      expect(page.inShop()).toBe(true);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('app-npc-dialogue')).toBeNull();
      expect(page.inShop()).toBe(true);
    });

    it('does not fire goToMarket with the E key while the shop interior is open (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await walkUpToMarket(fixture);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
      await settle();
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior'),
      ).toBeTruthy();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
      await settle();

      expect(navigate).not.toHaveBeenCalled();
    });

    it('closes the 3D shop interior with the Escape key (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await walkUpToMarket(fixture);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));
      await settle();
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior'),
      ).toBeTruthy();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await settle();
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('app-shop-interior')).toBeNull();
      expect(fixture.componentInstance.inShop()).toBe(false);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('does nothing with the Escape key when the shop interior is not open (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await settle();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await settle();

      expect((fixture.nativeElement as HTMLElement).querySelector('app-shop-interior')).toBeNull();
      expect(fixture.componentInstance.inShop()).toBe(false);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('opens the shop interior with Enter when nothing else has the focus (T-40.7)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await walkUpToMarket(fixture);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
      await settle();
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-shop-interior'),
      ).toBeTruthy();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('leaves Enter to a focused link instead of hijacking it for the Market (HU-14, T-14.3)', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await walkUpToMarket(fixture);

      const link = document.createElement('a');
      document.body.appendChild(link);
      const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
      link.dispatchEvent(enter);
      link.remove();

      expect(navigate).not.toHaveBeenCalled();
      expect(enter.defaultPrevented).toBe(false);
    });

    it('does not hijack the E key when the student is away from the market', async () => {
      const fixture = await openSection('u1');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      await settle();

      expect((fixture.nativeElement as HTMLElement).querySelector('app-market-access')).toBeNull();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'e' }));

      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('unit bar of the world', () => {
    /**
     * In-memory roadmap whose `getProgress` always fails, like the real backend when Accounting
     * is down (student.not-enrolled 403 / 503). The world still loads (roadmap and level come from
     * other calls), but `RoadmapStore.progress()` resolves to `undefined`.
     */
    @Injectable()
    class ProgressFailingRoadmap extends InMemoryRoadmapAdapter {
      override getProgress(): Observable<never> {
        return throwError(() => new Error('progress unavailable'));
      }
    }

    /**
     * Mounts the world for a session of the given role and id. `seedProgress('stu-01')` is the
     * student with a seeded streak, so a test can check the bar leaves it out even when it exists.
     */
    async function openWorldAs(
      role: string,
      studentId: string,
      roadmapClass: Type<RoadmapDataPort> = InMemoryRoadmapAdapter,
    ): Promise<ComponentFixture<HexWorldPageComponent>> {
      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideRouter([]),
          provideSpanishI18n(),
          { provide: RoadmapDataPort, useClass: roadmapClass },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: studentId, role }),
              roles: computed(() => role),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: worldStub() }],
          },
        })
        .compileComponents();
      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      return fixture;
    }

    function hudOf(fixture: ComponentFixture<HexWorldPageComponent>): HTMLElement {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.hex-hud')!;
    }

    it('keeps level and streak out of the unit bar: they live on the worlds screen', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const hud = hudOf(fixture);

      expect(hud).toBeTruthy();
      expect(hud.querySelector('app-level-hud')).toBeNull();
      expect(hud.querySelector('app-streak')).toBeNull();
    });

    it('puts "Contenidos" where the unit name was, with no progress bar in the bar', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const where = hudOf(fixture).querySelector('.hud-where')!;
      const unitName = fixture.componentInstance.title();

      expect(unitName).not.toBe('');
      expect(html(fixture).querySelector('.node-menu-toggle')?.textContent).toContain('Nodos ·');
      expect(where.textContent).not.toContain(unitName);
      expect(hudOf(fixture).querySelector('generic-progress')).toBeNull();
    });

    it('leaves only settings and help on the right: no camera buttons and no backpack', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const actions = hudOf(fixture).querySelector('.hud-actions')!;

      expect(actions.querySelector('generic-dropdown')).toBeNull();
      expect(
        [...actions.querySelectorAll('button')].some(
          button => button.getAttribute('aria-label') === 'Menú',
        ),
      ).toBe(true);
      expect(actions.querySelector('generic-popover')).toBeTruthy();
      expect(actions.querySelectorAll('button[aria-pressed]')).toHaveLength(0);
      expect(hudOf(fixture).querySelector('button[aria-controls="inventory-panel"]')).toBeNull();
      expect(html(fixture).querySelector('#inventory-panel')).toBeNull();
    });

    it('names the camera options in settings without their key in brackets', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const root = fixture.nativeElement as HTMLElement;
      [...root.querySelectorAll<HTMLButtonElement>('.hud-actions button')]
        .find(button => button.getAttribute('aria-label') === 'Menú')
        ?.click();
      fixture.detectChanges();
      [...root.querySelectorAll<HTMLButtonElement>('app-world-settings nav button')]
        .find(button => button.textContent?.includes('Opciones'))
        ?.click();
      fixture.detectChanges();
      expect(root.querySelectorAll('app-world-settings generic-segmented button')).toHaveLength(3);
      expect(root.querySelector('app-world-settings')?.textContent).toContain('Primera persona');
      expect(root.querySelector('app-world-settings')?.textContent).toContain('Tercera persona');
      expect(root.querySelector('app-world-settings')?.textContent).toContain('Libre (orbital)');
    });

    it('opens settings with the button and closes with Escape while a volume slider has focus', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const root = fixture.nativeElement as HTMLElement;
      [...root.querySelectorAll<HTMLButtonElement>('.hud-actions button')]
        .find(button => button.getAttribute('aria-label') === 'Menú')
        ?.click();
      fixture.detectChanges();
      const slider = root.querySelector<HTMLInputElement>('app-world-settings input[type=range]');
      expect(slider).not.toBeNull();
      slider?.focus();
      slider?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(root.querySelector('app-world-settings [role=dialog]')).toBeNull();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(root.querySelector('app-world-settings [role=dialog]')).not.toBeNull();
    });

    it('does not show the mandatory reading pill in the middle of the bar', async () => {
      const fixture = await openWorldAs('student', 'stu-01');

      expect(hudOf(fixture).textContent).not.toContain('📖');
      expect(hudOf(fixture).querySelector('.hud-progress-secondary')?.children).toHaveLength(0);
    });

    it('opens the floating node index below its own trigger', async () => {
      const fixture = await openWorldAs('student', 'stu-01');
      const menu = html(fixture).querySelector('.node-menu-toggle')!;
      menu.querySelector('button')!.click();
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();
      expect(fixture.componentInstance.contentsOpen()).toBe(true);
      expect(document.querySelector('#unit-contents-panel')).not.toBeNull();
    });

    it('keeps the bar alive when the progress request fails, instead of breaking the world', async () => {
      const fixture = await openWorldAs('student', 'stu-01', ProgressFailingRoadmap);

      // The world still rendered (no empty/error state took over) with its settings menu.
      expect(hudOf(fixture)).toBeTruthy();
      expect(hudOf(fixture).querySelector('.hud-actions generic-button')).toBeTruthy();
    });
  });
});

describe('HexWorldPageComponent — group of the student (HU-44, T-33.1)', () => {
  const GROUPS = [
    { id: 'g-1', name: '2W1' },
    { id: 'g-2', name: '2W2' },
  ];

  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  /**
   * Opens the unit `u1` of the seed course for a student whose roadmap the backend filters by
   * group: it answers only when asked with `answeredGroup`, and otherwise as the real backend does
   * when no group was chosen (400 with the student's groups).
   */
  async function openUnit(
    chosenGroup: string | null,
    answeredGroup = 'g-2',
  ): Promise<{ comp: HexWorldPageComponent; navigate: MockInstance<Router['navigate']> }> {
    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: { providers: [{ provide: World3dService, useValue: worldStub() }] },
      })
      .compileComponents();

    const port = TestBed.inject(RoadmapDataPort);
    const original = port.getRoadmap.bind(port);
    vi.spyOn(port, 'getRoadmap').mockImplementation((id: string, groupId?: string) =>
      groupId === answeredGroup
        ? original(id)
        : throwError(() => ({ status: 400, availableGroups: GROUPS })),
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    // The student picked the group in the archipelago before entering the unit.
    const store = TestBed.inject(RoadmapStore);
    store.open(COURSE_SEED_ID);
    if (chosenGroup) store.selectGroup(chosenGroup);

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    return { comp: fixture.componentInstance, navigate };
  }

  it('reads the unit with the group chosen in the archipelago, so the world is found', async () => {
    const { comp, navigate } = await openUnit('g-2');

    expect(comp.missing()).toBe(false);
    expect(comp.title()).toContain('Fundamentos');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('sends a student who reached the unit without a group to the archipelago to pick one', async () => {
    const { navigate } = await openUnit(null);

    expect(navigate).toHaveBeenCalledWith(['/roadmap/play', COURSE_SEED_ID], { replaceUrl: true });
  });

  describe('camera view persistence and challenge return position', () => {
    it('initializes camera view from ThemeService and applies it when the world is ready', async () => {
      const mockWorld = worldStub();
      localStorage.setItem('educa_camera_view', 'first');

      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideSpanishI18n(),
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: mockWorld }],
          },
        })
        .compileComponents();

      const fixture = TestBed.createComponent(HexWorldPageComponent);
      const comp = fixture.componentInstance;

      expect(comp.view()).toBe('first');

      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(mockWorld['setView']).toHaveBeenCalledWith('first');
    });

    it('restores character position from sessionStorage upon returning from a challenge', async () => {
      const mockWorld = worldStub();
      sessionStorage.setItem(
        `educa_return_pos:${COURSE_SEED_ID}:u1`,
        JSON.stringify({ x: 5, z: 10, rotY: 1.2, camYaw: -0.5 }),
      );

      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideSpanishI18n(),
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: mockWorld }],
          },
        })
        .compileComponents();

      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(mockWorld['placeCharacter']).toHaveBeenCalledWith(5, 10, 1.2, -0.5);
      expect(sessionStorage.getItem(`educa_return_pos:${COURSE_SEED_ID}:u1`)).toBeNull();
    });

    it('saves character pose to sessionStorage once the student enters a real challenge', async () => {
      const mockWorld = worldStub();
      mockWorld['characterPose'].mockReturnValue({ x: 3, z: 7, rotY: 0.5, camYaw: 1.0 });

      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideSpanishI18n(),
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'student-1', role: 'student' }),
              roles: computed(() => 'student'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: { get: (): string | null => null },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: mockWorld }],
          },
        })
        .compileComponents();

      const fixture = TestBed.createComponent(HexWorldPageComponent);
      const comp = fixture.componentInstance;
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      const attempts = TestBed.inject(ChallengeAttemptService);
      const open = vi.spyOn(attempts, 'open').mockImplementation(() => undefined);

      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a2')!;

      comp.openChallenge(tower);
      const key = `educa_return_pos:${COURSE_SEED_ID}:u1`;
      // Asking is not entering: a declined entry question leaves no way back behind.
      expect(sessionStorage.getItem(key)).toBeNull();

      open.mock.calls[0][0].entering?.();
      const raw = sessionStorage.getItem(key);
      expect(raw).not.toBeNull();
      expect(JSON.parse(raw!)).toEqual({ x: 3, z: 7, rotY: 0.5, camYaw: 1.0 });
    });

    describe('pending correction polling', () => {
      beforeEach(() => vi.useFakeTimers());
      afterEach(() => vi.useRealTimers());

      const pendingAttempt = {
        state: 'PENDING_CORRECTION',
        countedAttemptId: null,
        countedScore: null,
        verdict: null,
        attemptsLeft: null,
      };

      it('refreshes a pending tower, updates its look and reloads roadmap progress once', async () => {
        const fixture = await mountWorldForFeedback();
        const comp = fixture.componentInstance;
        const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
        vi.spyOn(comp, 'activityOf').mockReturnValue({
          id: tower.moduleId,
          type: 'practical-challenge',
          challengeId: 'challenge-1',
        } as never);
        const countedAttempt = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');
        countedAttempt.mockReturnValueOnce(of(pendingAttempt)).mockReturnValueOnce(
          of({
            state: 'COUNTED',
            countedAttemptId: 'attempt-1',
            countedScore: 92,
            verdict: 'PASSED',
            attemptsLeft: 2,
          }),
        );
        const open = vi.spyOn(TestBed.inject(ChallengeAttemptService), 'open');
        const reload = vi.spyOn(TestBed.inject(RoadmapStore), 'reload');
        comp.nearTower.set(tower);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);
        expect(countedAttempt).toHaveBeenCalledTimes(1);
        expect(comp.countedAttemptState(tower)).toBe('PENDING_CORRECTION');

        await vi.advanceTimersByTimeAsync(15_000);
        fixture.detectChanges();

        expect(countedAttempt).toHaveBeenCalledTimes(2);
        expect(comp.towerDisplayState(tower.moduleId)).toBe('passed');
        expect(html(fixture).textContent).toContain('Torre superada');
        expect(reload).toHaveBeenCalledTimes(1);
        expect(open).not.toHaveBeenCalled();
      });

      it('does no background read when no cached towers are pending', async () => {
        const fixture = await mountWorldForFeedback();
        const countedAttempt = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');

        await vi.advanceTimersByTimeAsync(15_000);

        expect(countedAttempt).not.toHaveBeenCalled();
        fixture.destroy();
      });

      it('keeps a counted attempt with a pending verdict pending until a final verdict arrives', async () => {
        const fixture = await mountWorldForFeedback();
        const comp = fixture.componentInstance;
        const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
        vi.spyOn(comp, 'activityOf').mockReturnValue({
          id: tower.moduleId,
          type: 'practical-challenge',
          challengeId: 'challenge-1',
        } as never);
        const countedAttempt = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');
        countedAttempt
          .mockReturnValueOnce(of(pendingAttempt))
          .mockReturnValueOnce(
            of({
              state: 'COUNTED',
              countedAttemptId: 'attempt-1',
              countedScore: null,
              verdict: 'PENDING',
              attemptsLeft: null,
            }),
          )
          .mockReturnValueOnce(
            of({
              state: 'COUNTED',
              countedAttemptId: 'attempt-1',
              countedScore: 92,
              verdict: 'PASSED',
              attemptsLeft: 2,
            }),
          );
        const reload = vi.spyOn(TestBed.inject(RoadmapStore), 'reload');
        comp.nearTower.set(tower);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);

        await vi.advanceTimersByTimeAsync(15_000);
        expect(comp.countedAttemptState(tower)).toBe('COUNTED');
        expect(comp.towerDisplayState(tower.moduleId)).toBe('pending');
        expect(reload).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(15_000);

        expect(comp.towerDisplayState(tower.moduleId)).toBe('passed');
        expect(reload).toHaveBeenCalledTimes(1);
        fixture.destroy();
      });

      it('reads an exam tower on load and stores the move from pending correction to results hidden', async () => {
        const fixture = await mountWorldForFeedback();
        const comp = fixture.componentInstance;
        const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
        vi.spyOn(comp, 'activityOf').mockReturnValue({
          id: tower.moduleId,
          type: 'boss',
          challengeId: 'challenge-1',
        } as never);
        const countedAttempt = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');
        countedAttempt
          .mockReturnValueOnce(of(pendingAttempt))
          .mockReturnValueOnce(of({ ...pendingAttempt, state: 'RESULTS_HIDDEN' }));
        comp.nearTower.set(tower);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);
        expect(countedAttempt).toHaveBeenCalledTimes(1);
        expect(comp.countedAttemptState(tower)).toBe('PENDING_CORRECTION');

        await vi.advanceTimersByTimeAsync(15_000);

        expect(comp.countedAttemptState(tower)).toBe('RESULTS_HIDDEN');
        fixture.destroy();
      });

      it('keeps a failed background read cached and retries it on the next tick', async () => {
        const fixture = await mountWorldForFeedback();
        const comp = fixture.componentInstance;
        const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
        vi.spyOn(comp, 'activityOf').mockReturnValue({
          id: tower.moduleId,
          type: 'theoretical-challenge',
          challengeId: 'challenge-1',
        } as never);
        const countedAttempt = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');
        countedAttempt
          .mockReturnValueOnce(of(pendingAttempt))
          .mockReturnValueOnce(throwError(() => new Error('offline')))
          .mockReturnValueOnce(
            of({
              state: 'COUNTED',
              countedAttemptId: 'attempt-1',
              countedScore: 92,
              verdict: 'PASSED',
              attemptsLeft: 2,
            }),
          );
        comp.nearTower.set(tower);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);

        await vi.advanceTimersByTimeAsync(15_000);
        expect(comp.countedAttemptState(tower)).toBe('PENDING_CORRECTION');
        expect(comp.towerDisplayState(tower.moduleId)).toBe('pending');
        await vi.advanceTimersByTimeAsync(15_000);

        expect(countedAttempt).toHaveBeenCalledTimes(3);
        expect(comp.towerDisplayState(tower.moduleId)).toBe('passed');
        fixture.destroy();
      });
    });

    it('shows pending correction instead of a start button on a not-passed practical tower', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'PENDING_CORRECTION',
          countedAttemptId: null,
          countedScore: null,
          verdict: null,
          attemptsLeft: null,
        }),
      );
      const open = vi.spyOn(TestBed.inject(ChallengeAttemptService), 'open');

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(html(fixture).textContent).toContain('Esperando la corrección del docente');
      expect(html(fixture).textContent).toContain('Ver mis intentos');
      expect(html(fixture).textContent).not.toContain('Desafío ⚔️');
      expect(html(fixture).querySelector('[role="status"]')).not.toBeNull();
      expect(open).not.toHaveBeenCalled();
    });

    it('keeps the start button available when counted-attempt prefetch fails', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        throwError(() => new Error('offline')),
      );

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(html(fixture).textContent).toContain('Desafío ⚔️');
      expect(html(fixture).textContent).not.toContain('Esperando la corrección del docente');
    });

    it('does not mark a challenge as visited just for walking near its tower; opening it does', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        throwError(() => new Error('offline')),
      );
      const markVisited = vi.spyOn(TestBed.inject(VisitService), 'openChallenge');
      vi.spyOn(TestBed.inject(ChallengeAttemptService), 'open').mockImplementation(() => undefined);

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      expect(markVisited).not.toHaveBeenCalled();

      comp.openChallenge(tower);
      expect(markVisited).toHaveBeenCalledTimes(1);
      expect(markVisited).toHaveBeenCalledWith(expect.any(String), tower.moduleId);
    });

    it('retries counted-attempt prefetch after a transient failure on re-approach', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      const read = vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt');
      read.mockReturnValueOnce(throwError(() => new Error('offline'))).mockReturnValueOnce(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 92,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      comp.nearTower.set(null);
      fixture.detectChanges();
      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();

      expect(read).toHaveBeenCalledTimes(2);
      // A background read the student did not ask for: no toast when it fails.
      expect(read).toHaveBeenCalledWith(expect.any(String), tower.moduleId, 'challenge-1', {
        quiet: true,
      });
      expect(comp.towerDisplayState(tower.moduleId)).toBe('passed');
      fixture.destroy();
    });

    it('silently falls back to the current start button when theoretical count lookup fails', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'theoretical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        throwError(() => new Error('offline')),
      );

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(comp.towerDisplayState(tower.moduleId)).toBe('normal');
      expect(html(fixture).textContent).toContain('Desafío ⚔️');
      expect(html(fixture).textContent).not.toContain('Desaprobado');
    });

    it('shows and opens a theoretical Motor-passed review without marking the Roadmap node complete', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'theoretical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 92,
          verdict: 'PASSED',
          attemptsLeft: 2,
        }),
      );
      const open = vi.spyOn(TestBed.inject(ChallengeAttemptService), 'open');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(comp.towerPassed(tower.moduleId)).toBe(false);
      expect(comp.towerDisplayState(tower.moduleId)).toBe('passed');
      expect(html(fixture).textContent).toContain('Torre superada');
      const review = [...html(fixture).querySelectorAll('generic-button')].find(button =>
        button.textContent?.includes('Ver revisión'),
      );
      expect(review).toBeDefined();
      comp.viewTheoreticalReview(tower);
      expect(navigate.mock.calls.at(-1)?.[0]).toEqual([
        '/challenges/theoretical/attempts',
        'attempt-1',
        'review',
      ]);
      expect(navigate.mock.calls.at(-1)?.[1]?.queryParams?.['returnUrl']).toBe(
        TestBed.inject(Router).url,
      );
      expect(open).not.toHaveBeenCalled();
    });

    it('keeps retry enabled and warns about the life risk when no retries are left', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'theoretical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 48,
          verdict: 'FAILED',
          attemptsLeft: 0,
        }),
      );
      const open = vi
        .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
        .mockImplementation(() => undefined);

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(html(fixture).textContent).toContain('Desaprobado · nota 48');
      expect(html(fixture).textContent).toContain('Tu próximo intento arriesga una vida');
      const retry = [...html(fixture).querySelectorAll('generic-button')].find(button =>
        button.textContent?.includes('Repetir'),
      );
      expect(retry?.querySelector('button')?.disabled).toBe(false);
      retry?.querySelector('button')?.click();
      expect(open).toHaveBeenCalled();
    });

    it('retries a theoretical counted failure while attempts remain', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'theoretical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 48,
          verdict: 'FAILED',
          attemptsLeft: 2,
        }),
      );
      const open = vi
        .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
        .mockImplementation(() => undefined);

      comp.nearTower.set(tower);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      const retry = [...html(fixture).querySelectorAll('generic-button')].find(button =>
        button.textContent?.includes('Repetir'),
      );
      expect(retry?.querySelector('button')?.disabled).toBe(false);
      retry?.querySelector('button')?.click();
      expect(open).toHaveBeenCalled();
    });

    it('navigates to all attempts without opening a challenge attempt', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const attempts = TestBed.inject(ChallengeAttemptService);
      const openSpy = vi.spyOn(attempts, 'open').mockImplementation(() => undefined);
      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      comp.viewAttempts();

      expect(navigateSpy.mock.calls.at(-1)?.[0]).toEqual(['/attempts']);
      expect(navigateSpy.mock.calls.at(-1)?.[1]?.queryParams?.['returnUrl']).toBe(router.url);
      expect(openSpy).not.toHaveBeenCalled();
    });

    it('routes the NPC attempts choice to the attempt list even for a failed practical', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = comp.currentLayout()!.modules.find(m => m.moduleId === 'u1-a3')!;
      const npc = comp.currentLayout()!.npcs.find(item => item.moduleId === tower.moduleId)!;
      vi.spyOn(comp, 'towerDisplayState').mockReturnValue('failed');
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      const attempts = vi.spyOn(comp, 'viewAttempts').mockImplementation(() => undefined);
      const feedback = vi.spyOn(comp, 'viewFeedback').mockResolvedValue();
      const internal = comp as unknown as {
        talk: { set(value: { npc: NpcSpot; step: number }): void };
        onTalkChoice(id: string): void;
      };
      internal.talk.set({ npc, step: 2 });

      internal.onTalkChoice('attempts');

      expect(attempts).toHaveBeenCalledOnce();
      expect(feedback).not.toHaveBeenCalled();
      fixture.destroy();
    });

    it('shows three available findings and a no-historical-reference result', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      comp.feedback.set({
        tower,
        status: 'ready',
        step: 'summary',
        counted: {
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        },
        summary: {
          feedbackState: 'AVAILABLE',
          summaryItems: [1, 2, 3, 4].map(n => ({
            severity: 'warning',
            message: `Hallazgo ${n}`,
            code: null,
            file: null,
            line: null,
          })),
        },
      });
      fixture.detectChanges();
      const ready = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(ready).toContain('Hallazgo 1');
      expect(ready).toContain('Hallazgo 3');
      expect(ready).not.toContain('Hallazgo 4');

      comp.feedback.set({
        tower,
        status: 'ready',
        step: 'summary',
        counted: {
          state: 'NO_HISTORICAL_REFERENCE',
          countedAttemptId: null,
          countedScore: null,
          verdict: null,
          attemptsLeft: null,
        },
      });
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'Resultado no disponible',
      );
      expect(comp.feedbackStateKey('FUTURE_BACKEND_STATE')).toBe(
        'hexWorld.feedback.state.NO_HISTORICAL_REFERENCE',
      );
      expect(comp.feedbackVerdictKey('UNKNOWN')).toBe(
        'hexWorld.feedback.state.NO_HISTORICAL_REFERENCE',
      );
    });

    it('includes challenge and course context when opening the full practical review', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: tower.moduleId,
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      comp.feedback.set({
        tower,
        status: 'ready',
        step: 'summary',
        counted: {
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        },
      });
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      comp.openReview();

      // The roadmap already played the item recap: the review does not play it again.
      expect(navigate).toHaveBeenCalledWith(['/attempts', 'attempt-1', 'review'], {
        queryParams: { challengeId: 'challenge-1', courseId: comp.aid() },
        state: { itemRecapSeen: true },
      });
      fixture.destroy();
    });

    it('waits for explicit life confirmation before showing a score or findings and cancels on close', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );
      const outcome = new Subject<
        import('../../../challenges/data-access/attempt-life-outcome.models').AttemptLifeOutcomeState
      >();
      vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(outcome);
      const pending = comp.viewFeedback(tower);
      await Promise.resolve();
      fixture.detectChanges();
      expect(comp.feedback()?.status).toBe('loading');
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('82');
      comp.closeFeedback();
      outcome.next({
        kind: 'confirmed',
        attemptId: 'attempt-1',
        status: 'CONFIRMED_NO_LOSS',
        outcome: 'no-loss',
        lifeDelta: 0,
        reason: null,
        resultRevision: 1,
        confirmedAt: null,
      });
      await pending;
      expect(comp.feedback()).toBeNull();
      fixture.destroy();
    });

    it('uses Motor lives and item charges without legacy life-outcome or Accounting reads', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );
      const breakdown: AttemptEconomicBreakdownState = {
        kind: 'parsed',
        breakdown: {
          attemptId: 'attempt-1',
          source: 'ACCOUNTING',
          resultRevision: 1,
          settlementStatus: 'SETTLED',
          reversed: false,
          lives: { status: 'UNKNOWN', netLifeDelta: null, lifeReason: null },
          coins: { status: 'CONFIRMED', netAmount: 0 },
          items: {
            status: 'CONFIRMED',
            summary: [
              {
                itemInstanceId: 'shield-1',
                itemName: 'Escudo',
                itemType: 'SHIELD',
                itemEffect: 'ABSORB_FAILURE',
                iconShape: 2,
                iconVariant: null,
                netChargesSpent: 1,
                remainingUsesAfter: 2,
                maxCharges: 3,
              },
            ],
            entries: [],
          },
          accountNow: null,
        },
      };
      vi.spyOn(TestBed.inject(AttemptEconomicBreakdownService), 'resolve').mockReturnValue(
        of(breakdown),
      );
      const lifeRead = vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve');
      const feedback = TestBed.inject(NodeFeedbackService);
      const settledSummary = vi.spyOn(feedback, 'settledSummary');
      vi.spyOn(feedback, 'summary').mockReturnValue(
        of({ feedbackState: 'AVAILABLE', summaryItems: [] }),
      );

      await comp.viewFeedback(tower, 'attempt-1');

      expect(lifeRead).not.toHaveBeenCalled();
      expect(settledSummary).not.toHaveBeenCalled();
      expect(comp.feedback()?.status).toBe('ready');
      const internal = comp as unknown as { feedbackItems(): readonly unknown[] };
      expect(internal.feedbackItems()).toEqual([
        expect.objectContaining({
          id: 'shield-1',
          used: true,
          remainingUses: 2,
          maxCharges: 3,
          name: 'Escudo',
        }),
      ]);
      fixture.destroy();
    });

    it('keeps feedback loading while Motor reports pending closure or lives', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );
      vi.spyOn(TestBed.inject(AttemptEconomicBreakdownService), 'resolve').mockReturnValue(
        of({
          kind: 'parsed',
          breakdown: {
            attemptId: 'attempt-1',
            source: 'PENDING_CLOSURE',
            resultRevision: null,
            settlementStatus: null,
            reversed: null,
            lives: { status: 'PENDING', netLifeDelta: null, lifeReason: null },
            coins: { status: 'PENDING', netAmount: null },
            items: { status: 'PENDING', summary: null, entries: null },
            accountNow: null,
          },
        }),
      );

      await comp.viewFeedback(tower);

      expect(comp.feedback()?.status).toBe('loading');
      comp.closeFeedback();
      fixture.destroy();
    });

    it('shows the recoverable error when Motor reports an unavailable breakdown', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      vi.spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'attempt-1',
          countedScore: 82,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );
      vi.spyOn(TestBed.inject(AttemptEconomicBreakdownService), 'resolve').mockReturnValue(
        of({
          kind: 'parsed',
          breakdown: {
            attemptId: 'attempt-1',
            source: 'UNAVAILABLE',
            resultRevision: null,
            settlementStatus: null,
            reversed: null,
            lives: null,
            coins: null,
            items: null,
            accountNow: null,
          },
        }),
      );

      await comp.viewFeedback(tower);

      expect(comp.feedback()?.status).toBe('error');
      fixture.destroy();
    });

    it('recaps the items of the attempt just finished, not the counted one, and shows the grade of the counted one', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      const feedback = TestBed.inject(NodeFeedbackService);
      vi.spyOn(feedback, 'countedAttempt').mockReturnValue(
        of({
          state: 'COUNTED',
          countedAttemptId: 'older-best',
          countedScore: 90,
          verdict: 'PASSED',
          attemptsLeft: 1,
        }),
      );
      const settled = vi.spyOn(feedback, 'settledSummary').mockReturnValue(
        of({
          feedbackState: 'AVAILABLE',
          summaryItems: [],
          itemsPending: true,
          result: {
            verdict: 'FAILED',
            reservedItems: [{ itemInstanceId: 'shield-1', itemEffect: 'ABSORB_FAILURE' }],
            consumedItemIds: [],
          },
        }),
      );
      const summary = vi
        .spyOn(feedback, 'summary')
        .mockReturnValue(of({ feedbackState: 'AVAILABLE', summaryItems: [] }));

      await comp.viewFeedback(
        { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced,
        'just-played',
      );

      expect(settled).toHaveBeenCalledWith('just-played');
      expect(summary).toHaveBeenCalledWith('older-best', { quiet: true });
      expect(comp.feedback()?.step).toBe('items');
      // The window ended before Accounting settled it: the shield is pending, never "not used".
      const internal = comp as unknown as { feedbackItems(): readonly { pending: boolean }[] };
      expect(internal.feedbackItems()).toEqual([
        expect.objectContaining({
          id: 'shield-1',
          used: false,
          pending: true,
          remainingUses: null,
        }),
      ]);
      fixture.destroy();
    });

    it('opens nothing back from a practical the student entered and left without delivering', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      const feedback = TestBed.inject(NodeFeedbackService);
      const delivered = vi.spyOn(feedback, 'attemptDelivered').mockReturnValue(of(false));
      const view = vi.spyOn(comp, 'viewFeedback').mockResolvedValue();
      const tower = { moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced;

      await comp.recapReturn(tower, 'left-open');
      await comp.recapReturn(tower, undefined);

      expect(delivered).toHaveBeenCalledOnce();
      expect(view).not.toHaveBeenCalled();
      expect(comp.feedback()).toBeNull();

      delivered.mockReturnValue(of(true));
      await comp.recapReturn(tower, 'delivered');
      expect(view).toHaveBeenCalledWith(tower, 'delivered');
      fixture.destroy();
    });

    it('keeps a failed feedback read in an error state without opening an attempt', async () => {
      const fixture = await mountWorldForFeedback();
      const comp = fixture.componentInstance;
      vi.spyOn(comp, 'activityOf').mockReturnValue({
        id: 'tower-1',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
      } as never);
      const read = vi
        .spyOn(TestBed.inject(NodeFeedbackService), 'countedAttempt')
        .mockReturnValue(throwError(() => new Error('offline')));
      const openSpy = vi
        .spyOn(TestBed.inject(ChallengeAttemptService), 'open')
        .mockImplementation(() => undefined);

      await comp.viewFeedback({ moduleId: 'tower-1', title: 'Práctica' } as ModulePlaced);
      fixture.detectChanges();

      // Quiet: the panel's error is the only message, no global toast on top.
      expect(read).toHaveBeenCalledWith(expect.any(String), 'tower-1', 'challenge-1', {
        quiet: true,
      });
      expect(comp.feedback()?.status).toBe('error');
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'No se pudo cargar el feedback.',
      );
      expect(openSpy).not.toHaveBeenCalled();
    });
  });

  describe('non-primary roadmap selection (T-62.5 / D-2)', () => {
    it('opens RoadmapStore with roadmapId from query param and computes unitQuery', async () => {
      const mockWorld3d = {
        refreshAvatar: vi.fn().mockResolvedValue(undefined),
        setControlsBlocked: vi.fn(),
        setRewardChestAvailable: vi.fn(),
        focusNode: vi.fn(),
        setSelectedNode: vi.fn(),
        init: vi.fn().mockResolvedValue(undefined),
        setView: vi.fn(),
        applyTheme: vi.fn(),
        setEffectsEnabled: vi.fn(),
        refreshVisibility: vi.fn(),
        destroy: vi.fn(),
        dispose: vi.fn(),
      };

      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideSpanishI18n(),
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'teacher-1', role: 'teacher' }),
              roles: computed(() => 'teacher'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: {
                  get: (key: string): string | null =>
                    key === 'roadmap' ? 'r-practice' : key === 'group' ? 'group-1' : null,
                },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: mockWorld3d }],
          },
        })
        .compileComponents();

      const store = TestBed.inject(RoadmapStore);
      const openSpy = vi.spyOn(store, 'open');

      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(openSpy).toHaveBeenCalledWith(COURSE_SEED_ID, 'r-practice');
      expect(fixture.componentInstance.unitQuery()).toEqual({
        roadmap: 'r-practice',
        group: 'group-1',
      });
      expect(fixture.componentInstance.roadmapId()).toBe('r-practice');
    });

    it('defaults to primary roadmap (null) when ?roadmap is absent', async () => {
      const mockWorld3d = {
        refreshAvatar: vi.fn().mockResolvedValue(undefined),
        setControlsBlocked: vi.fn(),
        setRewardChestAvailable: vi.fn(),
        focusNode: vi.fn(),
        setSelectedNode: vi.fn(),
        init: vi.fn().mockResolvedValue(undefined),
        setView: vi.fn(),
        applyTheme: vi.fn(),
        setEffectsEnabled: vi.fn(),
        refreshVisibility: vi.fn(),
        destroy: vi.fn(),
        dispose: vi.fn(),
      };

      await TestBed.configureTestingModule({
        imports: [HexWorldPageComponent],
        providers: [
          provideSpanishI18n(),
          provideRouter([]),
          { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
          {
            provide: AuthService,
            useValue: {
              currentUser: signal({ id: 'teacher-1', role: 'teacher' }),
              roles: computed(() => 'teacher'),
            },
          },
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: {
                queryParamMap: {
                  get: (): string | null => null,
                },
                paramMap: {
                  get: (key: string): string | null =>
                    key === 'id' ? COURSE_SEED_ID : key === 'sectionId' ? 'u1' : null,
                },
              },
            },
          },
        ],
      })
        .overrideComponent(HexWorldPageComponent, {
          set: {
            providers: [{ provide: World3dService, useValue: mockWorld3d }],
          },
        })
        .compileComponents();

      const fixture = TestBed.createComponent(HexWorldPageComponent);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      const comp = fixture.componentInstance;
      expect(comp.roadmapId()).toBeNull();
      expect(comp.unitQuery()).toBeUndefined();
    });
  });
});

describe('HexWorldPageComponent — unit lookup failures (audit ERR-303, ERR-304)', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  /** Opens a unit of `courseId` (empty: reached by `student/play/:sectionId`) after `arrange`. */
  async function open(
    courseId: string,
    sectionId: string,
    arrange: (port: RoadmapDataPort) => void,
  ): Promise<{
    comp: HexWorldPageComponent;
    root: HTMLElement;
    fixture: ComponentFixture<HexWorldPageComponent>;
  }> {
    await TestBed.configureTestingModule({
      imports: [HexWorldPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1', role: 'student' }),
            roles: computed(() => 'student'),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: { get: (): string | null => null },
              paramMap: {
                get: (key: string): string | null =>
                  key === 'id' ? courseId : key === 'sectionId' ? sectionId : null,
              },
            },
          },
        },
      ],
    })
      .overrideComponent(HexWorldPageComponent, {
        set: { providers: [{ provide: World3dService, useValue: worldStub() }] },
      })
      .compileComponents();
    arrange(TestBed.inject(RoadmapDataPort));

    const fixture = TestBed.createComponent(HexWorldPageComponent);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    return { comp: fixture.componentInstance, root: html(fixture), fixture };
  }

  it('says the lookup failed, not that the world is missing, when the roadmap read fails with a 500', async () => {
    const { comp, root } = await open(COURSE_SEED_ID, 'u1', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('boom'), { status: 500 })),
      );
    });

    expect(comp.lookupFailed()).toBe(true);
    expect(comp.missing()).toBe(false);
    expect(root.textContent).toContain('No pudimos consultar la información de la unidad');
    expect(root.textContent).toContain('Reintentar');
    expect(root.textContent).not.toContain('Mundo no encontrado');
  });

  it('also treats a network failure (status 0) as a failed lookup', async () => {
    const { comp } = await open(COURSE_SEED_ID, 'u1', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('offline'), { status: 0 })),
      );
    });

    expect(comp.lookupFailed()).toBe(true);
    expect(comp.missing()).toBe(false);
  });

  it.each([408, 425, 429, 502])(
    'treats a temporary %i as a failed lookup, not as a missing world or another unit',
    async status => {
      const { comp, root } = await open(COURSE_SEED_ID, 'u1', port => {
        vi.spyOn(port, 'getRoadmap').mockReturnValue(
          throwError(() => Object.assign(new Error('later'), { status })),
        );
      });

      expect(comp.lookupFailed()).toBe(true);
      expect(comp.missing()).toBe(false);
      expect(root.textContent).not.toContain('Mundo no encontrado');
    },
  );

  it("keeps «missing» for an explicit 403 (the unit is not the student's)", async () => {
    const { comp } = await open(COURSE_SEED_ID, 'u1', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('forbidden'), { status: 403 })),
      );
    });

    expect(comp.lookupFailed()).toBe(false);
    expect(comp.missing()).toBe(true);
  });

  it('recovers through the retry control of the failed lookup state, and back-to-courses stays', async () => {
    const { comp, root } = await open(COURSE_SEED_ID, 'u1', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('offline'), { status: 0 })),
      );
    });
    const retryWorld = vi.spyOn(comp, 'retryWorld').mockImplementation(() => undefined);
    const retry = Array.from(root.querySelectorAll<HTMLElement>('app-error-state button')).find(
      button => button.textContent?.includes('Reintentar'),
    );

    expect(retry).toBeDefined();
    retry?.click();

    expect(retryWorld).toHaveBeenCalledTimes(1);
    expect(root.querySelector('app-error-state a')?.textContent).toContain('Volver a Mis cursos');
    expect(root.querySelector('[role="alert"]')).not.toBeNull();
  });

  it('says «not found» instead of opening another unit, with the way back to the archipelago', async () => {
    const { comp, root } = await open(COURSE_SEED_ID, 'u9-not-in-the-roadmap', () => undefined);

    expect(comp.missing()).toBe(true);
    expect(comp.activeUnitId()).toBe('');
    expect(root.textContent).toContain('Mundo no encontrado');
    const way = root.querySelector('generic-empty-state a');
    expect(way?.textContent).toContain('Volver al archipiélago');
    expect(way?.getAttribute('href')).toContain(`/roadmap/play/${COURSE_SEED_ID}`);
  });

  it('keeps «not found» for a 404, which really means the course has no such roadmap', async () => {
    const { comp } = await open(COURSE_SEED_ID, 'u1', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('missing'), { status: 404 })),
      );
    });

    expect(comp.missing()).toBe(true);
    expect(comp.lookupFailed()).toBe(false);
  });

  it('shows not found for a malformed section id (400), with a way back to the archipelago', async () => {
    const { comp, root } = await open(COURSE_SEED_ID, 'not-a-uuid', port => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => Object.assign(new Error('bad request'), { status: 400 })),
      );
    });

    expect(comp.missing()).toBe(true);
    expect(comp.lookupFailed()).toBe(false);
    expect(root.textContent).toContain('Mundo no encontrado');
    expect(root.querySelector('generic-empty-state a')?.textContent).toContain(
      'Volver al archipiélago',
    );
  });

  it('says the lookup failed when the course list cannot be read and the unit is not in the route course', async () => {
    const { comp } = await open('', 'u1', port => {
      vi.spyOn(port, 'listCourses').mockReturnValue(
        throwError(() => Object.assign(new Error('boom'), { status: 503 })),
      );
    });

    expect(comp.lookupFailed()).toBe(true);
    expect(comp.missing()).toBe(false);
  });

  it('does not substitute another unit when the course list failed and the requested unit is absent', async () => {
    const { comp } = await open(COURSE_SEED_ID, 'unknown-unit', port => {
      vi.spyOn(port, 'listCourses').mockReturnValue(
        throwError(() => Object.assign(new Error('offline'), { status: 0 })),
      );
    });

    expect(comp.lookupFailed()).toBe(true);
    expect(comp.missing()).toBe(false);
    expect(comp.activeUnitId()).toBe('');
  });

  it('does not treat the deliberate courses.not-owned-by-roadmap answer as a failure', async () => {
    const { comp } = await open('', 'u-does-not-exist', port => {
      vi.spyOn(port, 'listCourses').mockReturnValue(
        throwError(() =>
          Object.assign(new Error('not owned'), {
            status: 501,
            code: 'courses.not-owned-by-roadmap',
          }),
        ),
      );
    });

    expect(comp.lookupFailed()).toBe(false);
    expect(comp.missing()).toBe(true);
  });
});
