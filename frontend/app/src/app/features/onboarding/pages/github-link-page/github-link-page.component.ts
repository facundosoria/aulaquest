import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import {
  AppearanceService,
  GenericBadge,
  GenericButton,
  GenericIcon,
  GenericOptionCards,
  GenericSpinner,
  GenericStepper,
  GenericTitle,
  type AppearanceName,
  type GenericIconName,
  type GenericOptionCard,
  type GenericStep,
} from '@2026-p4-fe/ui';
import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { primaryRole } from '../../../../core/layout/navigation/navigation';
import { Role } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { MascotVisibilityService } from '../../../../core/mascot/mascot-visibility.service';
import { PlatformMascotComponent } from '../../../../core/ui/mascot/platform-mascot.component';
import { GitLinkProvider, GitLinkService } from '../../data-access/git-link.service';
import { RobotHandoff, StudentTourService } from '../../../student-tour/student-tour.service';
import { DesktopSetupPanelComponent } from '../../../desktop-setup/ui/desktop-setup-panel/desktop-setup-panel.component';
import { LinkedProvidersPanelComponent } from '../../../profile/pages/linked-providers-panel/linked-providers-panel.component';

/** Short tag shown as a chip in a step. */
interface StepChip {
  icon: GenericIconName;
  tone: 'primary' | 'secondary' | 'gold' | 'success';
  labelKey: string;
}

/**
 * One wizard step: short copy and chips. `picksStyle` swaps the
 * chips for the arcade/sober picker.
 */
interface WizardStep {
  id: string;
  icon: GenericIconName;
  titleKey: string;
  bodyKey: string;
  chips: readonly StepChip[];
  picksStyle?: boolean;
}

const ALL_PROVIDERS: readonly GitLinkProvider[] = ['GITHUB', 'BITBUCKET', 'GITLAB'];

const chip = (
  icon: GenericIconName,
  tone: StepChip['tone'],
  role: string,
  name: string,
): StepChip => ({ icon, tone, labelKey: `onboarding.wizard.account.chips.${role}.${name}` });

/** What each role does on the platform: the only step content that depends on the role. */
const ACCOUNT_CHIPS: Record<Role, readonly StepChip[]> = {
  STUDENT: [
    chip('swords', 'gold', 'student', 'challenges'),
    chip('map', 'secondary', 'student', 'roadmap'),
    chip('trophy', 'success', 'student', 'ranking'),
  ],
  PROFESSOR: [
    chip('swords', 'gold', 'professor', 'challenges'),
    chip('map', 'secondary', 'professor', 'roadmaps'),
    chip('check', 'success', 'professor', 'grading'),
  ],
  GESTOR: [
    chip('users', 'primary', 'gestor', 'users'),
    chip('book', 'secondary', 'gestor', 'courses'),
    chip('trending-up', 'success', 'gestor', 'followUp'),
  ],
  ADMIN: [
    chip('users', 'primary', 'admin', 'organization'),
    chip('trending-up', 'gold', 'admin', 'reports'),
    chip('sliders', 'secondary', 'admin', 'config'),
  ],
};

/** Tour steps, the same for every role but the account chips. Picking a style never blocks. */
function tourSteps(role: Role): WizardStep[] {
  return [
    {
      id: 'account',
      icon: 'user',
      titleKey: 'onboarding.steps.account.title',
      bodyKey: 'onboarding.wizard.account.body',
      chips: ACCOUNT_CHIPS[role],
    },
    {
      id: 'security',
      icon: 'lock',
      titleKey: 'onboarding.steps.security.title',
      bodyKey: 'onboarding.wizard.security.body',
      chips: [
        { icon: 'key', tone: 'primary', labelKey: 'onboarding.wizard.security.chips.password' },
        { icon: 'inbox', tone: 'gold', labelKey: 'onboarding.wizard.security.chips.emailCode' },
      ],
    },
    {
      id: 'style',
      icon: 'palette',
      titleKey: 'onboarding.wizard.style.title',
      bodyKey: 'onboarding.wizard.style.body',
      chips: [],
      picksStyle: true,
    },
  ];
}

/** The step after linking: prepare the computer for the practical challenges (students). */
const EQUIPMENT_STEP: WizardStep = {
  id: 'equipment',
  icon: 'download',
  titleKey: 'onboarding.steps.equipment.title',
  bodyKey: 'onboarding.wizard.equipment.body',
  chips: [],
};

/** Provider linking, right after the tour steps. */
const REPOSITORIES_STEP: WizardStep = {
  id: 'repositories',
  icon: 'link',
  titleKey: 'onboarding.steps.repositories.title',
  bodyKey: 'onboarding.wizard.repositories.body',
  chips: [],
};

type Phase = 'checking' | 'entering' | 'tour' | 'link' | 'equipment';

