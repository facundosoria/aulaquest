import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  GenericBadge,
  GenericButtonStyle,
  GenericCard,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/** Width the whole table needs on one line, the count of flagged questions included. */
const FULL_TABLE_WIDTH = 1180;

/** One flagged attempt of the integrity queue, with its texts already worked out by the page. */
export interface IntegrityReviewRow {
  readonly evaluationId: string;
  readonly challenge: string;
  readonly attempt: string;
  /** The student's name, or null when the back could not resolve it. */
  readonly student: string | null;
  readonly openAlerts: string;
  readonly flaggedQuestions: string;
  readonly submittedAt: string;
  readonly submittedLabel: string;
  /** Accessible name of the link to the attempt ("Revisar intento: Ana Pérez"). */
  readonly reviewLabel: string;
}

/**
 * The integrity queue as a table, the list view of the queue (`list-views` skill). Paging happens on
 * the server, so the table neither searches nor sorts: it lays out the attempts of the current page.
 *
 * Presentational (AGENTS.md §2): it receives the rows and links each one to its detail.
 */
@Component({
  selector: 'app-integrity-review-table',
  imports: [
    RouterLink,
    GenericBadge,
    GenericButtonStyle,
    GenericCard,
    GenericTable,
    GenericTableCell,
    GenericTooltip,
    TPipe,
  ],
  templateUrl: './integrity-review-table.component.html',
  styleUrl: './integrity-review-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IntegrityReviewTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly width = signal(Number.POSITIVE_INFINITY);
  /** Below this width the table drops its secondary column instead of scrolling sideways. */
  protected readonly compact = computed(() => this.width() < FULL_TABLE_WIDTH);

  constructor() {
    afterNextRender(() => {
      // The first measure does not wait for the observer, which a hidden tab holds back.
      this.width.set(this.host.nativeElement.getBoundingClientRect().width);
      const observer = new ResizeObserver(entries => {
        this.width.set(entries[0]?.contentRect.width ?? Number.POSITIVE_INFINITY);
      });
      observer.observe(this.host.nativeElement);
      this.destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  readonly items = input.required<readonly IntegrityReviewRow[]>();
  /** Accessible name of the table. */
  readonly caption = input('');

  /** Rows the table lays out before it would paginate on its own: the server already paged them. */
  protected readonly rowsPerScreen = 1000;

  protected readonly columns = computed((): GenericTableColumn[] => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`integrity.table.${key}`);
    return [
      { key: 'challenge', header: header('challenge') },
      // No fixed widths but the action's: the columns take what their one-line content needs, so the
      // table fits the card in every theme instead of adding up to more than it.
      { key: 'attempt', header: header('attempt') },
      { key: 'student', header: header('student') },
      { key: 'openAlerts', header: header('alerts') },
      { key: 'flaggedQuestions', header: header('questions'), priority: 'secondary' },
      { key: 'submittedAt', header: header('submittedAt') },
      { key: 'action', header: header('action'), width: '1%', align: 'right' },
    ];
  });

  protected readonly rows = computed((): GenericTableRow[] =>
    this.items().map(item => ({ ...item })),
  );
}
