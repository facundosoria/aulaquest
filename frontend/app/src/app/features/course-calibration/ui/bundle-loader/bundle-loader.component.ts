import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { Params, Router } from '@angular/router';
import { finalize, map, Observable } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericIcon,
  GenericImportButton,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  criteriaOfBundle,
  explainBundleIssue,
  summarizeBundle,
} from '../../data-access/bundle-issue-explain';
import { describeBundleErrors } from '../../data-access/bundle-errors';
import { describeIssuePlace } from '../../data-access/bundle-issue-place';
import { CALIBRATION_SCOPE, PlatformFlow } from '../../data-access/authoring-scope';
import { failureAnswer } from '../../data-access/calibration.models';
import {
  BundleTarget,
  CourseCalibrationBundleService,
} from '../../data-access/calibration-bundle-api';
import {
  BundleIssue,
  bundleIssuesOf,
  BundleValidation,
} from '../../data-access/calibration-bundle.models';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { toChallengeRows } from '../../data-access/course-challenges.models';
import { IdempotencyKeys } from '../../data-access/course-calibration-api';
import { GlossaryHintComponent } from '../glossary-hint/glossary-hint.component';

/** The choice of "the whole course"; a challenge is chosen by its id, which is a UUID. */
const WHOLE_COURSE = 'course';

/** The error the server gives when the file is for another target than the one chosen. */
const TARGET_MISMATCH = 'BUNDLE_TARGET_MISMATCH';

/** One error or warning of the file in the teacher's words, with how to fix it. */
interface IssueRow {
  title: string;
  fix: string;
}

/** The errors or warnings that are in the same place (a case, a criterion), with the technical lines. */
interface IssueGroup {
  id: string;
  label: string;
  items: IssueRow[];
  /** `path: message` of each, for the agent; folded away from the teacher. */
  technical: { path: string; message: string }[];
}

/** What went wrong with a request, to say it in words next to the button that retries it. */
type Problem =
  | 'read'
  | 'notJson'
  | 'zip'
  | 'check'
  | 'create'
  | 'conflict'
  | 'forbidden'
  | 'unavailable'
  | 'platform'
  | null;

/** A header name (`Idempotency-Key`): the platform's own, never a place in the teacher's file. */
const HEADER_NAME = /^[A-Z][A-Za-z]*(-[A-Za-z]+)+$/;

/** Words that only a person would write; a header, a code or a path is not one. */
const TECHNICAL_WORDS =
  /[A-Z][A-Za-z]*-[A-Za-z-]+|\b[A-Z][A-Z0-9]*_[A-Z0-9_]+\b|\/|\bheader\b|\bnull\b/;

/**
 * Hub of the course calibration: the teacher downloads the package for their AI agent, loads the
 * file the agent built, sees what is wrong with it in plain words (nothing is saved while it is
 * checked) and, when it is valid, creates the draft and goes to review it. A failed request is told
 * here, in a banner, once; creating a draft twice is never possible (one key per attempt).
 */
/** Whether an issue is the gap of levels of a criterion, which the teacher reads in words. */
function isCoverageIssue(issue: BundleIssue): boolean {
  return (
    (issue.code === 'LEVELS_MISSING' || issue.code === 'LEVELS_INCOMPLETE') &&
    issue.params?.missing !== undefined
  );
}

