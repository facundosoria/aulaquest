import { HttpContext } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, catchError, map, of } from 'rxjs';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import {
  CAPABILITIES_ENDPOINT,
  CompositionCapabilitiesWire,
  toWebStacks,
} from './component-add.wire';
import { isInlineType } from './inline-attempt.models';
import { LanguageCatalogService } from './language-catalog.service';
import { ChallengeType, ProgrammingLanguage } from './practical-challenges.models';
import { VPCR_LANGUAGES } from './review-challenge.models';
import {
  CompatibilityInput,
  STANDALONE_LANGUAGE,
  StackBlockCode,
  TechnologyBlockCode,
  blockedFunctions,
  databaseTwin,
  stackBlockCode,
  stackCarriedDatabase,
  stackImpliedIds,
  stackPersistenceId,
  stackUnsupportedForType,
  technologyBlockCode,
} from './selection-compatibility';
import {
  EXECUTION_FUNCTION_QUESTION,
  ExecutionFunction,
  SelectionQuestion,
  SelectionRequest,
  SelectionResolution,
  TechnologyOption,
  WebStackOption,
  disabledReasonOf,
  isStandaloneLanguage,
  parseSelectionResolution,
  unavailableReasonOf,
} from './technology-selection.models';

const COMPOSITION_ENDPOINT = '/practical-challenge/technology-catalog/composition';

/** What the screen shows about the resolver: waiting, failed (retryable) or answered. */
export type SelectionState = 'idle' | 'loading' | 'error' | 'answered';

/** What the screen shows about the stack catalog: not asked for, waiting, failed or answered. */
export type StackCatalogState = 'idle' | 'loading' | 'error' | 'ready';

/**
 * The technologies an author picked and the backend's answer for them. The answer is always the
 * backend's: the client never deduces a language, a frontend or an execution function.
 *
 * The pick is a set kept in catalog order, so the request (and therefore the answer) is the same
 * whatever order the boxes were ticked in. A resource asks again on every change of the set, of the
 * challenge type or of the clarification answer, and drops the answer of a request that a newer one
 * replaced, so a slow response never overwrites a later pick.
 */
@Injectable()
export class TechnologySelectionStore {
  private readonly http = inject(HttpGenericService);
  private readonly catalog = inject(LanguageCatalogService);

  private readonly picked = signal<ReadonlySet<string>>(new Set());
  private readonly answer = signal<ExecutionFunction | null>(null);
  readonly h2RemovedWithJava = signal(false);

  /**
   * Set when ticking a technology moved the challenge type because the old one does not accept it;
   * the screen says so instead of changing the modality silently. Cleared by the next toggle.
   */
  readonly typeMoved = signal<{ readonly from: string; readonly to: string } | null>(null);

  /** Challenge type the resolver judges the selection for; undefined asks for the language default. */
  readonly challengeType = signal<string | undefined>(undefined);

  /** Technologies the catalog lists, in backend order. */
  readonly options = this.catalog.options;