/**
 * Onboarding = tour + at least one provider link (DEC-BB-12).
 * The tour alone does not open the gate while a provider is available.
 * When the admin switch makes linking optional, onboarding is the tour alone.
 */
@Component({
  selector: 'app-github-link-page',
  standalone: true,
  imports: [
    PlatformMascotComponent,
    GenericBadge,
    GenericButton,
    GenericIcon,
    GenericOptionCards,
    GenericSpinner,
    GenericStepper,
    GenericTitle,
    DesktopSetupPanelComponent,
    LinkedProvidersPanelComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown.enter)': 'onEnter($event)' },
  templateUrl: './github-link-page.component.html',
  styleUrl: './github-link-page.component.css',
})
export class GithubLinkPageComponent {
  private readonly authService = inject(AuthService);
  private readonly gitLinks = inject(GitLinkService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly appearanceService = inject(AppearanceService);
  private readonly studentTour = inject(StudentTourService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  private readonly role = computed(() => primaryRole(this.tokenStore.roles()));
  protected readonly steps = computed(() => tourSteps(this.role()));
  protected readonly appearance = this.appearanceService.appearance;
  /** The organization's mascot; `NONE` shows the card alone. */
  protected readonly mascot = inject(MascotVisibilityService).appMascot;
  /** The robot cheers for a moment when something good happens (a style picked). */
  protected readonly cheering = signal(false);
  private cheerTimer: ReturnType<typeof setTimeout> | undefined;

  /** The step on screen: the link phase shows the repositories step. */
  protected readonly currentStep = computed<WizardStep>(() => {
    if (this.phase() === 'equipment') return EQUIPMENT_STEP;
    return this.phase() === 'link' ? REPOSITORIES_STEP : this.steps()[this.stepIndex()];
  });

  protected readonly styleOptions = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'arcade',
        title: this.i18n.t('onboarding.wizard.style.arcade'),
        description: this.i18n.t('onboarding.wizard.style.arcadeHint'),
        icon: 'star',
      },
      {
        value: 'sober',
        title: this.i18n.t('onboarding.wizard.style.sober'),
        description: this.i18n.t('onboarding.wizard.style.soberHint'),
        icon: 'eye',
      },
    ];
  });
  protected readonly stepIndex = signal(0);
  protected readonly phase = signal<Phase>('checking');
  /** Every provider answered provider-not-supported: the tour alone lets in. */
  private readonly unavailableProviders = signal<GitLinkProvider[]>([]);
  protected readonly providersUnavailable = signal(false);

  protected readonly loading = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  /** Follows the claims: a refresh after the tour brings any change an ADMIN made meanwhile. */
  private readonly linkRequired = this.tokenStore.gitLinkRequired;
  private entering = false;
  private leaveTo = '/dashboard';
  /** An error came back from the provider. Stay on the list so it can be read. */
  private readonly showingNotice = this.gitLinks.hasNotice();
  /** The student prepares the computer after linking: the route `onboarding/equipo` opens it. */
  private readonly onEquipment = this.route.snapshot.data['equipment'] === true;
  /** Decided once: a refresh that changes the claims mid-tour must not read the links again. */
  private readonly checksLinks = this.linkRequired() && !this.showingNotice && !this.onEquipment;
  private readonly existingLinks = rxResource({
    params: () => (this.checksLinks ? true : undefined),
    stream: () => this.gitLinks.list(),
  });

  private readonly needsEquipment = computed(
    () => this.role() === 'STUDENT' && this.linkRequired(),
  );

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.cheerTimer));
    if (this.onEquipment) {
      // Not a student, or no link to make: there is nothing to prepare for.
      if (this.needsEquipment()) this.phase.set('equipment');
      else void this.router.navigateByUrl('/dashboard');
      return;
    }
    if (!this.checksLinks) {
      // With a notice the answer would be ignored: the providers list reads the links itself.
      this.phase.set(this.linkRequired() ? 'link' : 'tour');
      return;
    }
    effect(() => {
      if (this.existingLinks.isLoading()) return;
      const linked = this.existingLinks.hasValue() && this.existingLinks.value().length > 0;
      untracked(() => (linked ? this.enter() : this.phase.set('tour')));
    });
  }

  protected loadingLabel(): string {
    this.i18n.lang();
    return this.phase() === 'entering'
      ? this.i18n.t('onboarding.entering')
      : this.i18n.t('onboarding.loading');
  }

  /** Zero-based step shown by the visual-only stepper. Linking is the last one. */
  protected shownStep(): number {
    const last = this.progressSteps().length - 1;
    if (this.phase() === 'equipment') return last;
    return this.phase() === 'link' ? last - (this.needsEquipment() ? 1 : 0) : this.stepIndex();
  }

  protected readonly progressSteps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    const shown = [
      ...this.steps(),
      ...(this.linkRequired() ? [REPOSITORIES_STEP] : []),
      ...(this.needsEquipment() ? [EQUIPMENT_STEP] : []),
    ];
    return shown.map(step => ({
      id: step.id,
      label: this.i18n.t(`onboarding.stepper.${step.id}`),
      locked: true,
    }));
  });

  next(): void {
    if (this.stepIndex() < this.steps().length - 1) {
      this.stepIndex.update(i => i + 1);
    } else {
      this.submitTour();
    }
  }

  /**
   * Enter moves the tour forward, like the primary button. Buttons, links and fields keep their
   * own Enter, and nothing fires while a dialog (chat, notifications) has the focus.
   */
  protected onEnter(event: Event): void {
    const key = event as KeyboardEvent;
    const target = key.target as HTMLElement | null;
    if (key.repeat || key.isComposing || this.phase() !== 'tour' || this.loading()) return;
    if (
      target?.closest('button, a, input:not([type="radio"]), textarea, select, [role="dialog"]')
    ) {
      return;
    }
    key.preventDefault();
    this.next();
  }

  /** One step back: from the provider list to the last tour step, or to the previous tour step. */
  back(): void {
    this.errorMessage.set(null);
    if (this.phase() === 'link') {
      this.phase.set('tour');
      this.stepIndex.set(this.steps().length - 1);
    } else if (this.stepIndex() > 0) {
      this.stepIndex.update(i => i - 1);
    }
  }

  /** Records the tour. Alone it never clears first_login while a provider is on. */
  private submitTour(): void {
    if (this.loading()) return;
    this.loading.set(true);
    this.errorMessage.set(null);
    this.authService.patchOnboarding({ tourOk: true }).subscribe({
      next: () => {
        // The page tells a failed confirmation itself.
        this.authService.refresh({ quiet: true }).subscribe({
          next: () => {
            this.loading.set(false);
            // Both providers off: the tour alone already closed onboarding.
            if (this.tokenStore.onboardingPending()) this.phase.set('link');
            else this.enter();
          },
          error: () => {
            this.loading.set(false);
            if (this.linkRequired()) {
              this.phase.set('link');
              return;
            }
            // Without a confirmed first_login=false the gate stays: the button retries.
            this.errorMessage.set(this.i18n.t('onboarding.errors.confirm'));
          },
        });
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.errorMessage.set(
          error instanceof ApiError && error.slug === 'validation'
            ? this.i18n.t('onboarding.errors.tour')
            : this.i18n.t('onboarding.errors.complete'),
        );
      },
    });
  }

  /** Applies and stores the picked appearance, like the account menu does. */
  protected pickStyle(value: string | undefined): void {
    if (value !== 'arcade' && value !== 'sober') return;
    this.appearanceService.set(value satisfies AppearanceName);
    this.cheer();
  }

  private cheer(): void {
    clearTimeout(this.cheerTimer);
    this.cheering.set(true);
    this.cheerTimer = setTimeout(() => this.cheering.set(false), 1200);
  }

  protected markUnavailable(provider: GitLinkProvider): void {
    const next = this.unavailableProviders().includes(provider)
      ? this.unavailableProviders()
      : [...this.unavailableProviders(), provider];
    this.unavailableProviders.set(next);
    this.providersUnavailable.set(ALL_PROVIDERS.every(item => next.includes(item)));
  }

  /** With a link, or with both providers off, the tour is enough to enter. */
  enter(): void {
    if (this.entering) return;
    this.entering = true;
    // From the equipment step the way on is the home; from anywhere else it passes through it.
    this.leaveTo = this.onEquipment || !this.needsEquipment() ? '/dashboard' : '/onboarding/equipo';
    if (this.role() === 'STUDENT') this.studentTour.queueAfterOnboarding(this.robotBox());
    if (this.onEquipment) {
      // The link already closed the onboarding and its claims were refreshed: only the way on is left.
      void this.router.navigateByUrl(this.leaveTo);
      return;
    }
    this.phase.set('entering');
    // Entering goes on whatever the refresh answers, so its failure is not worth a toast.
    this.authService.refresh({ quiet: true }).subscribe({
      next: () => this.finishOnboarding(),
      error: () => this.finishOnboarding(),
    });
  }

  /** A provider link leaves the app: the robot's box is kept so the tour can still fly it in. */
  protected rememberRobot(): void {
    if (this.role() === 'STUDENT') this.studentTour.rememberRobot(this.robotBox());
  }

  /** Where the robot's head is now, so the home tour can fly it in from there. */
  private robotBox(): RobotHandoff | null {
    const head = this.host.nativeElement.querySelector('app-platform-mascot');
    if (!head) return null;
    const box = head.getBoundingClientRect();
    return { left: box.left, top: box.top, width: box.width };
  }

  /** Refresh writes claims from /me and would put the gate back if it ran last. */
  private finishOnboarding(): void {
    this.authService.patchOnboardingClaims();
    void this.router.navigateByUrl(this.leaveTo);
  }
}
