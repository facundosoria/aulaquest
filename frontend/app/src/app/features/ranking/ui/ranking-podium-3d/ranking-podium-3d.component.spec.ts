import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AnimationClip } from 'three';
import { AvatarModularService } from '../../../harbor/data-access/avatar-modular.service';
import { sanitizeModularConfig } from '../../../harbor/data-access/avatar-config';
import { PodiumPresentationSession } from '../../data-access/podium-presentation-session';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  PODIUM_AVATAR_LOADER,
  PODIUM_SCENE_FACTORY,
  PODIUM_DANCE_LOADER,
  type PodiumAvatarLoader,
  type PodiumSceneFactory,
  type PodiumSceneHandle,
} from './podium-scene.loader';
import type { PodiumAvatar } from './podium-scene/podium-avatar';
import { RankingPodium3dComponent } from './ranking-podium-3d.component';
import type { RankingPodiumStageStep } from './ranking-podium-3d.models';

const STEPS: RankingPodiumStageStep[] = [
  {
    tier: 'gold',
    medalKey: 'ranking.page.topThree.gold',
    position: 1,
    label: 'Compilador Ágil',
    isMe: false,
    others: 1,
    value: 480,
    metric: 'xp',
  },
  {
    tier: 'silver',
    medalKey: 'ranking.page.topThree.silver',
    position: 2,
    label: 'Ana Pérez',
    isMe: true,
    others: 0,
    value: 410,
    metric: 'xp',
  },
  {
    tier: 'bronze',
    medalKey: 'ranking.page.topThree.bronze',
    position: null,
    label: null,
    isMe: false,
    others: 0,
    value: null,
    metric: 'xp',
  },
];

