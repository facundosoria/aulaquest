import { HttpContext } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { catchError, of } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { HttpGenericService } from '../../../../../../core/http';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import {
  AttemptSimilarity,
  MatchedFragment,
  SimilarityLevel,
  SimilarityPair,
  evidenceSimilarityEndpoint,
  similarityPercent,
} from '../../data-access/evidence-integrity';
import { sharedRun, similarityTokens } from '../../data-access/evidence-similarity-structure';
import { EvidenceStudentService } from '../../data-access/evidence-student.service';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';

/** Translation key suffix of a comparison job that has not produced a result. */
const STATUS_KEYS: Readonly<Record<string, string>> = {
  NOT_REGISTERED: 'notRegistered',
  PENDING: 'pending',
  CLAIMED: 'pending',
  SKIPPED: 'skipped',
  FAILED: 'failed',
};

/** The levels from the lowest to the highest, to pick the highest of a student's pairs. */
const LEVEL_ORDER: readonly SimilarityLevel[] = ['NONE', 'LOW', 'MEDIUM', 'HIGH'];

/** Badge tone of each level. */
const LEVEL_TONES: Readonly<Record<SimilarityLevel, 'danger' | 'gold' | 'neutral'>> = {
  NONE: 'neutral',
  LOW: 'neutral',
  MEDIUM: 'gold',
  HIGH: 'danger',
};

/** The pairs of one other student: one card, with an entry per attempt of that student. */
interface SimilarityGroup {
  readonly key: string;
  readonly studentId: string | null;
  readonly pairs: readonly SimilarityPair[];
  /** The highest score of the pairs. */
  readonly score: number;
  /** The highest level of the pairs, when the backend sends it. */
  readonly level: SimilarityLevel | undefined;
}

/**
 * The submissions of the same course that look like this attempt, with the stretches they share side by
 * side. It is a comparison to read, never an alert: it says so, and it never shows anything of another
 * course (the backend only returns the course of the attempt).
 */
