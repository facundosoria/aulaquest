import { BreakpointObserver } from '@angular/cdk/layout';
import { NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { map } from 'rxjs';
import {
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericCopyButton,
  GenericDisclosure,
  GenericIcon,
  GenericListItem,
  GenericOptionCard,
  GenericOptionCards,
  GenericSegmented,
  GenericSegmentedOption,
  GenericStep,
  GenericStepper,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  AGENT_CLIENTS,
  AGENT_OS_IDS,
  AgentClientId,
  AgentOs,
  agentClient,
  buildClientRecipe,
  isAgentClientId,
  isAgentOs,
} from '../../data-access/agent-connect.data';

/** Below this width the client picker becomes a one-row segmented control. */
const NARROW_QUERY = '(max-width: 60rem)';
/** Below this width the client names get short, so the segmented control does not clip them. */
const PHONE_QUERY = '(max-width: 40rem)';

const REDUCED_MOTION_QUERY = '(prefers-reduced-motion: reduce)';

const KEYS = 'profile.agentAccess.install';

/** The five steps, in order; each one's title doubles as its stepper label. */
const STEP_IDS = ['requirements', 'token', 'save', 'register', 'verify'];

/** Example requests the "Probalo" section offers to copy. */
const TRY_KEYS = ['cohorts', 'sections', 'question', 'unit'];

/** The five checks of "Si algo falla". */
const TROUBLE_KEYS = ['rejected', 'login', 'forbidden', 'rateLimited', 'unavailable'];

/**
 * "Conectar agente": the steps to register the AulaQuest MCP server in a terminal AI client on
 * the person's system. Presentational: the page owns the selection (and keeps it in the URL) and
 * opens the token dialog when asked.
 */
@Component({
  selector: 'app-agent-connect-panel',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericCopyButton,
    GenericDisclosure,
    GenericIcon,
    GenericListItem,
    GenericOptionCards,
    GenericSegmented,
    GenericStepper,
    GenericText,
    GenericTitle,
    NgTemplateOutlet,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './agent-connect-panel.component.html',
  styleUrl: './agent-connect-panel.component.css',
})
export class AgentConnectPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly breakpoints = inject(BreakpointObserver);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Public address of the MCP server the snippets register. */
  readonly serverUrl = input.required<string>();
  readonly os = model<AgentOs>('linux');
  readonly client = model<AgentClientId>('claude-code');
  /** Asks the page to open the token dialog. */
  readonly createToken = output<void>();

  protected readonly narrow = toSignal(
    this.breakpoints.observe(NARROW_QUERY).pipe(map(state => state.matches)),
    { initialValue: false },
  );
  protected readonly phone = toSignal(
    this.breakpoints.observe(PHONE_QUERY).pipe(map(state => state.matches)),
    { initialValue: false },
  );

  /** The step that is open (UI only); `-1` once the person folds it. */
  protected readonly currentStep = signal(0);
  /** Accent of the open step only; the closed ones stay neutral. */
  protected readonly accent = 'var(--tpi-primary)';

  protected readonly stepItems = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return STEP_IDS.map(id => ({ id, label: this.i18n.t(`${KEYS}.steps.${id}.title`) }));
  });

  protected readonly tryKeys = TRY_KEYS;
  protected readonly troubleKeys = TROUBLE_KEYS;

  /** Spoken when the person changes the system or the client, never on the first render. */
  protected readonly announcement = signal('');

  protected readonly current = computed(() => agentClient(this.client()));
  protected readonly osLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEYS}.os.${this.os()}`);
  });

  protected readonly recipe = computed(() => {
    this.i18n.lang();
    return buildClientRecipe(
      this.client(),
      this.os(),
      this.serverUrl(),
      this.i18n.t(`${KEYS}.steps.save.prompt`),
    );
  });

  protected readonly osOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return AGENT_OS_IDS.map(id => ({ value: id, label: this.i18n.t(`${KEYS}.os.${id}`) }));
  });

  /** The sidebar list: name and the "No probado" tag, no description. */
  protected readonly clientCards = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    const untested = this.i18n.t(`${KEYS}.untestedTag`);
    return AGENT_CLIENTS.map(item => ({
      value: item.id,
      title: item.title,
      icon: 'terminal' as const,
      ...(item.tested ? {} : { tag: untested, tagTone: 'gold' as const }),
    }));
  });

  /** The one-row bar of narrow screens; short names on a phone. */
  protected readonly clientSegments = computed<GenericSegmentedOption[]>(() =>
    AGENT_CLIENTS.map(item => ({
      value: item.id,
      label: this.phone() ? item.short : item.title,
    })),
  );

  protected pickOs(value: string | undefined): void {
    if (!isAgentOs(value) || value === this.os()) return;
    this.os.set(value);
    this.announce();
  }

  protected pickClient(value: string | undefined): void {
    if (!isAgentClientId(value) || value === this.client()) return;
    this.client.set(value);
    this.announce();
  }

  /** A disclosure was folded or unfolded: unfolding it makes it the only open step. */
  protected toggleStep(index: number, open: boolean): void {
    if (open) this.goToStep(index);
    else if (this.currentStep() === index) this.currentStep.set(-1);
  }

  protected goToStep(index: number): void {
    this.currentStep.set(index);
    afterNextRender(
      () => {
        const behavior = this.breakpoints.isMatched(REDUCED_MOTION_QUERY) ? 'auto' : 'smooth';
        this.host.nativeElement
          .querySelectorAll('.steps > li')
          [index]?.scrollIntoView({ behavior, block: 'start' });
      },
      { injector: this.injector },
    );
  }

  private announce(): void {
    this.announcement.set(
      this.i18n.t(`${KEYS}.showing`, { client: this.current().title, os: this.osLabel() }),
    );
  }
}