describe('RankingPodium3dComponent', () => {
  let fixture: ComponentFixture<RankingPodium3dComponent>;
  let el: HTMLElement;
  let scene: PodiumSceneHandle;
  let factory: PodiumSceneFactory;
  let loadAvatar: PodiumAvatarLoader;
  let loadDance: ReturnType<typeof vi.fn>;
  const preferences = {
    read: vi.fn(() => sanitizeModularConfig(null)),
    load: vi.fn(() => Promise.resolve()),
    save: vi.fn(),
  };
  const made: PodiumAvatar[] = [];
  const avatarOf = (): PodiumAvatar => {
    const next = {
      group: {} as PodiumAvatar['group'],
      pet: null,
      tick: vi.fn(),
      dispose: vi.fn(),
      setDancing: vi.fn(),
      playDance: vi.fn(),
      isDancing: vi.fn(() => false),
      canDance: vi.fn(() => true),
    };
    made.push(next);
    return next;
  };

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  function render(steps: RankingPodiumStageStep[]): void {
    fixture.componentRef.setInput('steps', steps);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    scene = {
      setSteps: vi.fn(),
      rotate: vi.fn(),
      zoomStep: vi.fn(),
      resetCamera: vi.fn(),
      replayIntro: vi.fn(),
      startPresentation: vi.fn(() => true),
      skipPresentation: vi.fn(),
      setPresentationListener: vi.fn(),
      viewTable: vi.fn(),
      inspectCharacter: vi.fn(),
      playStepDance: vi.fn(),
      setDanceStateListener: vi.fn(),
      setTableViewListener: vi.fn(),
      setStepAvatar: vi.fn(),
      setContent: vi.fn(),
      setStepClickListener: vi.fn(),
      dispose: vi.fn(),
    };
    factory = vi.fn(() => Promise.resolve(scene));
    made.length = 0;
    loadAvatar = vi.fn(() => Promise.resolve(avatarOf()));
    loadDance = vi.fn().mockResolvedValue(new AnimationClip('selected-dance', 2, []));
    preferences.save.mockClear();
    await TestBed.configureTestingModule({
      imports: [RankingPodium3dComponent],
      providers: [
        provideSpanishI18n(),
        { provide: PODIUM_SCENE_FACTORY, useValue: factory },
        { provide: PODIUM_AVATAR_LOADER, useValue: loadAvatar },
        { provide: PODIUM_DANCE_LOADER, useValue: loadDance },
        { provide: AvatarModularService, useValue: preferences },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(RankingPodium3dComponent);
    el = fixture.nativeElement as HTMLElement;
  });

  it('lists the three steps with their place, name, shared places and XP, gold first', () => {
    render(STEPS);

    const cards = Array.from(el.querySelectorAll<HTMLElement>('.podium3d-card'));
    expect(cards).toHaveLength(3);
    expect(cards[0].textContent).toContain('1.º puesto · Oro');
    expect(cards[0].textContent).toContain('Compilador Ágil');
    expect(cards[0].textContent).toContain('+1 con el mismo puesto');
    expect(cards[0].textContent).toContain('480');
    expect(cards[1].classList).toContain('me');
  });

  it('shows the grade, not the XP, when the ranking goes by grade', () => {
    render(STEPS.map(step => ({ ...step, metric: 'score' as const })));

    const unit = el.querySelector('.podium3d-value')?.textContent ?? '';
    expect(unit).toContain('Nota');
    expect(unit).not.toContain('XP');
  });

  it('keeps an empty step disabled and emits the tier of a step with somebody on it', () => {
    render(STEPS);
    const opened: string[] = [];
    fixture.componentInstance.stepOpened.subscribe(tier => opened.push(tier));

    const cards = Array.from(el.querySelectorAll<HTMLButtonElement>('.podium3d-card'));
    expect(cards[2].disabled).toBe(true);
    expect(cards[2].textContent).toContain('Puesto libre');

    cards[2].click();
    cards[1].click();
    expect(opened).toEqual(['silver']);
  });

  it('marks the stage as decoration and leaves the data to the list', () => {
    render(STEPS);

    expect(el.querySelector('.podium3d-stage')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('section')?.getAttribute('aria-label')).toBe('Podio 3D del ranking');
  });

  it('announces nearby places without medals, even when they include the first positions', () => {
    render(
      STEPS.map((step, i) => ({
        ...step,
        variant: 'nearby' as const,
        position: i + 1,
        label: `Student ${i}`,
        others: 0,
        medalKey: i === 1 ? 'ranking.page.you' : 'ranking.settings.previousPosition',
      })),
    );
    expect(el.querySelector('h2')?.textContent?.trim()).toBe('Puestos cercanos en 3D');
    expect(el.querySelector('section')?.getAttribute('aria-label')).toBe('Puestos cercanos en 3D');
    expect(el.querySelectorAll('.podium3d-medal')).toHaveLength(0);
    expect(el.querySelector('.podium3d-card.me')?.textContent).toContain('2.º puesto · Vos');
  });

  it('assigns medals by real position instead of pedestal slot', () => {
    render(STEPS.map((step, i) => ({ ...step, position: i + 2, label: `Student ${i}` })));
    expect(
      [...el.querySelectorAll('.podium3d-medal')].map(item => item.textContent?.trim()),
    ).toEqual(['🥈', '🥉']);
  });

  describe('scene', () => {
    it('ends a presentation when the full ranking panel opens', async () => {
      render(STEPS);
      await fixture.whenStable();
      const notify = vi.mocked(scene.setPresentationListener).mock.calls[0][0]!;
      notify({ tier: 'silver', progress: 0 });
      fixture.detectChanges();
      fixture.componentRef.setInput('presentationBlocked', true);
      fixture.detectChanges();
      expect(scene.skipPresentation).toHaveBeenCalledOnce();
    });

    it('does not start or offer camera choreography with reduced motion', async () => {
      fixture.destroy();
      vi.stubGlobal(
        'matchMedia',
        vi.fn(() => ({
          matches: true,
          addEventListener: vi.fn(),
          removeEventListener: vi.fn(),
        })),
      );
      fixture = TestBed.createComponent(RankingPodium3dComponent);
      el = fixture.nativeElement as HTMLElement;
      fixture.componentRef.setInput('presentationKey', 'reduced-course');
      render(STEPS);
      await fixture.whenStable();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(scene.setStepAvatar).toHaveBeenCalledTimes(2);
      });
      expect(scene.startPresentation).not.toHaveBeenCalled();
      expect(el.querySelector('[data-podium-presentation]')).toBeNull();
    });

    it('presents a course only after all occupied avatars have settled loading', async () => {
      const pending: ((avatar: PodiumAvatar) => void)[] = [];
      vi.mocked(loadAvatar).mockImplementation(() => new Promise(resolve => pending.push(resolve)));
      fixture.componentRef.setInput('presentationKey', 'cinematic-course');
      render(STEPS);
      await fixture.whenStable();
      expect(scene.startPresentation).not.toHaveBeenCalled();
      expect(pending).toHaveLength(2);
      pending[0](avatarOf());
      await Promise.resolve();
      expect(scene.startPresentation).not.toHaveBeenCalled();
      pending[1](avatarOf());
      await vi.waitFor(() => expect(scene.startPresentation).toHaveBeenCalledOnce());
      expect(TestBed.inject(PodiumPresentationSession).claim('cinematic-course')).toBe(false);
    });

    it('reports that the scene is ready without waiting for every avatar', async () => {
      const pending: ((avatar: PodiumAvatar) => void)[] = [];
      vi.mocked(loadAvatar).mockImplementation(() => new Promise(resolve => pending.push(resolve)));
      const settled = vi.fn();
      fixture.componentInstance.settled.subscribe(settled);
      render(STEPS);
      await fixture.whenStable();
      fixture.detectChanges();
      await vi.waitFor(() => expect(settled).toHaveBeenCalledOnce());
      fixture.detectChanges();
      expect(el.querySelector('.podium3d-controls')?.hasAttribute('inert')).toBe(false);
      pending[0](avatarOf());
      await Promise.resolve();
      expect(settled).toHaveBeenCalledOnce();
      pending[1](avatarOf());
      await vi.waitFor(() => expect(settled).toHaveBeenCalledOnce());
      fixture.detectChanges();
      expect(el.querySelector('.podium3d-controls')?.hasAttribute('inert')).toBe(false);
    });

    it.each(['Escape', 'skip button'])(
      'shows only public data during the presentation and restores controls with the %s',
      async action => {
        render(STEPS.map(step => ({ ...step, badges: 3, level: 4 })));
        await fixture.whenStable();
        const notify = vi.mocked(scene.setPresentationListener).mock.calls[0][0]!;
        vi.mocked(scene.skipPresentation).mockImplementation(() => notify(null));
        notify({ tier: 'gold', progress: 0 });
        fixture.detectChanges();
        const caption = el.querySelector('.podium-cinema-caption')!;
        expect(caption.textContent).toContain('Compilador Ágil');
        expect(caption.textContent).toContain('480');
        expect(caption.textContent).toContain('3 insignias');
        expect(caption.textContent).toContain('Nivel 4');
        expect(el.querySelector('.podium3d-controls')).toBeNull();
        expect(el.querySelector('.podium3d-steps')?.hasAttribute('inert')).toBe(true);
        if (action === 'Escape') {
          const escape = new KeyboardEvent('keydown', { key: 'Escape', cancelable: true });
          document.dispatchEvent(escape);
          expect(escape.defaultPrevented).toBe(true);
        } else {
          el.querySelector<HTMLButtonElement>('.podium-cinema-skip')!.click();
        }
        fixture.detectChanges();
        await fixture.whenStable();
        expect(scene.skipPresentation).toHaveBeenCalledOnce();
        expect(el.querySelector('.podium-cinema')).toBeNull();
        expect(el.querySelector('.podium3d-controls')).not.toBeNull();
      },
    );

    it('does not interrupt someone who already opened the classification while avatars were loading', async () => {
      const pending: ((avatar: PodiumAvatar) => void)[] = [];
      vi.mocked(loadAvatar).mockImplementation(() => new Promise(resolve => pending.push(resolve)));
      fixture.componentRef.setInput('presentationKey', 'late-course');
      render(STEPS);
      await fixture.whenStable();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector('[data-podium-home]')).not.toBeNull();
      });
      el.querySelector<HTMLButtonElement>('[data-podium-home]')!.click();
      pending.forEach(resolve => resolve(avatarOf()));
      await vi.waitFor(() => expect(scene.setStepAvatar).toHaveBeenCalledTimes(2));
      expect(scene.startPresentation).not.toHaveBeenCalled();
    });

    it('offers manual replay without exposing a character editing action for other students', async () => {
      render(STEPS.map(step => ({ ...step, isMe: false })));
      await fixture.whenStable();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector<HTMLButtonElement>('[data-podium-presentation]')?.disabled).toBe(
          false,
        );
      });
      el.querySelector<HTMLButtonElement>('[data-podium-presentation]')!.click();
      expect(scene.startPresentation).toHaveBeenCalledOnce();
      expect(el.querySelector('[data-emote]')).toBeNull();
    });

    const openWheel = async (tier: 'silver' | 'gold'): Promise<void> => {
      await fixture.whenStable();
      vi.mocked(scene.setDanceStateListener).mock.calls[0][0]?.(true, false);
      fixture.componentRef.setInput('inspectedTier', tier);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    it('shows the emotes on the own character and plays the chosen dance', async () => {
      render(STEPS);
      await openWheel('silver');
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelectorAll('[data-emote]').length).toBeGreaterThan(8);
      });
      expect(el.querySelector('[data-emote="twerk"]')).toBeNull();
      const choice = el.querySelector<HTMLButtonElement>('[data-emote="breakdance"]')!;
      expect(choice.getAttribute('aria-pressed')).toBe('false');
      choice.click();
      fixture.detectChanges();
      expect(choice.getAttribute('aria-pressed')).toBe('true');
      expect(loadDance).toHaveBeenCalledWith('breakdance');
      await vi.waitFor(() =>
        expect(scene.playStepDance).toHaveBeenCalledWith(
          'silver',
          expect.objectContaining({ name: 'selected-dance' }),
          true,
        ),
      );
      // Trying an emote keeps the equipped one; the button is what saves it.
      expect(preferences.save).not.toHaveBeenCalled();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector('.podium3d-equip')).not.toBeNull();
      });
      el.querySelector<HTMLButtonElement>('.podium3d-equip')!.click();
      await vi.waitFor(() =>
        expect(preferences.save).toHaveBeenCalledWith(
          expect.objectContaining({ danceId: 'breakdance' }),
        ),
      );
    });

    it('never saves the stand-in when the student has no character of their own', async () => {
      preferences.read.mockReturnValueOnce(null as never).mockReturnValueOnce(null as never);
      render(STEPS);
      await openWheel('silver');
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelectorAll('[data-emote]').length).toBeGreaterThan(8);
      });
      el.querySelector<HTMLButtonElement>('[data-emote="thriller"]')!.click();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector('.podium3d-equip')).not.toBeNull();
      });
      preferences.read.mockReturnValue(null as never);
      const equip = el.querySelector<HTMLButtonElement>('.podium3d-equip')!;
      equip.click();
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(equip.parentElement?.querySelector('[role="status"]')?.textContent).toContain(
          'Primero guardá tu personaje en el Puerto.',
        );
      });
      expect(preferences.save).not.toHaveBeenCalled();
      preferences.read.mockImplementation(() => sanitizeModularConfig(null));
    });

    it('shows no emotes on the character of somebody else', async () => {
      render(STEPS);
      await openWheel('gold');
      await new Promise(done => setTimeout(done));
      fixture.detectChanges();
      expect(el.querySelector('.podium3d-emotes')).toBeNull();
    });

    it("replaces a retired equipped dance when opening somebody else's sheet", async () => {
      render(
        STEPS.map(s => (s.tier === 'gold' ? { ...s, celebrationDance: 'salsa' as const } : s)),
      );
      await openWheel('gold');
      await vi.waitFor(() => expect(loadDance).toHaveBeenCalledWith('thriller'));
      await vi.waitFor(() =>
        expect(scene.playStepDance).toHaveBeenCalledWith('gold', expect.anything()),
      );
    });

    it('ignores a late dance load after closing the sheet', async () => {
      let resolve!: (clip: AnimationClip) => void;
      loadDance.mockReturnValue(
        new Promise<AnimationClip>(done => {
          resolve = done;
        }),
      );
      render(STEPS);
      await openWheel('silver');
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector('[data-emote]')).not.toBeNull();
      });
      el.querySelector<HTMLButtonElement>('[data-emote="thriller"]')!.click();
      fixture.componentRef.setInput('inspectedTier', null);
      fixture.detectChanges();
      resolve(new AnimationClip('late-dance', 2, []));
      await fixture.whenStable();
      expect(scene.playStepDance).not.toHaveBeenCalled();
      expect(preferences.save).not.toHaveBeenCalled();
    });

    it('loads after the first render, on the stage, and is told the steps', async () => {
      render(STEPS);
      await fixture.whenStable();

      expect(factory).toHaveBeenCalledWith(el.querySelector('.podium3d-stage'), STEPS);
      fixture.detectChanges();
      expect(scene.setSteps).toHaveBeenCalledWith(STEPS);
      expect(el.querySelector('.podium3d-stage')?.getAttribute('data-state')).toBe('ready');
    });

    it('keeps secondary controls collapsed and offers a synchronized table toggle', async () => {
      render(STEPS);
      await fixture.whenStable();
      fixture.detectChanges();
      expect(el.querySelector('.podium3d-extra-controls')).toBeNull();
      const primary = [...el.querySelectorAll<HTMLButtonElement>('.podium3d-controls > button')][0];
      expect(primary.textContent).toContain('Ver clasificación');
      primary.click();
      expect(scene.viewTable).toHaveBeenCalledOnce();
      const listener = vi.mocked(scene.setTableViewListener).mock.calls[0][0];
      listener?.(true);
      fixture.detectChanges();
      expect(primary.textContent).toContain('Volver al podio');
      primary.click();
      expect(scene.resetCamera).toHaveBeenCalledOnce();
      listener?.(false);
      fixture.detectChanges();
      expect(primary.textContent).toContain('Ver clasificación');
    });

    it('focuses the selected character and resets on closing the sheet', async () => {
      render(STEPS);
      await fixture.whenStable();
      fixture.componentRef.setInput('inspectedTier', 'silver');
      fixture.detectChanges();
      expect(scene.inspectCharacter).toHaveBeenLastCalledWith('silver');
      expect(el.querySelector('.podium3d-controls')).toBeNull();
      fixture.componentRef.setInput('inspectedTier', null);
      fixture.detectChanges();
      expect(scene.inspectCharacter).toHaveBeenLastCalledWith(null);
      await fixture.whenStable();
      fixture.detectChanges();
      expect(document.activeElement).toBe(el.querySelector('[data-podium-home]'));
      expect(el.querySelector('.podium3d-steps')?.contains(document.activeElement)).toBe(false);
    });

    describe('what the scene writes', () => {
      it('gives it the title, the course and the list beside the podium, in the page language', async () => {
        const cutoffs = [{ zone: 'p90', beforeRow: 0, label: 'P90 · puesto 3 de 30' }];
        fixture.componentRef.setInput('rows', [
          { position: 4, label: 'Linker Sereno', value: 300, metric: 'xp', isMe: false },
        ]);
        fixture.componentRef.setInput('cutoffs', cutoffs);
        fixture.componentRef.setInput('courseName', 'Programación IV');
        fixture.componentRef.setInput('me', { position: 12, value: 210, metric: 'xp' });
        render(STEPS);
        await fixture.whenStable();

        expect(scene.setContent).toHaveBeenLastCalledWith({
          rows: [{ position: 4, label: 'Linker Sereno', value: 300, metric: 'xp', isMe: false }],
          cutoffs,
          courseName: 'Programación IV',
          texts: expect.objectContaining({
            title: 'Ranking',
            board: 'Clasificación',
            xp: 'XP',
          }) as unknown,
        });
        // The same list stays in the DOM for screen readers.
        expect(el.textContent).toContain('Linker Sereno');
      });

      it('opens the holder of a step that is clicked in the scene, not an empty one', async () => {
        render(STEPS);
        await fixture.whenStable();
        const opened: string[] = [];
        fixture.componentInstance.stepOpened.subscribe(tier => opened.push(tier));
        const click = (
          scene.setStepClickListener as Mock<PodiumSceneHandle['setStepClickListener']>
        ).mock.calls[0][0]!;

        click('gold');
        click('bronze');
        expect(opened).toEqual(['gold']);

        fixture.destroy();
        expect(scene.setStepClickListener).toHaveBeenLastCalledWith(null);
      });
    });

    describe('avatars', () => {
      /** Lets the scene load and the avatars arrive: a chain of promises Angular does not track. */
      const settle = async (): Promise<void> => {
        await fixture.whenStable();
        await new Promise(resolve => setTimeout(resolve, 0));
      };
      const reconfigure = async (loader: PodiumAvatarLoader): Promise<void> => {
        loadAvatar = loader;
        TestBed.resetTestingModule();
        await TestBed.configureTestingModule({
          imports: [RankingPodium3dComponent],
          providers: [
            provideSpanishI18n(),
            { provide: PODIUM_SCENE_FACTORY, useValue: factory },
            { provide: PODIUM_AVATAR_LOADER, useValue: loadAvatar },
          ],
        }).compileComponents();
        fixture = TestBed.createComponent(RankingPodium3dComponent);
      };

      it('stands an avatar on every held step: the own one for the student, stand-ins for the rest', async () => {
        render(STEPS);
        await settle();

        expect(loadAvatar).toHaveBeenCalledTimes(2);
        expect(loadAvatar).toHaveBeenCalledWith({
          own: false,
          seed: 'Compilador Ágil',
          tier: 'gold',
        });
        expect(loadAvatar).toHaveBeenCalledWith({ own: true, seed: 'Ana Pérez', tier: 'silver' });
        expect(scene.setStepAvatar).toHaveBeenCalledWith('gold', made[0]);
        expect(scene.setStepAvatar).toHaveBeenCalledWith('silver', made[1]);
      });

      it('uses a stand-in character and omits XP for a peer whose identity and XP are hidden', async () => {
        render(
          STEPS.map(step =>
            step.tier === 'gold'
              ? { ...step, label: 'Alumno oculto', avatarSeed: 'hidden-place-1', value: null }
              : step,
          ),
        );
        await settle();

        expect(loadAvatar).toHaveBeenCalledWith(
          expect.objectContaining({ own: false, seed: 'hidden-place-1', tier: 'gold' }),
        );
        expect(scene.setStepAvatar).toHaveBeenCalledWith('gold', made[0]);
        expect(el.querySelector('[data-tier="gold"] .podium3d-card')?.textContent).not.toContain(
          'XP',
        );
      });

      it("dresses somebody else's step with the look the ranking publishes", async () => {
        const look = { characterClass: 'Mage', hairColor: '#c0ffee' };
        render(STEPS.map(s => (s.tier === 'gold' ? { ...s, celebrationAvatar: look } : s)));
        await settle();

        expect(loadAvatar).toHaveBeenCalledWith(
          expect.objectContaining({ own: false, tier: 'gold', celebrationAvatar: look }),
        );
      });

      it('asks again only for the step whose holder changed, and lets the old one go', async () => {
        render(STEPS);
        await settle();
        const goldBefore = made[0];

        render(
          STEPS.map(step => (step.tier === 'gold' ? { ...step, label: 'Parser Veloz' } : step)),
        );
        await settle();

        expect(loadAvatar).toHaveBeenCalledTimes(3);
        expect(loadAvatar).toHaveBeenLastCalledWith({
          own: false,
          seed: 'Parser Veloz',
          tier: 'gold',
        });
        expect(goldBefore.dispose).toHaveBeenCalledTimes(1);
        expect(scene.setStepAvatar).toHaveBeenCalledWith('gold', null);
      });

      it('keeps a figure on a step whose avatar could not be built', async () => {
        await reconfigure(vi.fn(() => Promise.resolve(null)));
        render(STEPS);
        await settle();

        expect(scene.setStepAvatar).toHaveBeenCalledWith('gold', 'figure');
        expect(scene.setStepAvatar).toHaveBeenCalledWith('silver', 'figure');
      });

      it('takes each avatar out of the scene before letting it go, when the stage goes away', async () => {
        render(STEPS);
        await settle();

        fixture.destroy();

        const setAvatar = scene.setStepAvatar as Mock<PodiumSceneHandle['setStepAvatar']>;
        expect(setAvatar).toHaveBeenCalledWith('gold', null);
        made.forEach(avatar => expect(avatar.dispose).toHaveBeenCalledTimes(1));
        const out = Math.max(
          ...setAvatar.mock.calls.map((call, i) =>
            call[1] === null ? setAvatar.mock.invocationCallOrder[i] : 0,
          ),
        );
        const released = (made[1].dispose as Mock).mock.invocationCallOrder[0];
        expect(Math.min(out, released)).toBeGreaterThan(0);
        expect(scene.dispose).toHaveBeenCalledTimes(1);
      });

      it('lets go of an avatar that arrives after the stage was destroyed', async () => {
        let arrive: (value: PodiumAvatar) => void = () => undefined;
        await reconfigure(vi.fn(() => new Promise<PodiumAvatar>(resolve => (arrive = resolve))));
        render(STEPS);
        await Promise.resolve();
        await Promise.resolve();
        await Promise.resolve();
        fixture.destroy();
        const late = avatarOf();
        arrive(late);
        await new Promise(resolve => setTimeout(resolve, 0));

        expect(late.dispose).toHaveBeenCalledTimes(1);
        expect(scene.setStepAvatar).not.toHaveBeenCalledWith(expect.anything(), late);
      });
    });

    it('moves the scene to the new steps instead of rebuilding it', async () => {
      render(STEPS);
      await fixture.whenStable();
      const next = STEPS.map(step => ({ ...step, value: 1 }));

      render(next);

      expect(scene.setSteps).toHaveBeenLastCalledWith(next);
      expect(factory).toHaveBeenCalledTimes(1);
    });

    it('frees the scene when the stage goes away', async () => {
      render(STEPS);
      await fixture.whenStable();

      fixture.destroy();

      expect(scene.dispose).toHaveBeenCalledTimes(1);
    });

    it('frees a scene that finishes loading after the stage was destroyed', async () => {
      render(STEPS);
      fixture.destroy();
      await Promise.resolve();
      await Promise.resolve();

      expect(scene.dispose).toHaveBeenCalledTimes(1);
    });

    it('keeps the list and says so when the browser cannot show the scene', async () => {
      TestBed.resetTestingModule();
      await TestBed.configureTestingModule({
        imports: [RankingPodium3dComponent],
        providers: [
          provideSpanishI18n(),
          { provide: PODIUM_SCENE_FACTORY, useValue: () => Promise.reject(new Error('no webgl')) },
        ],
      }).compileComponents();
      fixture = TestBed.createComponent(RankingPodium3dComponent);
      el = fixture.nativeElement as HTMLElement;
      render(STEPS);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(el.querySelector('.podium3d-note')?.textContent).toContain('escena 3D');
      expect(el.querySelectorAll('.podium3d-card')).toHaveLength(3);
    });
  });
});