  /**
   * The technologies the chosen modality offers, which is what a screen draws: the modality comes first and the
   * technologies follow from it. The catalog decides per modality (the pairs each entry publishes), so nothing here
   * is a matrix of languages. What stays in the list:
   * - what is ticked, so it can always be unticked;
   * - an entry the platform cannot offer at all, drawn disabled with its reason;
   * - the SQL entry when the modality publishes it (the query and the inline modalities), or, for a project
   *   modality, while nothing is ticked (SQL alone is a choice the author can make from any modality), once Java
   *   is ticked, where that entry stands for its H2 database, or while the chosen stack carries a database of its
   *   own (SQLite), where that entry stands for it;
   * - the H2 entry only while Java is ticked;
   * - a frontend framework (it publishes no pairs of its own) only when some language publishes a pair of this
   *   modality with that frontend, so Angular never shows under a modality no backend serves it for.
   * Without a chosen modality every entry is offered. A VPCR challenge offers every entry too, so the ones a
   * base-language review cannot take (SQL, a frontend, a database) stay visible and read as disabled instead
   * of vanishing ({@link disabledReason}).
   */
  readonly offeredOptions = computed<readonly TechnologyOption[]>(() => {
    const type = this.challengeType();
    const options = this.options();
    if (!type) return options;
    if (type === String(ChallengeType.VirtualPeerCodeReview)) return options;
    const ticked = this.picked();
    const javaTicked = options.some(option => option.language === 'JAVA' && ticked.has(option.id));
    const hasH2 = options.some(option => option.kind === 'persistence');
    const pairs = options.flatMap(option => option.combinations);
    // A standalone language that publishes no pair at all, in a catalog that publishes pairs for others,
    // has no combination the backend can create for any type, so it is not offered as a dead end.
    const catalogPublishesPairs = pairs.length > 0;
    const takesType = (option: TechnologyOption): boolean =>
      disabledReasonOf(option, type) === null &&
      !(
        catalogPublishesPairs &&
        option.combinations.length === 0 &&
        isStandaloneLanguage(option) &&
        (option.kind === 'dual' || option.kind === 'backend')
      );
    // A framework has no pairs of its own: the languages say with which modalities they can host it. An old
    // catalogue that publishes no pair for that frontend at all cannot say, so it is not hidden.
    const hostedFor = (option: TechnologyOption): boolean => {
      if (option.kind !== 'frontend' || option.combinations.length > 0) return true;
      const forFrontend = pairs.filter(pair => pair.frontendKind === option.id.toLowerCase());
      return (
        forFrontend.length === 0 ||
        forFrontend.some(pair => pair.challengeType === type && pair.available)
      );
    };
    return options.filter(option => {
      if (ticked.has(option.id)) return true;
      if (option.kind === 'persistence') return javaTicked;
      if (option.kind === 'neutral') {
        return (
          takesType(option) ||
          (ticked.size === 0 && this.disabledReason(option) === null) ||
          (javaTicked && hasH2) ||
          stackCarriedDatabase(this.chosenStack()) !== null
        );
      }
      return !option.available || (takesType(option) && hostedFor(option));
    });
  });

  /** The pick in catalog order, whatever order it was made in. */
  readonly selection = computed<readonly string[]>(() => {
    const known = this.options().map(option => option.id);
    const picked = this.picked();
    // Never silently turn an unknown saved id into a different, valid composition.
    return [
      ...known.filter(id => picked.has(id)),
      ...[...picked].filter(id => !known.includes(id)).sort(),
    ];
  });

  /**
   * The execution function the author chose for a standalone JavaScript pick. A function kept from
   * another pick (a draft saved while TypeScript alone still offered the control) is not an answer
   * to the current one, so it reads as none and is never sent.
   */
  readonly chosenFunction = computed<ExecutionFunction | null>(() => {
    const answer = this.asksExecutionFunction() ? this.answer() : null;
    return answer && this.functionBlocks().includes(answer) ? null : answer;
  });

  private readonly stacksStarted = signal(false);
  private readonly stackChoice = signal<string | null>(null);

