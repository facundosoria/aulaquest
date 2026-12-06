import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { finalize, map } from 'rxjs';

import {
  GenericBadge,
  GenericAvatar,
  GenericButton,
  GenericCard,
  GenericInput,
  GenericSegmented,
  GenericTable,
  GenericTableCell,
  GenericTableSeparator,
  GenericTitle,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { PageComponent } from '../../../../core/layout/page/page.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';
import { HttpGenericService, skipErrorToast, userErrorMessage } from '../../../../core/http';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { ToastService } from '../../../../core/services/toast.service';
import { RankingDataPort } from '../../data-access/ranking-data.port';
import type {
  BackendRankingCutoff,
  BackendStaffRankingView,
  BackendStudentRankingView,
} from '../../data-access/ranking-http/backend-ranking.dto';
import { RANKING_PROVIDERS } from '../../ranking.providers';
import type { RankingOrder } from '../../data-access/ranking.models';
import {
  normalizeRankingSettings,
  sameRankingSettings,
  type RankingField,
  type RankingSettings,
} from '../../data-access/ranking-settings.transport';

type Settings = RankingSettings;

@Component({
  selector: 'app-ranking-settings-page',
  providers: RANKING_PROVIDERS,
  imports: [
    GenericBadge,
    GenericAvatar,
    PageComponent,
    GenericButton,
    GenericCard,
    GenericInput,
    GenericSegmented,
    GenericTable,
    GenericTableCell,
    GenericTableSeparator,
    GenericTitle,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './ranking-settings-page.component.html',
  styleUrls: ['./ranking-settings-page.component.css', '../ranking-page/ranking-page.rows.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingSettingsPageComponent {
  protected readonly previewHelp: HelpTopic = {
    id: 'ranking-settings-preview',
    titleKey: 'ranking.settings.preview',
    stepKeys: ['ranking.settings.previewHelp'],
  };

  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly http = inject(HttpGenericService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly ranking = inject(RankingDataPort);
  private readonly route = inject(ActivatedRoute);
  private readonly cohortRoute = this.route.parent ?? this.route;
  private readonly courseId = toSignal(
    this.cohortRoute.paramMap.pipe(map(params => params.get('cohortId'))),
    {
      initialValue: this.cohortRoute.snapshot.paramMap.get('cohortId'),
    },
  );
  private readonly endpoint = computed(() => {
    const course = this.courseId();
    return course ? `/roadmap/courses/${encodeURIComponent(course)}/ranking/settings` : undefined;
  });
  protected readonly stored = rxResource({
    params: this.endpoint,
    stream: ({ params }) =>
      this.http
        .get<ApiResponse<Settings>>(params, { context: skipErrorToast() })
        .pipe(map(response => normalizeRankingSettings(response.data))),
  });
  protected readonly draft = linkedSignal(() =>
    this.stored.hasValue() ? { ...this.stored.value() } : undefined,
  );
  protected readonly visibility = computed(() => this.draft()?.visibility ?? 'COMPACT');
  protected readonly published = computed(() => this.visibility() === 'FULL');
  protected readonly fieldOptions: readonly { field: RankingField; label: string }[] = [
    { field: 'LEVEL', label: 'ranking.settings.field.level' },
    { field: 'XP', label: 'ranking.settings.field.xp' },
    { field: 'BADGES', label: 'ranking.settings.field.badges' },
    { field: 'PERCENTILE', label: 'ranking.settings.field.percentile' },
    { field: 'STATE', label: 'ranking.settings.field.state' },
  ];
  protected readonly hiddenFields = computed(
    () =>
      new Set(
        this.visibility() === 'COMPACT'
          ? (this.draft()?.compactHiddenFields ?? [])
          : (this.draft()?.fullHiddenFields ?? []),
      ),
  );
  protected readonly roster = rxResource({
    params: () => this.courseId() ?? undefined,
    stream: ({ params }) => this.ranking.getRanking(params),
  });
  private readonly examplePlace = computed(() => {
    const roster = this.roster.hasValue() ? this.roster.value() : undefined;
    return roster?.role === 'TEACHER' && roster.totalEnrolled
      ? Math.floor(roster.totalEnrolled / 2)
      : null;
  });
  private readonly exampleLookup = rxResource({
    params: () => {
      const roster = this.roster.hasValue() ? this.roster.value() : undefined;
      const place = this.examplePlace();
      const course = this.courseId();
      return roster?.role === 'TEACHER' &&
        place !== null &&
        course &&
        roster.rows.length < roster.totalEnrolled
        ? { course, place }
        : undefined;
    },
    stream: ({ params }) =>
      this.http
        .get<ApiResponse<BackendStaffRankingView>>(
          `/roadmap/courses/${encodeURIComponent(params.course)}/ranking?page=${params.place}&size=1`,
          { context: skipErrorToast() },
        )
        .pipe(
          map(response =>
            response.data.rows.length === 1
              ? response.data.rows[0]?.studentId
              : response.data.rows[params.place]?.studentId,
          ),
        ),
  });
  protected readonly student = computed(() => {
    const roster = this.roster.hasValue() ? this.roster.value() : undefined;
    const place = this.examplePlace();
    if (roster?.role !== 'TEACHER' || place === null) return '';
    return roster.rows.length === roster.totalEnrolled
      ? (roster.rows[place]?.studentId ?? '')
      : (this.exampleLookup.value() ?? '');
  });
  protected readonly preview = rxResource({
    params: () => {
      const student = this.student();
      const settings = this.draft();
      const endpoint = this.endpoint();
      return student && settings && endpoint ? { student, settings, endpoint } : undefined;
    },
    stream: ({ params }) =>
      this.http
        .post<ApiResponse<BackendStudentRankingView>>(
          `${params.endpoint}/preview/${encodeURIComponent(params.student)}`,
          params.settings,
          { context: skipErrorToast() },
        )
        .pipe(map(response => response.data)),
  });
  protected readonly displayedPreview = linkedSignal({
    source: () => ({
      course: this.courseId(),
      student: this.student(),
      pending: this.preview.isLoading(),
      view: this.preview.hasValue() ? this.preview.value() : undefined,
    }),
    computation: (current, previous): BackendStudentRankingView | undefined => {
      if (
        current.pending &&
        current.course === previous?.source.course &&
        current.student === previous?.source.student
      ) {
        return previous?.value;
      }
      return current.view?.me?.studentId === current.student ? current.view : undefined;
    },
  });
  protected readonly saving = signal(false);
  private readonly saveError = signal<unknown>(null);
  private readonly unconfirmedSettings = Symbol();
  protected readonly saveErrorMessage = computed(() => {
    const error = this.saveError();
    if (error === this.unconfirmedSettings) return this.i18n.t('ranking.settings.unconfirmed');
    return error == null
      ? null
      : userErrorMessage(error, this.i18n, this.i18n.t('ranking.settings.saveFailed'));
  });
  protected readonly previewErrorMessage = computed(() => {
    const error =
      this.stored.error() ??
      this.roster.error() ??
      this.exampleLookup.error() ??
      this.preview.error();
    const fallback = this.stored.error()
      ? 'ranking.settings.loadFailed'
      : this.roster.error() || this.exampleLookup.error()
        ? 'ranking.settings.studentsLoadFailed'
        : 'ranking.settings.previewFailed';
    return userErrorMessage(error, this.i18n, this.i18n.t(fallback));
  });
  protected readonly details = ['level', 'metric', 'badges', 'percentile', 'standing'] as const;
  protected fieldVisible(field: RankingField): boolean {
    return !this.hiddenFields().has(field);
  }

  protected previewFieldHidden(row: GenericTableRow, key: string): boolean {
    if (row['id'] === 'self' || row['hidden']) return false;
    if (key === 'name') return this.displayedPreview()?.visibility !== 'FULL';
    const field: Record<string, RankingField> = {
      level: 'LEVEL',
      metric: 'XP',
      badges: 'BADGES',
      percentile: 'PERCENTILE',
      standing: 'STATE',
    };
    const hiddenField = field[key];
    return !!hiddenField && this.hiddenFields().has(hiddenField);
  }
  protected readonly previewPosition = computed(() => {
    const student = this.displayedPreview()?.me;
    return student?.displayPosition ?? student?.position ?? null;
  });
  protected readonly exampleName = computed(() => {
    const profile = this.displayedPreview()?.me?.profile;
    return (
      [profile?.firstNames, profile?.lastNames].filter(Boolean).join(' ').trim() ||
      this.i18n.t('ranking.page.you')
    );
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    return [
      { key: 'position', header: '#', align: 'center' },
      { key: 'name', header: this.i18n.t('ranking.settings.student') },
      { key: 'level', header: this.i18n.t('ranking.page.col.level'), align: 'right' },
      {
        key: 'metric',
        header: this.i18n.t(
          this.displayedPreview()?.rankingOrder === 'SCORE'
            ? 'ranking.order.score'
            : 'ranking.order.xp',
        ),
        align: 'right',
      },
      { key: 'badges', header: this.i18n.t('ranking.page.col.badges'), align: 'right' },
      { key: 'percentile', header: this.i18n.t('ranking.page.col.percentile'), align: 'right' },
      { key: 'standing', header: this.i18n.t('ranking.page.col.state'), align: 'center' },
    ];
  });

  protected readonly rows = computed<GenericTableRow[]>(() => {
    const view = this.displayedPreview();
    if (!view) return [];
    const previewRows = view.list.slice(0, 5);
    if (
      view.visibility === 'FULL' &&
      view.me?.studentId &&
      !previewRows.some(row => row.studentId === view.me?.studentId)
    ) {
      previewRows.push(view.me);
    }
    const items: GenericTableRow[] = previewRows.map((row, index) => ({
      id:
        view.me?.studentId && row.studentId === view.me.studentId
          ? 'self'
          : (row.studentId ?? String(index + 1)),
      position: row.position,
      displayPosition: row.displayPosition ?? null,
      name:
        [row.profile?.firstNames, row.profile?.lastNames].filter(Boolean).join(' ').trim() ||
        this.i18n.t(
          row.studentId && row.studentId === view.me?.studentId
            ? 'ranking.page.you'
            : 'ranking.settings.student',
        ),
      photoUrl: row.profile?.avatarUrl ?? null,
      metric: row.xpTotal == null ? '' : this.metric(row, view.rankingOrder),
      level: row.stats.level ?? '',
      badges: row.stats.badges ?? '',
      percentile: row.percentile ?? '',
      standing:
        row.zone == null
          ? ''
          : this.i18n.t(
              (row.stats.rankingState ? row.stats.rankingState === 'candidate' : row.zone === 'p90')
                ? 'ranking.page.state.promo'
                : (row.stats.rankingState ? row.stats.rankingState === 'risk' : row.zone === 'p10')
                  ? 'ranking.page.state.risk'
                  : 'ranking.page.state.regular',
            ),
    }));
    if (view.visibility === 'COMPACT' && items.length) {
      if (Number(items[0]['position']) > 1)
        items.unshift({ id: 'hidden-first', position: 1, hidden: true });
      if (
        previewRows.length < view.totalEnrolled &&
        Number(items.at(-1)?.['position']) < view.totalEnrolled
      ) {
        items.push({
          id: 'hidden-last',
          position: view.totalEnrolled,
          hidden: true,
          omitPosition: true,
        });
      }
    }
    if (view.cutoffs) {
      for (const id of ['p90', 'p10'] as const) {
        const row = view.cutoffs[id];
        if (!row) continue;
        if (id === 'p10' && row.zone !== 'p10') continue;
        const cutPlace = row.position;
        if (!cutPlace) continue;
        const index = items.findIndex(
          item => Number(item['position']) >= cutPlace + (id === 'p90' ? 1 : 0),
        );
        items.splice(index < 0 ? items.length : index, 0, {
          id,
          label: this.i18n.t(
            id === 'p90' ? 'ranking.page.cut.p90Position' : 'ranking.page.cut.p10Position',
            { position: cutPlace, total: view.totalEnrolled },
          ),
        });
      }
    }
    return items;
  });

  private metric(row: BackendRankingCutoff, order?: RankingOrder): string {
    if (order !== 'SCORE') {
      return row.xpTotal == null ? '—' : this.i18n.t('ranking.page.meXp', { xp: row.xpTotal });
    }
    const score = row.stats?.avgScore;
    return score == null
      ? this.i18n.t('ranking.page.noScore')
      : this.i18n.t('ranking.page.meScore', {
          score: new Intl.NumberFormat(this.i18n.lang(), { maximumFractionDigits: 1 }).format(
            score,
          ),
        });
  }

  protected readonly isCutoffRow = (row: GenericTableRow): boolean =>
    row['id'] === 'p90' || row['id'] === 'p10';

  protected selectVisibility(value: string | undefined): void {
    const draft = this.draft();
    if (!this.saving() && draft && (value === 'COMPACT' || value === 'FULL')) {
      this.draft.set({ ...draft, visibility: value });
    }
  }

  protected selectFieldVisibility(field: RankingField, value: string | undefined): void {
    const draft = this.draft();
    if (!draft || this.saving() || (value !== 'VISIBLE' && value !== 'HIDDEN')) return;
    const key = this.visibility() === 'COMPACT' ? 'compactHiddenFields' : 'fullHiddenFields';
    const hidden = new Set(draft[key] ?? []);
    if (value === 'HIDDEN') hidden.add(field);
    else hidden.delete(field);
    this.draft.set({ ...draft, [key]: [...hidden] });
  }

  protected readonly ruleOptions = [
    { key: 'maxLostLives', max: 2147483647 },
    { key: 'promotionPct', max: 100 },
    { key: 'riskPct', max: 100 },
  ] as const;
  protected readonly invalidRules = linkedSignal(() => {
    this.endpoint();
    return new Set<string>();
  });

  protected changeRule(option: (typeof this.ruleOptions)[number], raw: string): void {
    const draft = this.draft();
    if (!draft?.rules) return;
    const value = Number(raw);
    const invalid = new Set(this.invalidRules());
    if (!raw.trim() || !Number.isInteger(value) || value < 0 || value > option.max) {
      invalid.add(option.key);
      this.invalidRules.set(invalid);
      return;
    }
    invalid.delete(option.key);
    this.invalidRules.set(invalid);
    this.draft.set({ ...draft, rules: { ...draft.rules, [option.key]: value } });
  }

  protected save(): void {
    const draft = this.draft();
    const endpoint = this.endpoint();
    if (!draft || !endpoint || this.invalidRules().size || this.saving()) return;
    this.saving.set(true);
    this.saveError.set(null);
    this.http
      .put<ApiResponse<Settings>>(endpoint, draft, {
        context: skipErrorToast(),
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: response => {
          if (this.endpoint() !== endpoint) return;
          const saved = normalizeRankingSettings(response.data);
          if (!sameRankingSettings(saved, draft)) {
            this.saveError.set(this.unconfirmedSettings);
            return;
          }
          this.stored.set(saved);
          this.toast.success(this.i18n.t('ranking.settings.saved'));
        },
        error: error => {
          if (this.endpoint() === endpoint) this.saveError.set(error);
        },
      });
  }
}