@Component({
  selector: 'app-bundle-loader',
  imports: [
    GlossaryHintComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericIcon,
    GenericImportButton,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './bundle-loader.component.html',
  styleUrl: './bundle-loader.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BundleLoaderComponent {
  private readonly api = inject(CourseCalibrationBundleService);
  private readonly exporter = inject(ExportService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  /** One key per attempt to create: a retry after a lost answer replays the same draft. */
  private readonly keys = new IdempotencyKeys();
  /** The platform's calls, provided by the admin routes next to the calibration scope. */
  private readonly flow: PlatformFlow | null =
    inject(CALIBRATION_SCOPE, { optional: true })?.flow ?? null;

  /** Whose bundle it is: a course's draft, or the platform's template and golden set. */
  readonly scope = input<'course' | 'platform'>('course');
  /** The course, for the course scope. */
  readonly courseId = input<string>('');
  /** Whoever cannot write cannot create drafts: the loader is then only informative. */
  readonly canWrite = input(true);
  /** The name of the course, which goes into the package so the agent does not ask for it. */
  readonly courseName = input<string>('');
  /** The challenge the teacher came from, already chosen; without it the whole course is. */
  readonly challengeId = input<string | undefined>(undefined);

  private readonly challenges = inject(CourseChallengesCalibrationService);
  private readonly challengeList = this.challenges.challengesResource(() =>
    this.scope() === 'course' && this.courseId() ? this.courseId() : undefined,
  );
  private readonly challengeTitles = this.challenges.titlesResource(() =>
    this.scope() === 'course' && this.courseId() ? this.courseId() : undefined,
  );
  /** What the teacher chose to calibrate: the whole course, or the id of one challenge. */
  readonly choice = linkedSignal(() => {
    const id = this.challengeId();
    return id === undefined || id === '' ? WHOLE_COURSE : id;
  });
  /** The challenges of the course by name, to choose one and to name them in a message. */
  private readonly challengeNames = computed(
    () =>
      new Map(
        toChallengeRows(
          this.challengeList.value()?.challenges ?? [],
          this.challengeTitles.value() ?? new Map(),
        ).map(row => [row.challengeId, row.name]),
      ),
  );
  /** Only a course chooses what to calibrate: the platform has a single target. */
  readonly choosesTarget = computed(() => this.scope() === 'course');
  readonly targetOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const names = this.challengeNames();
    const chosen = this.choice();
    // A challenge that came in the route is offered even while the list is still loading.
    const ids =
      chosen === WHOLE_COURSE || names.has(chosen) ? [...names.keys()] : [chosen, ...names.keys()];
    return [
      { value: WHOLE_COURSE, label: this.i18n.t('calibrationFlow.bundle.target.course') },
      ...ids.map(id => ({ value: id, label: this.nameOfChallenge(id) })),
    ];
  });
  /** "Calibrando: …", in the teacher's words, shown from the choice to the end of the flow. */
  readonly targetSummary = computed(() => {
    this.i18n.lang();
    const chosen = this.choice();
    return chosen === WHOLE_COURSE
      ? this.i18n.t('calibrationFlow.bundle.target.currentCourse')
      : this.i18n.t('calibrationFlow.bundle.target.currentChallenge', {
          name: this.nameOfChallenge(chosen),
        });
  });
  /** What the server is told: nothing for the platform, "course" or the challenge for a course. */
  private readonly target = computed<BundleTarget | undefined>(() => {
    if (!this.choosesTarget()) return undefined;
    const chosen = this.choice();
    return chosen === WHOLE_COURSE ? 'COURSE' : { challengeId: chosen };
  });

  readonly fileName = signal('');
  readonly downloading = signal(false);
  readonly downloadFailed = signal(false);
  /** The package was downloaded in this visit: the next step is asking the agent for the file. */
  readonly downloaded = signal(false);
  /** A file is being dragged over the drop zone. */
  readonly dragging = signal(false);
  private readonly picker = viewChild(GenericImportButton);
  readonly checking = signal(false);
  readonly creating = signal(false);
  readonly problem = signal<Problem>(null);
  /** What the platform said in the teacher's words, when it did and nothing technical is in it. */
  readonly problemText = signal('');
  /** The request number to give to support when the platform failed. */
  readonly requestId = signal('');
  /** What "Retry" repeats: the check or the creation that failed. */
  private retrying: 'check' | 'create' = 'check';
  /** The file as the agent wrote it: sent untouched to create. */
  private readonly bundleText = signal('');
  private readonly bundle = signal<unknown>(null);
  readonly errors = signal<BundleIssue[]>([]);
  readonly warnings = signal<BundleIssue[]>([]);
  /** The file passed the check and can become a draft. */
  readonly valid = signal(false);

  readonly errorGroups = computed(() => this.groups(this.errors()));
  readonly warningGroups = computed(() => this.groups(this.warnings()));
  readonly hasFile = computed(() => this.fileName() !== '');
  /** What a valid file creates, read from the file. */
  readonly summary = computed(() => summarizeBundle(this.bundle()));
  /** The step of the guide the teacher is on (1 to 4). */
  readonly step = computed(() => {
    if (this.valid()) return 4;
    if (this.hasFile()) return 3;
    return this.downloaded() ? 2 : 1;
  });
  readonly steps = [1, 2, 3, 4] as const;

  /** The glossary concept a step explains, when it has one: loading the file and calibrating. */
  protected stepTerm(step: number): string | null {
    return step === 3 ? 'cargar' : step === 4 ? 'calibrar' : null;
  }
  /** The names of the criteria of a valid file, to say what is created; empty when it names none. */
  readonly criteriaNames = computed(() =>
    this.summary()
      .criteria.filter(name => name !== '')
      .join(', '),
  );

  /**
   * @param value what the teacher picked: the whole course or a challenge. A file checked against
   *   the other target says nothing about this one, so it is forgotten with the package.
   */
  pickTarget(value: string | null): void {
    if (!value || value === this.choice() || this.checking() || this.creating()) return;
    this.choice.set(value);
    this.reset();
    this.downloaded.set(false);
    this.downloadFailed.set(false);
  }

  /** Downloads the zip the teacher gives to their AI agent. */
  download(): void {
    if (this.downloading()) return;
    this.downloading.set(true);
    this.downloadFailed.set(false);
    this.download$()
      .pipe(
        finalize(() => this.downloading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: blob => {
          this.exporter.saveBlob(blob, 'calibration-package.zip');
          this.downloaded.set(true);
        },
        error: () => this.downloadFailed.set(true),
      });
  }

  /** @param files what the picker gave: the first file is read and checked at once */
  pick(files: File[]): void {
    const file = files[0];
    if (!file) return;
    this.reset();
    this.fileName.set(file.name);
    if (/\.zip$/i.test(file.name) || file.type.includes('zip')) {
      this.problem.set('zip');
      return;
    }
    file
      .text()
      .then(text => this.load(text))
      .catch(() => this.problem.set('read'));
  }

  /** @param event the drag over the zone: allows dropping the file */
  dragOver(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(this.canWrite());
  }

  /** @param event the file dropped on the zone: it is read like a picked one */
  drop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    if (!this.canWrite() || this.checking() || this.creating()) return;
    this.pick([...(event.dataTransfer?.files ?? [])]);
  }

  /** Forgets the file and goes back to the empty zone; nothing was saved. */
  clear(): void {
    this.reset();
  }

  /** Opens the file picker again, from the message that asks for another file. */
  chooseAgain(): void {
    this.picker()?.openPicker();
  }

  /** Copies a request for the agent when the file could not even be read. */
  copyRegenerate(): void {
    this.copy(this.i18n.t('calibrationFlow.bundle.clipboardRegenerate'), 'copiedRequest');
  }

  /** Repeats what failed: the creation of the draft or the check of the file. */
  retry(): void {
    if (this.retrying === 'create' && this.valid()) this.create();
    else this.recheck();
  }

  /** @param event the paste on the zone: a pasted file or JSON text is checked like a picked one */
  paste(event: ClipboardEvent): void {
    if (!this.canWrite() || this.checking() || this.creating()) return;
    const data = event.clipboardData;
    const files = [...(data?.files ?? [])];
    const text = data?.getData('text/plain') ?? '';
    if (files.length === 0 && text.trim() === '') return;
    event.preventDefault();
    this.pick(
      files.length > 0
        ? files
        : [
            new File([text], this.i18n.t('calibrationFlow.bundle.pastedName'), {
              type: 'application/json',
            }),
          ],
    );
  }

  /** Checks the file again, for when the check could not be done. */
  recheck(): void {
    if (this.bundleText()) this.check();
  }

  /** Copies the errors as a message the teacher can paste into their agent. */
  copyErrors(): void {
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    const lines = this.groups(this.errors()).flatMap(group =>
      group.items.map(
        (item, index) =>
          `- ${group.label}: ${item.title}\n  ${item.fix}\n  ${t('calibrationFlow.bundle.technicalDetail')}: ${group.technical[index]?.path} · ${group.technical[index]?.message}`,
      ),
    );
    const text = [
      t('calibrationFlow.bundle.clipboardHeader'),
      ...lines,
      t('calibrationFlow.bundle.clipboardFooter'),
    ].join('\n');
    this.copy(text, 'copied');
  }

  private copy(text: string, done: 'copied' | 'copiedRequest'): void {
    navigator.clipboard.writeText(text).then(
      () => this.toast.success(this.i18n.t(`calibrationFlow.bundle.${done}`)),
      () => this.toast.warning(this.i18n.t('calibrationFlow.bundle.copyFailed')),
    );
  }

  /** Creates the draft and opens its review; pressing it again meanwhile does nothing. */
  create(): void {
    if (!this.valid() || this.creating() || !this.canWrite()) return;
    this.creating.set(true);
    this.clearProblem();
    this.retrying = 'create';
    this.keys
      .send(this.bundleText(), key => this.load$(key))
      .pipe(
        finalize(() => this.creating.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: created =>
          void (created.query
            ? this.router.navigate(created.commands, { queryParams: created.query })
            : this.router.navigate(created.commands)),
        error: (failure: unknown) => this.createFailed(failure),
      });
  }

  /** @returns the call that downloads the package of the scope */
  private download$(): Observable<Blob> {
    return this.flow && this.scope() === 'platform'
      ? this.flow.downloadPackage()
      : this.api.downloadPackage(this.courseId(), this.chosenChallengeId(), {
          courseName: this.courseName(),
          challengeTitle: this.chosenChallengeTitle(),
        });
  }

  /** @returns the challenge the teacher chose, or undefined for the whole course */
  private chosenChallengeId(): string | undefined {
    const chosen = this.choice();
    return chosen === WHOLE_COURSE ? undefined : chosen;
  }

  /** @returns the real title of the chosen challenge, or undefined when it has none */
  private chosenChallengeTitle(): string | undefined {
    const chosen = this.choice();
    return chosen === WHOLE_COURSE ? undefined : this.challengeNames().get(chosen);
  }

  /** @returns the name of a challenge of the course, or the words for one nobody named */
  private nameOfChallenge(id: string): string {
    const name = this.challengeNames().get(id);
    return name === undefined || name === ''
      ? this.i18n.t('calibrationFlow.challenges.unnamed')
      : name;
  }

  /** @returns the check of the scope */
  private validate$(): Observable<BundleValidation> {
    return this.flow && this.scope() === 'platform'
      ? this.flow.validateBundle(this.bundle())
      : this.api.validate(this.courseId(), this.bundle(), this.target());
  }

  /** @returns the creation of the scope, with the route of the review it opens */
  private load$(key: string): Observable<{ commands: string[]; query: Params | undefined }> {
    const flow = this.flow;
    if (flow && this.scope() === 'platform') {
      return flow.createBundle(this.bundle(), key).pipe(
        map(created => {
          const link = flow.reviewLink(created.rubric_template_id, created.golden_set_id);
          return {
            commands: link.commands,
            query: link.queryParams,
          };
        }),
      );
    }
    const courseId = this.courseId();
    return this.api.create(courseId, this.bundle(), key, this.target()).pipe(
      map(created => ({
        commands: [
          '/courses',
          courseId,
          'ai-consumption',
          'calibration',
          'review',
          created.draft_id,
        ],
        query: undefined,
      })),
    );
  }

  private load(text: string): void {
    try {
      this.bundle.set(JSON.parse(text));
    } catch {
      this.problem.set('notJson');
      return;
    }
    this.bundleText.set(text);
    this.check();
  }

  private check(): void {
    this.checking.set(true);
    this.clearProblem();
    this.retrying = 'check';
    this.validate$()
      .pipe(
        finalize(() => this.checking.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => {
          this.errors.set(result.errors ?? []);
          this.warnings.set(result.warnings ?? []);
          this.valid.set(result.valid && (result.errors ?? []).length === 0);
        },
        error: (failure: unknown) => this.failed(failure, 'check'),
      });
  }

  private clearProblem(): void {
    this.problem.set(null);
    this.problemText.set('');
    this.requestId.set('');
  }

  private createFailed(failure: unknown): void {
    this.failed(failure, 'create');
  }

  /**
   * Says why the check or the creation failed, never silently: the file's own errors when the
   * server found some, the platform's words when they are plain, a retry when it is unreachable,
   * and the request number for support when the failure is the platform's.
   */
  private failed(failure: unknown, step: 'check' | 'create'): void {
    const status = failureAnswer(failure)?.status ?? 0;
    const issues = bundleIssuesOf(failure).filter(issue => !HEADER_NAME.test(issue.path));
    if (status === 422 && issues.length > 0 && issues.length === bundleIssuesOf(failure).length) {
      // The server found what the check did not: the file is not valid after all.
      this.errors.set(issues);
      this.valid.set(false);
      return;
    }
    this.requestId.set(requestIdOf(failure));
    if (status === 403) this.problem.set('forbidden');
    else if (status === 409 && step === 'create') this.problem.set('conflict');
    else if (status === 0 || status === 502 || status === 503 || status === 504)
      this.problem.set('unavailable');
    else {
      const text = plainDetailOf(failure);
      this.problemText.set(text);
      this.problem.set(text !== '' ? step : 'platform');
    }
  }

  private reset(): void {
    this.fileName.set('');
    this.bundleText.set('');
    this.bundle.set(null);
    this.errors.set([]);
    this.warnings.set([]);
    this.valid.set(false);
    this.clearProblem();
  }

  /** Groups the issues by the place they are in, in the order the file has them. */
  private groups(issues: readonly BundleIssue[]): IssueGroup[] {
    const t = (text: { key: string; params?: Record<string, string | number> }): string =>
      this.i18n.t(text.key, this.translatedParams(text.params));
    const criteria = criteriaOfBundle(this.bundle());
    const groups = new Map<string, IssueGroup>();
    for (const issue of issues) {
      if (issue.code === TARGET_MISMATCH) {
        this.addMismatch(groups, issue, t);
        continue;
      }
      const explained = explainBundleIssue(issue.path, criteria);
      const group = groups.get(explained.group.id) ?? {
        id: explained.group.id,
        label: t(explained.group.label),
        items: [],
        technical: [],
      };
      const coverage = isCoverageIssue(issue)
        ? describeBundleErrors({ ...issue, code: issue.code ?? '' }, criteria)
        : [];
      group.items.push(
        coverage.length > 0
          ? {
              title: coverage.map(problem => t(problem.what)).join(' · '),
              fix: t({ key: 'calibrationCopilot.coverage.fix' }),
            }
          : { title: t(explained.title), fix: t(explained.fix) },
      );
      group.technical.push({ path: this.technicalPlace(issue.path), message: issue.message });
      groups.set(explained.group.id, group);
    }
    return [...groups.values()];
  }

  /**
   * The file is for another target than the chosen one: says both by their names, not by their ids.
   */
  private addMismatch(
    groups: Map<string, IssueGroup>,
    issue: BundleIssue,
    t: (text: { key: string; params?: Record<string, string | number> }) => string,
  ): void {
    const fileChallenge = issue.params?.file_challenge_id ?? '';
    const chosen = this.choice();
    const forCourse = issue.params?.file_kind === 'COURSE' || !fileChallenge;
    const which = forCourse
      ? 'courseForChallenge'
      : chosen === WHOLE_COURSE
        ? 'challengeForCourse'
        : 'challengeForChallenge';
    const group = groups.get('target') ?? {
      id: 'target',
      label: t({ key: 'calibrationFlow.bundle.target.group' }),
      items: [],
      technical: [],
    };
    group.items.push({
      title: t({
        key: `calibrationFlow.bundle.target.mismatch.${which}`,
        params: {
          file: fileChallenge ? this.nameOfChallenge(fileChallenge) : '',
          chosen: chosen === WHOLE_COURSE ? '' : this.nameOfChallenge(chosen),
        },
      }),
      fix: t({ key: 'calibrationFlow.bundle.target.mismatch.fix' }),
    });
    group.technical.push({ path: this.technicalPlace(issue.path), message: issue.message });
    groups.set('target', group);
  }

  /** A param that is a key of the dictionaries (a level) is translated; the rest stay as they are. */
  private translatedParams(
    params: Record<string, string | number> | undefined,
  ): Record<string, string | number> | undefined {
    if (!params) return params;
    return Object.fromEntries(
      Object.entries(params).map(([name, value]) => [
        name,
        typeof value === 'string' && value.startsWith('calibrationFlow.')
          ? this.i18n.t(value)
          : value,
      ]),
    );
  }

  private technicalPlace(path: string): string {
    const label = (name: string): string => this.i18n.t(`calibrationFlow.bundle.place.${name}`);
    return `${describeIssuePlace(path, label)} (${path || '/'})`;
  }
}

/** @returns the request number the platform gave to the failure, or '' */
function requestIdOf(failure: unknown): string {
  const body = failureAnswer(failure)?.body;
  const id = body?.['requestId'] ?? body?.['request_id'];
  if (typeof id === 'string') return id;
  const header = failure instanceof HttpErrorResponse ? failure.headers?.get('X-Request-Id') : null;
  return header ?? '';
}

/** @returns the platform's own words for the failure when a person can read them, else '' */
function plainDetailOf(failure: unknown): string {
  if (failure instanceof ApiError) {
    return failure.hidesServerDetail || TECHNICAL_WORDS.test(failure.message)
      ? ''
      : failure.message;
  }
  return '';
}
