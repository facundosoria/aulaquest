import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  PROFESSOR_FIELDS,
  PROFESSOR_ID_FIELDS,
  PROFESSOR_NAME_FIELDS,
  auditFieldLabel,
  auditValueLabel,
} from '../../data-access/audit-diff.labels';
import { changeStatusKey, diffRows, isPlainObject } from '../../data-access/audit-diff.view';
import { isUuid, MISSING_VALUE } from '../../data-access/audit-entry.view';

/** i18n prefix of the comparison texts. */
const DIFF_KEYS = 'admin.backoffice.audit.diff';

/** Value stored under a field of an object; the whole value when there is no field. */
function storedValue(container: unknown, field: string | null): unknown {
  if (field === null) return container;
  return isPlainObject(container) ? container[field] : undefined;
}

/**
 * Before/after comparison of one audited change (S3-15, HU20 CA1).
 *
 * The columns are named "Antes" and "Después" in text and a changed line carries a "Cambió"
 * badge, so the change never depends on colour alone (WCAG 1.4.1). An object is compared key by
 * key, each field and known code by its readable name; a name the dictionary does not know stays
 * as stored, and the stored name of a renamed field is its tooltip.
 *
 * A creation has no previous value on any line, so it has no "Antes" column to repeat that: its
 * table is "Campo | Valor inicial", under a muted line that says it is a new record, and no line
 * is marked as changed since nothing existed to change. In an update, a line without a previous
 * value (a field the record did not have) says "Sin valor previo" in muted text.
 */