  /**
   * Capability model of the catalog, read only when the screen offers a web stack
   * ({@link openStacks}): every other screen pays nothing for it.
   */
  readonly stacks = this.http.resource<CompositionCapabilitiesWire>(() =>
    this.stacksStarted()
      ? {
          url: CAPABILITIES_ENDPOINT,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined,
  );

  /** Web stacks the platform offers for a backend; empty when it published none. */
  readonly stackOptions = computed<readonly WebStackOption[]>(() => {
    const names = new Map(this.options().map(option => [option.id, option.name]));
    return toWebStacks(this.stacks.hasValue() ? this.stacks.value() : undefined, names);
  });

  /** Whether the stack catalog is waiting, failed or answered, so the screen can say which. */
  readonly stacksState = computed<StackCatalogState>(() => {
    if (!this.stacksStarted()) return 'idle';
    if (this.stacks.error()) return 'error';
    return this.stacks.hasValue() && !this.stacks.isLoading() ? 'ready' : 'loading';
  });

  /**
   * Id of the stack the author chose, or null. A stack the platform no longer offers names nothing,
   * and neither does a stack whose technology is not picked: a Java stack never travels with a
   * JavaScript-only selection. A single-file challenge has no backend, so it carries no stack.
   */
  readonly chosenStackId = computed<string | null>(() => {
    // A VPCR review carries no web stack: the selector offers only its "no specific stack" card.
    if (this.challengeType() === ChallengeType.VirtualPeerCodeReview) return null;
    const chosen = this.stackChoice();
    if (chosen == null || this.singleTechnology()) return null;
    const stack = this.stackOptions().find(option => option.id === chosen);
    if (
      !stack ||
      stackUnsupportedForType(stack, this.challengeType()) ||
      !this.selection().includes(stack.technologyId)
    ) {
      return null;
    }
    return chosen;
  });

  /** The stack the selection carries, or null when none was chosen or it no longer applies. */
  private readonly chosenStack = computed<WebStackOption | null>(() => {
    const id = this.chosenStackId();
    return id == null ? null : (this.stackOptions().find(option => option.id === id) ?? null);
  });

  /**
   * Frontend kinds this deployment publishes for the language that stands alone. C# is a standalone
   * language, but a deployment that pins its frontends offers them like it does for Java; the
   * catalog says which, and the pick only takes those.
   */
  private readonly standaloneFrontends = computed<ReadonlySet<string>>(() => {
    const standalone = this.catalog
      .languages()
      .find(language => language.code === STANDALONE_LANGUAGE);
    return new Set(
      (standalone?.availableFrontendKinds ?? [])
        .filter(kind => kind !== 'none')
        .map(kind => kind.toUpperCase()),
    );
  });

  /** What the compatibility rules read: the catalog, the pick and the stack it carries. */
  private readonly compatibility = computed<CompatibilityInput>(() => ({
    options: this.options(),
    selection: this.selection(),
    chosenStack: this.chosenStack(),
    stacks: this.stackOptions(),
    standaloneFrontends: this.standaloneFrontends(),
    challengeType: this.challengeType() ?? null,
  }));

  /**
   * Why each web stack cannot be picked with the current selection, or null when it can. The pick
   * made first wins: the cards that contradict it stay visible, disabled, with their reason.
   */
  readonly stackBlocks = computed<Readonly<Record<string, StackBlockCode | null>>>(() => {
    const input = this.compatibility();
    return Object.fromEntries(
      this.stackOptions().map(stack => [stack.id, stackBlockCode(stack, input)]),
    );
  });

  /**
   * The web stacks a screen draws: those of a technology the chosen modality offers, minus the ones whose
   * technology is not ticked once something is (an ASP.NET stack next to Java). The stack already chosen stays so
   * it can be changed. A stack the platform marks unavailable stays too, with its reason, as long as its technology
   * is offered. Reading what the platform published at all, with or without a pick, is {@link stackOptions}.
   */
  readonly offeredStacks = computed<readonly WebStackOption[]>(() => {
    // A VPCR challenge never takes a web stack; the selector still draws its "no specific stack" card alone.
    if (this.challengeType() === ChallengeType.VirtualPeerCodeReview) return [];
    const offered = new Set(this.offeredOptions().map(option => option.id));
    const blocks = this.stackBlocks();
    const chosen = this.chosenStackId();
    const ticked = this.selection();
    const type = this.challengeType();
    return this.stackOptions().filter(stack => {
      if (stackUnsupportedForType(stack, type)) return false;
      if (stack.id === chosen) return true;
      // Once something is ticked, a stack of another technology is not drawn, whatever blocks it.
      if (ticked.length > 0 && !ticked.includes(stack.technologyId)) return false;
      return offered.has(stack.technologyId) && blocks[stack.id] !== 'TECHNOLOGY_REQUIRED';
    });
  });

  /**
   * Whether the screen draws the stack selector: whenever a stack can be offered, or a VPCR
   * challenge, whose selector shows only the "no specific stack" card so the concept stays visible.
   */
  readonly stackSelectorVisible = computed(
    () =>
      this.offeredStacks().length > 0 ||
      this.challengeType() === ChallengeType.VirtualPeerCodeReview,
  );

  /**
   * Why each technology cannot be added to the current selection, or null when it can. The pick
   * made first wins: a row that contradicts it stays, disabled, with its reason.
   *
   * A type that takes a single language never blocks one language with another: ticking one
   * replaces the pick, so two technologies never meet and the rules that keep them apart (C#
   * standing alone, SQL chosen alone) have nothing to protect.
   */
  readonly technologyBlocks = computed<Readonly<Record<string, TechnologyBlockCode | null>>>(() => {
    const single = this.singleTechnology();
    const input = this.compatibility();
    return Object.fromEntries(
      this.options().map(option => [option.id, single ? null : technologyBlockCode(option, input)]),
    );
  });

  /**
   * Whether the challenge type takes one standalone language only: a bug hunting or code
   * completion challenge shows the student one file, so it has no frontend and no persistence.
   */
  readonly singleTechnology = computed(() => isInlineType(this.challengeType()));

  /**
   * Whether the type is written in one standalone base language: bug hunting and code completion
   * (one file graded against an answer key) and VPCR (a review of a plain base-language project,
   * whose challenge carries a single language and whose files must share its extension). Unlike
   * {@link singleTechnology}, a VPCR keeps its stack selector drawn, so only the pick logic uses
   * this one.
   */
  private readonly oneLanguageOnly = computed(
    () => this.singleTechnology() || this.challengeType() === ChallengeType.VirtualPeerCodeReview,
  );

  /**
   * The functions the picked standalone language cannot take, because the half of the composition
   * it would fill is already taken by another technology. The control disables them, and
   * {@link chooseFunction} refuses them, so no path can set a function the composition cannot hold.
   */
  readonly functionBlocks = computed<readonly ExecutionFunction[]>(() => {
    if (this.singleTechnology()) return [];
    const dual = this.options().find(
      option => option.kind === 'dual' && this.picked().has(option.id),
    );
    if (!dual) return [];
    return blockedFunctions(this.selection(), this.options(), dual.id);
  });

  /**
   * Whether the execution function answers the current pick. The resolver only accepts it for a
   * challenge written in JavaScript alone: next to another technology, or for any other language
   * (TypeScript is also published as `dual`), it is refused, not ignored, so it is never sent.
   */
  private readonly asksExecutionFunction = computed(() => {
    if (this.singleTechnology()) return false;
    const selection = this.selection();
    if (selection.length !== 1) return false;
    const only = this.options().find(option => option.id === selection[0]);
    return only?.kind === 'dual' && only.language === ProgrammingLanguage.JavaScript;
  });

  private readonly droppedIds = signal<readonly string[]>([]);
  /** Technologies taken out of the pick when the type became one that takes a single language. */
  readonly dropped = this.droppedIds.asReadonly();

  /** Display names of {@link dropped}, joined for the notice; empty when nothing was taken out. */
  readonly droppedNames = computed(() =>
    this.dropped()
      .map(id => this.options().find(option => option.id === id)?.name ?? id)
      .join(', '),
  );

  /** Frameworks and persistence a single-language type blocks; each screen shows them as just "not available". */
  readonly notStandaloneIds = computed(() =>
    this.options()
      .filter(option => this.notStandaloneForType(option))
      .map(option => option.id),
  );

  constructor() {
    // Moving to a single-language type keeps the first standalone language of the pick; leaving it
    // drops the notice of what was removed, which only speaks of that type.
    effect(() => {
      if (!this.oneLanguageOnly()) {
        this.droppedIds.set([]);
        return;
      }
      untracked(() => {
        const current = this.selection();
        const kept = current.find(id => {
          const option = this.options().find(entry => entry.id === id);
          return option != null && isStandaloneLanguage(option);
        });
        const next = kept ? [kept] : [];
        if (next.length === current.length) return;
        this.droppedIds.set(current.filter(id => id !== kept));
        this.picked.set(new Set(next));
        this.answer.set(null);
      });
    });

    // A stack survives only while the pick carries what it names: its technology and, when it
    // carries the in-process database, that database. Removing either forgets it instead of hiding
    // it, so bringing the same pick back later never sends a stack the author did not pick again.
    effect(() => {
      const chosen = this.stackChoice();
      if (chosen == null) return;
      const stack = this.stackOptions().find(option => option.id === chosen);
      if (!stack || stackUnsupportedForType(stack, this.challengeType())) {
        untracked(() => this.stackChoice.set(null));
        return;
      }
      const implied = stackImpliedIds(stack, this.options());
      const survives = implied.length > 0 && implied.every(id => this.selection().includes(id));
      if (survives) return;
      untracked(() => this.stackChoice.set(null));
    });
  }

  /**
   * What the resolver is asked about: the pick without the database a chosen stack carries. The
   * stack names that database, so the resolver judges the stack's technologies and the screen
   * still shows the database as part of the pick. A database picked with no such stack stays.
   */
  private readonly requested = computed<readonly string[]>(() => {
    const carried = stackPersistenceId(this.chosenStack(), this.options());
    return this.selection().filter(id => id !== carried);
  });

  private readonly request = computed<SelectionRequest | undefined>(
    () => {
      const technologies = this.requested();
      if (technologies.length === 0) return undefined;
      const answer = this.chosenFunction();
      const challengeType = this.challengeType();
      return {
        technologies,
        ...(challengeType ? { challengeType } : {}),
        ...(answer ? { executionFunction: answer } : {}),
      };
    },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );

  private readonly resolution = rxResource({
    params: () => this.request(),
    stream: ({ params }) =>
      this.http
        .post<unknown>(COMPOSITION_ENDPOINT, params, {
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        })
        .pipe(map(value => ({ request: params, result: parseSelectionResolution(value) }))),
  });

  /**
   * Asks the resolver once more for the pick on screen, now with the chosen stack, so creation
   * does not start for a combination the backend would refuse. A failed request is a refusal:
   * nothing is created on an answer that was not obtained.
   * @returns whether the backend resolved exactly the pick, with no question left
   */
  revalidate(): Observable<boolean> {
    const request = this.request();
    if (!request) return of(false);
    const stackId = this.chosenStackId();
    const requested = this.requested();
    return this.http
      .post<unknown>(
        COMPOSITION_ENDPOINT,
        { ...request, ...(stackId ? { stackId } : {}) },
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(
        map(value => {
          const answer = parseSelectionResolution(value);
          return (
            answer.status === 'RESOLVED' &&
            answer.questions.length === 0 &&
            answer.selection.join() === requested.join()
          );
        }),
        catchError(() => of(false)),
      );
  }

  /** The backend's answer for the current request; undefined while it is asked or has failed. */
  readonly result = computed<SelectionResolution | undefined>(() => {
    const answer = this.resolution.hasValue() ? this.resolution.value() : undefined;
    return answer && JSON.stringify(answer.request) === JSON.stringify(this.request())
      ? answer.result
      : undefined;
  });

  readonly state = computed<SelectionState>(() => {
    if (!this.request()) return 'idle';
    if (this.resolution.error()) return 'error';
    return this.result() && !this.resolution.isLoading() ? 'answered' : 'loading';
  });

  /** Whether creation may proceed: the backend resolved exactly the selection on screen. */
  readonly resolved = computed(() => {
    const result = this.result();
    return (
      this.state() === 'answered' &&
      result?.status === 'RESOLVED' &&
      !!result.language &&
      result.compositionVersion != null &&
      result.questions.length === 0 &&
      this.catalog.ready() &&
      this.requested().length > 0 &&
      this.requested().every(id => {
        const option = this.options().find(entry => entry.id === id);
        return option != null && this.disabledReason(option) === null;
      }) &&
      result.selection.join() === this.requested().join()
    );
  });

  /**
   * Every clarification the backend asks, in its order: a standalone JavaScript pick asks its
   * function, a frontend or a persistence alone asks the technology that hosts it.
   */
  readonly questions = computed<readonly SelectionQuestion[]>(() => this.result()?.questions ?? []);

  /**
   * The function picker stays while the backend asked for it or resolved with one. A type that
   * takes a single language is never run, so how its language would execute does not apply.
   */
  readonly asksFunction = computed(
    () =>
      !this.singleTechnology() &&
      (this.questions().some(question => question.id === EXECUTION_FUNCTION_QUESTION) ||
        (this.state() === 'answered' && this.result()?.executionFunction != null)),
  );

  /**
   * Why a technology cannot be ticked, or null when it can. The current challenge type never
   * disables it and ticking never moves the type: whether the pair is possible is the resolver's
   * answer, and the author decides which of the two to change. The one exception is a VPCR
   * challenge, which reviews a plain base-language project: everything that is not one of the
   * base languages is refused here so the card shows why, whatever the catalog published.
   */
  disabledReason(option: TechnologyOption): string | null {
    const catalogReason = unavailableReasonOf(option);
    if (catalogReason !== null) return catalogReason;
    if (
      this.challengeType() === ChallengeType.VirtualPeerCodeReview &&
      (option.language === null || !(VPCR_LANGUAGES as readonly string[]).includes(option.language))
    ) {
      return 'technologySelector.vpcrNotAllowed';
    }
    return null;
  }

  /** Whether the type takes a single language and this entry is not one (a framework, H2). */
  notStandaloneForType(option: TechnologyOption): boolean {
    return this.singleTechnology() && !isStandaloneLanguage(option);
  }

  /**
   * Ticks or unticks one technology; the answer to a function question never outlives its pick.
   * It never writes the challenge type: ticking a technology the current type does not accept (SQL
   * under algorithms) leaves the type as the author chose it, and the resolver says the pair does
   * not work. Under a type that takes a single language, ticking one replaces the pick; SQL there is
   * the language of the file, not a SQL query challenge.
   */
  toggle(id: string, checked: boolean): void {
    const next = new Set(this.picked());
    const option = this.options().find(entry => entry.id === id);
    const sql = this.options().find(entry => entry.kind === 'neutral');
    const h2 = this.options().find(entry => entry.kind === 'persistence');
    const hasJava = this.options().some(entry => entry.language === 'JAVA' && next.has(entry.id));
    // A SQL-alone exercise takes no other technology, except under a type that takes a single
    // language: there SQL is just the language of the file, and the next tick replaces it.
    if (checked && sql && next.has(sql.id) && id !== sql.id && !this.oneLanguageOnly()) return;
    if (checked && option?.kind === 'neutral' && !this.oneLanguageOnly() && next.size > 0) {
      if (!hasJava || !h2 || this.disabledReason(h2) !== null) return;
      id = h2.id;
    }
    if (checked && option?.kind === 'persistence' && !hasJava) return;
    // The database row and the chosen stack are bound: ticking the database moves a stack without
    // it to its twin with it, and is refused when there is none the type admits (refactoring refuses
    // Spring Boot with JPA/H2), which is also why the row is shown disabled then.
    const chosen = this.chosenStack();
    if (checked && id === h2?.id && chosen && stackPersistenceId(chosen, this.options()) == null) {
      const twin = databaseTwin(chosen, true, this.stackOptions(), this.challengeType());
      if (!twin) return;
      this.stackChoice.set(twin.id);
    }
    this.h2RemovedWithJava.set(false);
    this.typeMoved.set(null);
    if (checked) {
      next.add(id);
      if (this.oneLanguageOnly()) {
        next.clear();
        next.add(id);
      }
    } else {
      next.delete(id);
      // The SQL row also stands for the H2 persistence of a Java project: unticking it drops both.
      // The modality is never touched: it belongs to the author, whatever is ticked or unticked.
      if (sql?.id === id && h2) next.delete(h2.id);
      if (option?.language === 'JAVA' && h2 && next.delete(h2.id)) {
        this.h2RemovedWithJava.set(true);
      }
      // Unticking the database (or the SQL row that stands for it) moves a stack that carries it to
      // its twin without it, or clears the stack when the platform offers none.
      if (h2 && !next.has(h2.id) && chosen && stackPersistenceId(chosen, this.options()) != null) {
        const twin = databaseTwin(chosen, false, this.stackOptions(), this.challengeType());
        this.stackChoice.set(twin?.id ?? null);
      }
    }
    this.droppedIds.set([]);
    this.picked.set(next);
    this.answer.set(null);
  }

  /**
   * Answers a question whose options are catalog technologies (the backend that hosts a frontend
   * or a persistence) by ticking the one the author chose; the backend judges the new pick again.
   */
  answerWithTechnology(id: string): void {
    this.toggle(id, true);
  }

  /** Answers the function question of a standalone JavaScript pick. */
  chooseFunction(value: ExecutionFunction): void {
    // A single-language type is never run, so it takes no function. Otherwise, the half it would
    // fill is already taken: the control is disabled, and the store refuses it too so no other path
    // can set a function the composition cannot hold.
    if (this.singleTechnology() || this.functionBlocks().includes(value)) return;
    this.answer.set(value);
  }

  /** Replaces the pick, for a challenge that was already saved with technologies. */
  replace(ids: readonly string[]): void {
    this.picked.set(new Set(ids));
    this.h2RemovedWithJava.set(false);
    this.typeMoved.set(null);
    this.droppedIds.set([]);
    this.answer.set(null);
  }

  /** Asks again after a failed request. */
  retry(): void {
    this.resolution.reload();
  }

  /**
   * Starts reading the web stacks the platform offers. Only a screen that shows the stack selector
   * calls it, so an authoring screen that never creates a challenge pays nothing.
   *
   * The caller is usually an `effect` that tracks what its screen offers, so the failure is read
   * untracked: a failed read is not a reason for that effect to run again, and asking again from
   * inside it would reload, fail and loop.
   */
  openStacks(): void {
    this.stacksStarted.set(true);
    untracked(() => {
      if (this.stacks.error()) this.stacks.reload();
    });
  }

  /** Asks for the stack catalog again after a failed read. */
  retryStacks(): void {
    this.stacks.reload();
  }

  /**
   * Remembers the web stack chosen for the backend, or forgets it with null. A stack names the
   * technology and the persistence it runs, so choosing one is a single decision: its technology is
   * ticked, and the database row follows the stack both ways: ticked for a stack that carries the
   * in-process database, unticked for one that does not.
   * @param id stack id as the platform publishes it, null for none
   */
  chooseStack(id: string | null): void {
    if (id != null) {
      const offered = this.stackOptions().find(option => option.id === id);
      if (offered && stackUnsupportedForType(offered, this.challengeType())) return;
    }
    this.stackChoice.set(id);
    if (id == null) return;
    const stack = this.stackOptions().find(option => option.id === id);
    if (!stack) return;
    for (const impliedId of stackImpliedIds(stack, this.options())) {
      if (!this.selection().includes(impliedId)) this.toggle(impliedId, true);
    }
    const h2 = this.options().find(entry => entry.kind === 'persistence');
    if (
      h2 &&
      stackPersistenceId(stack, this.options()) == null &&
      this.selection().includes(h2.id)
    ) {
      this.toggle(h2.id, false);
    }
  }
}