@Component({
  selector: 'app-evidence-similarity',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericEmptyState,
    GenericSkeleton,
    NgTemplateOutlet,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ng-template
      #side
      let-title="title"
      let-file="file"
      let-from="from"
      let-to="to"
      let-text="text"
    >
      <section class="side">
        <header class="side__head">
          <h5>{{ title }}</h5>
          <span class="side__where">{{ label(file, from, to) }}</span>
        </header>
        @if (text) {
          <ol class="side__code" [style.counter-reset]="'line ' + (from - 1)">
            @for (line of lines(text); track $index) {
              <li>
                <code>{{ line }}</code>
              </li>
            }
          </ol>
        } @else {
          <p class="side__empty">{{ 'evidencePanel.integrity.similarity.pair.noText' | t }}</p>
        }
      </section>
    </ng-template>
    <p class="similarity__notice" role="note">
      {{ 'evidencePanel.integrity.similarity.notice' | t }}
    </p>
    <generic-disclosure [title]="'evidencePanel.integrity.similarity.how.title' | t">
      <ul class="similarity__how">
        @for (key of howKeys; track key) {
          <li>{{ 'evidencePanel.integrity.similarity.how.' + key | t }}</li>
        }
      </ul>
    </generic-disclosure>
    @if (similarity.isLoading()) {
      <generic-skeleton variant="text" [lines]="3" />
    } @else if (similarity.error()) {
      <generic-empty-state
        [title]="'evidencePanel.integrity.loadError.title' | t"
        [description]="'evidencePanel.integrity.loadError.description' | t"
      >
        <generic-button action variant="secondary" (click)="similarity.reload()">
          {{ 'evidencePanel.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else if (data(); as result) {
      @if (statusKey(); as pending) {
        <generic-callout
          tone="info"
          [title]="'evidencePanel.integrity.similarity.status.' + pending + '.title' | t"
        >
          {{ 'evidencePanel.integrity.similarity.status.' + pending + '.description' | t }}
        </generic-callout>
      } @else if (result.pairs.length === 0) {
        <generic-empty-state
          [title]="'evidencePanel.integrity.similarity.empty.title' | t"
          [description]="'evidencePanel.integrity.similarity.empty.description' | t"
        />
      } @else {
        <ul class="similarity__list">
          @for (group of groups(); track group.key) {
            <li>
              <generic-card padding="md">
                <header class="similarity__head">
                  <h4>
                    {{ studentName(group.studentId) }}
                  </h4>
                  <generic-badge tone="neutral">
                    {{
                      'evidencePanel.integrity.similarity.pair.score'
                        | t: { percent: percent(group.score) }
                    }}
                  </generic-badge>
                  @if (group.level) {
                    <!-- The kit's badges have no warning tone: a medium level is gold, a high one danger. -->
                    <generic-badge [tone]="levelTone(group.level)">
                      {{ 'evidencePanel.integrity.similarity.pair.level.' + group.level | t }}
                    </generic-badge>
                  }
                </header>
                @for (pair of group.pairs; track pair.otherAttemptId) {
                  <section class="similarity__pair">
                    <p class="similarity__meta">
                      <strong>{{ otherAttemptName(pair) }}</strong>
                      ·
                      {{
                        'evidencePanel.integrity.similarity.pair.score'
                          | t: { percent: percent(pair.score) }
                      }}
                      · {{ pairDate(pair) }}
                    </p>
                    @if (pair.fragments.length > 0) {
                      <generic-disclosure [title]="fragmentsTitle(pair.fragments.length)">
                        <ul class="similarity__fragments">
                          @for (fragment of pair.fragments; track $index) {
                            <li class="similarity__fragment">
                              <ng-container
                                [ngTemplateOutlet]="side"
                                [ngTemplateOutletContext]="{
                                  title: thisSideName(),
                                  file: fragment.fileA,
                                  from: fragment.startLineA,
                                  to: fragment.endLineA,
                                  text: fragment.snippetA,
                                }"
                              />
                              <span class="similarity__link" aria-hidden="true">≈</span>
                              <ng-container
                                [ngTemplateOutlet]="side"
                                [ngTemplateOutletContext]="{
                                  title: otherSideName(group.studentId, pair),
                                  file: fragment.fileB,
                                  from: fragment.startLineB,
                                  to: fragment.endLineB,
                                  text: fragment.snippetB,
                                }"
                              />
                              <p class="similarity__match">
                                <span>
                                  {{ 'evidencePanel.integrity.similarity.pair.matched' | t }}
                                </span>
                                <code>{{ matched(fragment) }}</code>
                              </p>
                            </li>
                          }
                        </ul>
                      </generic-disclosure>
                    }
                  </section>
                }
              </generic-card>
            </li>
          }
        </ul>
      }
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
      container-type: inline-size;
    }
    .similarity__notice {
      margin: 0;
      color: var(--tpi-text-secondary);
    }
    .similarity__list,
    .similarity__fragments {
      display: grid;
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .similarity__head {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      align-items: center;
      justify-content: space-between;
    }
    .similarity__head h4 {
      margin: 0;
    }
    .similarity__pair {
      display: grid;
      gap: var(--space-2);
    }
    .similarity__meta {
      margin: var(--space-1) 0 var(--space-3);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    /* Every fragment takes the height of the tallest one, so the cards line up. */
    .similarity__fragments {
      grid-auto-rows: 1fr;
    }
    .similarity__how {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding-left: var(--space-4);
      color: var(--tpi-text-secondary);
    }
    .similarity__fragment {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
      gap: var(--space-3);
      align-items: stretch;
    }
    .similarity__link {
      align-self: center;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-h3);
    }
    .side {
      display: grid;
      grid-template-rows: auto 1fr;
      min-width: 0;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control);
      overflow: hidden;
    }
    .side__head {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1) var(--space-2);
      align-items: baseline;
      justify-content: space-between;
      padding: var(--space-2) var(--space-3);
      background: var(--bg-surface-alt);
    }
    .side__head h5 {
      margin: 0;
      font-size: var(--fs-small);
    }
    .side__where {
      font-family: var(--font-mono);
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
      overflow-wrap: anywhere;
    }
    /* The matched lines keep their own numbers, and every one carries the mark of the match. */
    .side__code {
      margin: 0;
      padding: 0;
      list-style: none;
      font-family: var(--font-mono);
      font-size: var(--fs-small);
      overflow-x: auto;
    }
    .side__code li {
      display: flex;
      gap: var(--space-3);
      padding: 0 var(--space-3);
      border-left: 3px solid var(--tpi-warning, var(--evidence-orange));
      background: var(--bg-surface-alt);
      white-space: pre;
    }
    .side__code li::before {
      content: counter(line);
      counter-increment: line;
      min-width: 3ch;
      text-align: right;
      color: var(--tpi-text-secondary);
    }
    .similarity__match {
      grid-column: 1 / -1;
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      align-items: baseline;
      margin: 0;
      padding: var(--space-2) var(--space-3);
      border-radius: var(--radius-control);
      background: var(--bg-surface-alt);
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }
    .similarity__match code {
      font-family: var(--font-mono);
      color: var(--tpi-text);
      overflow-wrap: anywhere;
    }
    .side__empty {
      margin: 0;
      padding: var(--space-3);
      color: var(--tpi-text-secondary);
    }
    @container (max-width: 40rem) {
      .similarity__fragment {
        grid-template-columns: minmax(0, 1fr);
      }
      .similarity__link {
        display: none;
      }
    }
  `,
})
export class EvidenceSimilarityComponent {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** The attempt whose similar submissions are read. */
  readonly attemptId = input.required<string>();

  /** The course of the attempt, to put the name of the other student instead of an id. */
  readonly cohortId = input<string | null>(null);

  /** The student who owns the attempt, to name this side of each fragment; absent when it is not known. */
  readonly ownerName = input<string | null>(null);

  /** The number of this attempt among the ones of its student; absent when it is not known. */
  readonly attemptNumber = input<number | null>(null);

  protected readonly howKeys = [
    'normalized',
    'structure',
    'starter',
    'common',
    'score',
    'limit',
  ] as const;
  private readonly students = inject(EvidenceStudentService);

  /** The students of the course by id; empty when the roster is not readable for this teacher. */
  private readonly roster = rxResource({
    params: () => this.cohortId() ?? undefined,
    stream: ({ params }) =>
      this.students.roster(params).pipe(catchError(() => of(new Map<string, string>()))),
  });

  readonly similarity = this.http.resource<AttemptSimilarity>(() => ({
    url: evidenceSimilarityEndpoint(this.attemptId()),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  }));

  readonly data = computed(() =>
    this.similarity.status() === 'error' ? undefined : this.similarity.value(),
  );

  /** Set while the comparison has no result to show; null once it is done. */
  readonly statusKey = computed(() => {
    const status = this.data()?.status;
    if (status === undefined || status === 'DONE') return null;
    return Object.hasOwn(STATUS_KEYS, status) ? STATUS_KEYS[status] : 'pending';
  });

  /** The pairs grouped by the other student, so two attempts of one student read as one card. */
  readonly groups = computed<readonly SimilarityGroup[]>(() => {
    const byStudent = new Map<string, SimilarityPair[]>();
    for (const pair of this.data()?.pairs ?? []) {
      const key = pair.otherStudentId ?? `attempt:${pair.otherAttemptId}`;
      byStudent.set(key, [...(byStudent.get(key) ?? []), pair]);
    }
    return [...byStudent.entries()].map(([key, items]) => {
      const pairs = [...items].sort(
        (left, right) =>
          (left.otherAttemptOrdinal ?? Number.MAX_SAFE_INTEGER) -
          (right.otherAttemptOrdinal ?? Number.MAX_SAFE_INTEGER),
      );
      const levels = pairs.flatMap(pair => (pair.level ? [pair.level] : []));
      return {
        key,
        studentId: pairs[0].otherStudentId,
        pairs,
        score: Math.max(...pairs.map(pair => pair.score)),
        level: levels.sort((a, b) => LEVEL_ORDER.indexOf(b) - LEVEL_ORDER.indexOf(a))[0],
      };
    });
  });

  /** The name of the other student, never an id: a generic label when the roster does not have it. */
  studentName(studentId: string | null): string {
    this.i18n.lang();
    const name = studentId ? this.roster.value()?.get(studentId) : undefined;
    return name ?? this.i18n.t('evidencePanel.integrity.similarity.pair.otherStudent');
  }

  /** Badge tone of a level: the kit has no warning tone, so a medium level is gold. */
  levelTone(level: SimilarityLevel): 'danger' | 'gold' | 'neutral' {
    return LEVEL_TONES[level];
  }

  /** "Intento 2" of the other student, or a plain "Intento" when the backend does not say which. */
  otherAttemptName(pair: SimilarityPair): string {
    this.i18n.lang();
    return pair.otherAttemptOrdinal == null
      ? this.i18n.t('evidencePanel.integrity.similarity.pair.attemptUnnumbered')
      : this.i18n.t('evidencePanel.integrity.similarity.pair.attempt', {
          number: pair.otherAttemptOrdinal,
        });
  }

  /** When the other attempt was submitted, or when the comparison was calculated if that is not known. */
  pairDate(pair: SimilarityPair): string {
    this.i18n.lang();
    return pair.otherSubmittedAt
      ? this.i18n.t('evidencePanel.integrity.similarity.pair.submitted', {
          date: this.timestamp(pair.otherSubmittedAt),
        })
      : this.i18n.t('evidencePanel.integrity.similarity.pair.computed', {
          date: this.timestamp(pair.computedAt),
        });
  }

  /** Title of the disclosure of the fragments, in the singular for one. */
  fragmentsTitle(count: number): string {
    this.i18n.lang();
    return this.i18n.t(
      count === 1
        ? 'evidencePanel.integrity.similarity.pair.fragmentsOne'
        : 'evidencePanel.integrity.similarity.pair.fragments',
      { count },
    );
  }

  /** The student and the attempt of the side that is being read. */
  thisSideName(): string {
    return this.sideName(
      this.ownerName(),
      this.attemptNumber(),
      'evidencePanel.integrity.similarity.pair.thisAttempt',
    );
  }

  /** The student and the attempt of the other side of a fragment. */
  otherSideName(studentId: string | null, pair: SimilarityPair): string {
    const known = studentId ? this.roster.value()?.get(studentId) : undefined;
    return this.sideName(
      known ?? null,
      pair.otherAttemptOrdinal ?? null,
      'evidencePanel.integrity.similarity.pair.otherAttempt',
    );
  }

  private sideName(name: string | null, number: number | null, fallbackKey: string): string {
    this.i18n.lang();
    const who = name ?? this.i18n.t(fallbackKey);
    return number === null
      ? who
      : this.i18n.t('evidencePanel.integrity.similarity.pair.sideLabel', { name: who, number });
  }

  /** The run of symbols and keywords the two sides of a fragment share: what the comparison matched. */
  matched(fragment: MatchedFragment): string {
    if (!fragment.snippetA || !fragment.snippetB) return '';
    return sharedRun(
      similarityTokens(fragment.snippetA, fragment.fileA),
      similarityTokens(fragment.snippetB, fragment.fileB),
    );
  }

  /** The lines of a snippet, one per matched line of code. */
  lines(text: string): readonly string[] {
    return text.split(/\r?\n/).filter((line, index, all) => index < all.length - 1 || line !== '');
  }

  percent(score: number): number {
    return similarityPercent(score);
  }

  timestamp(value: string): string {
    return formatEvidenceTimestamp(value, this.regionalFormat);
  }

  /** The file and the lines of one side of a fragment. */
  label(file: string, from: number, to: number): string {
    return this.i18n.t('evidencePanel.integrity.similarity.pair.lines', { file, from, to });
  }

  protected readonly fragmentTrack = (fragment: MatchedFragment): string =>
    `${fragment.fileA}:${fragment.startLineA}`;
}