@Component({
  selector: 'app-audit-diff',
  standalone: true,
  imports: [GenericBadge, GenericTable, GenericTableCell, GenericTooltip, TPipe],
  template: `
    @if (isSnapshot()) {
      <p class="initial-note">{{ 'admin.backoffice.audit.diff.snapshotNote' | t }}</p>
    } @else if (isCreation()) {
      <p class="initial-note">{{ 'admin.backoffice.audit.diff.initialNote' | t }}</p>
    }
    <generic-table
      [columns]="columns()"
      [rows]="rows()"
      [searchable]="false"
      [pageSize]="rows().length"
      [caption]="caption()"
    >
      <ng-template genericTableCell="field" let-row>
        @if (row.technical) {
          <generic-tooltip [text]="row.technical">
            <span class="value field-name" tabindex="0">{{ row.field }}</span>
          </generic-tooltip>
        } @else {
          <span class="value">{{ row.field }}</span>
        }
      </ng-template>
      <ng-template genericTableCell="before" let-row>
        <span class="value" [class.muted]="row.noPrevious">{{ row.before }}</span>
      </ng-template>
      <ng-template genericTableCell="after" let-row>
        <span class="value">{{ row.after }}</span>
      </ng-template>
      <ng-template genericTableCell="changeStatus" let-row>
        <generic-badge
          [tone]="row.changed ? 'primary' : 'neutral'"
          [appearance]="row.changed ? 'soft' : 'outline'"
          size="sm"
        >
          {{ row.changeStatus }}
        </generic-badge>
      </ng-template>
    </generic-table>
  `,
  styleUrl: './audit-diff.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditDiffComponent {
  private readonly i18n = inject(I18nPort);

  /** Value before the change; null for a creation. */
  readonly oldValue = input<unknown>(null);
  /** Value after the change. */
  readonly newValue = input<unknown>(null);
  /** Name of what changed, for the table caption (e.g. "Vidas iniciales"). */
  readonly subject = input('');
  /** True when the event emits a single state snapshot rather than creating a new record. */
  readonly snapshotOnly = input(false);

  private readonly lines = computed(() => {
    const before = this.oldValue();
    const after = this.newValue();
    const hasProfessorName = [before, after].some(
      value =>
        isPlainObject(value) &&
        PROFESSOR_NAME_FIELDS.some(field => {
          const raw = value[field];
          return typeof raw === 'string' && raw.trim() !== '' && !isUuid(raw);
        }),
    );
    const allLines = diffRows(before, after);
    if (hasProfessorName) {
      // The stored name identifies the professor; the account id adds no readable information.
      return allLines.filter(
        line => line.field === null || !PROFESSOR_ID_FIELDS.includes(line.field),
      );
    }
    const hasProfessorIdLine = allLines.some(
      line => line.field !== null && PROFESSOR_ID_FIELDS.includes(line.field),
    );
    if (hasProfessorIdLine) {
      // When no readable professor name exists, drop redundant empty name fields so "Docente" appears once.
      return allLines.filter(
        line => line.field === null || !PROFESSOR_NAME_FIELDS.includes(line.field),
      );
    }
    return allLines;
  });

  /** True when only a single post-event state exists (no before value). */
  private readonly isSingleState = computed(
    () => this.oldValue() === null || this.oldValue() === undefined,
  );

  /** Whether a record was newly created: single state and not a domain event snapshot. */
  readonly isCreation = computed(() => !this.snapshotOnly() && this.isSingleState());

  /** Whether a single state represents an event snapshot (e.g. course lifecycle/toggle events). */
  readonly isSnapshot = computed(() => this.snapshotOnly() && this.isSingleState());

  /** A plain value has no field column: one line, before and after. */
  private readonly hasFields = computed(() => this.lines().some(line => line.field !== null));

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const singleState = this.isSingleState();
    const field = {
      key: 'field',
      header: this.i18n.t(`${DIFF_KEYS}.field`),
      width: singleState ? '40%' : '28%',
    };
    if (singleState) {
      const valueHeaderKey = this.snapshotOnly()
        ? `${DIFF_KEYS}.value`
        : `${DIFF_KEYS}.initialValue`;
      const initial = {
        key: 'after',
        header: this.i18n.t(valueHeaderKey),
        width: '60%',
      };
      return this.hasFields() ? [field, initial] : [initial];
    }
    const valueWidth = this.hasFields() ? '24%' : '32%';
    const before = { key: 'before', header: this.i18n.t(`${DIFF_KEYS}.before`), width: valueWidth };
    const after = { key: 'after', header: this.i18n.t(`${DIFF_KEYS}.after`), width: valueWidth };
    const status = {
      key: 'changeStatus',
      header: this.i18n.t('admin.backoffice.audit.detail.changeStatus'),
      width: this.hasFields() ? '24%' : '36%',
    };
    return this.hasFields() ? [field, before, after, status] : [before, after, status];
  });

  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const noPreviousValue = this.i18n.t(`${DIFF_KEYS}.noPreviousValue`);
    const removed = this.i18n.t(`${DIFF_KEYS}.removed`);
    const isSingleState = this.isSingleState();
    const after = this.newValue();
    const previous = this.oldValue();
    return this.lines().map(line => {
      const field = line.field;
      const hasAfterField = field !== null && isPlainObject(after) && Object.hasOwn(after, field);
      const readableField = field === null ? '' : auditFieldLabel(this.i18n, field);
      const beforeText =
        line.before === null
          ? null
          : auditValueLabel(this.i18n, field, storedValue(previous, field), line.before, previous);
      const afterText =
        line.after === null
          ? null
          : auditValueLabel(this.i18n, field, storedValue(after, field), line.after, after);
      // A field the previous state did not have, as opposed to one it stored empty: said in muted text.
      const hadPreviousField =
        field !== null && isPlainObject(previous) && Object.hasOwn(previous, field);
      const noPrevious = beforeText === null && !hadPreviousField;
      const added = field !== null && !hadPreviousField;
      const removedLine = (field !== null && !hasAfterField) || (field === null && after == null);
      const comparesPeriods =
        field === 'period' &&
        isPlainObject(storedValue(previous, field)) &&
        isPlainObject(storedValue(after, field));
      // Keep raw representations for ambiguous labels, but never undo professor privacy labels, UUIDs, or structured period JSON.
      const isProfessorField = PROFESSOR_FIELDS.includes(field ?? '');
      const labelsHideChange =
        !isProfessorField &&
        line.changed &&
        !comparesPeriods &&
        beforeText !== null &&
        beforeText === afterText &&
        !isUuid(line.before) &&
        !isUuid(line.after);
      return {
        field: readableField,
        // The stored name, kept as a tooltip for support when the dictionary renamed it.
        technical: field !== null && readableField !== field ? field : null,
        before:
          (labelsHideChange ? line.before : beforeText) ??
          (noPrevious ? noPreviousValue : MISSING_VALUE),
        noPrevious,
        // An explicitly stored null is empty, not removed; a new record or snapshot cannot remove a field.
        after:
          (labelsHideChange ? line.after : afterText) ??
          (isSingleState || hasAfterField ? MISSING_VALUE : removed),
        changed: line.changed,
        changeStatus: this.i18n.t(changeStatusKey(line.changed, added, removedLine)),
      };
    });
  });

  readonly caption = computed(() => {
    this.i18n.lang();
    const subject = this.subject().trim();
    return subject
      ? this.i18n.t(`${DIFF_KEYS}.captionOf`, { name: subject })
      : this.i18n.t(`${DIFF_KEYS}.caption`);
  });
}
