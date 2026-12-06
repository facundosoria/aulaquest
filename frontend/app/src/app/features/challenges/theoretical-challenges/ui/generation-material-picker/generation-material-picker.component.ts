import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  signal,
} from '@angular/core';

import { GenericCheckbox, GenericInput, GenericSearchField } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  filterMaterial,
  isAtDocumentLimit,
  showsMaterialSearch,
} from '../../data-access/generation-material.rules';
import { GenerationMaterialDocument } from '../../data-access/question-generator.models';
import {
  GenerationFormDocument,
  MAX_DOCUMENTS,
  parseNumberField,
} from '../../data-access/question-generator.rules';

/**
 * Picks the course material of a generation request (HU120): one line per document,
 * with its optional page range beside it once chosen; a long catalog gets a search
 * field, and the limit of documents is applied while picking instead of on sending.
 * Presentational: it only edits the documents.
 */
@Component({
  selector: 'app-generation-material-picker',
  imports: [GenericCheckbox, GenericInput, GenericSearchField, TPipe],
  template: `
    @if (searchable()) {
      <generic-search-field
        [label]="'theoretical.generator.form.searchLabel' | t"
        [placeholder]="
          'theoretical.generator.form.searchPlaceholder' | t: { count: material().length }
        "
        [clearLabel]="'theoretical.generator.form.clearSearch' | t"
        [disabled]="disabled()"
        [value]="query()"
        (valueChange)="query.set($event)"
      />
      <p class="hint" role="status">
        @if (searching()) {
          {{
            'theoretical.generator.form.searchResults'
              | t: { shown: visible().length, total: material().length }
          }}
        }
      </p>
    }

    @if (atLimit()) {
      <p class="hint" aria-live="polite">
        {{ 'theoretical.generator.form.limitReached' | t: { max: max } }}
      </p>
    }

    <div
      class="catalog"
      role="region"
      tabindex="0"
      [attr.aria-label]="'theoretical.generator.form.catalog' | t"
    >
      @if (visible().length === 0) {
        <p class="hint">{{ 'theoretical.generator.form.searchEmpty' | t: { query: query() } }}</p>
      } @else {
        <ul class="documents">
          @for (document of visible(); track document.id) {
            <li class="document" [class.chosen]="isChosen(document.id)">
              <generic-checkbox
                class="document-check"
                [label]="document.name"
                [description]="pagesLabel(document.pageCount)"
                [checked]="isChosen(document.id)"
                [disabled]="disabled() || (atLimit() && !isChosen(document.id))"
                (checkedChange)="toggle(document.id, $event)"
              />
              <!-- A one-page document has nothing to range over: the whole document is used. -->
              @if (choiceOf(document.id); as choice) {
                @if (document.pageCount > 1) {
                  <div class="pages" role="group" [attr.aria-label]="document.name">
                    <span aria-hidden="true">
                      {{ 'theoretical.generator.form.pagesRange' | t }}
                    </span>
                    <generic-input
                      labelHidden
                      inputmode="numeric"
                      [chars]="3"
                      [label]="'theoretical.generator.form.pageFromShort' | t"
                      [placeholder]="'1'"
                      [disabled]="disabled()"
                      [value]="pageText(choice.pageFrom)"
                      (valueChange)="setPage(document.id, 'pageFrom', $event)"
                    />
                    <span aria-hidden="true">
                      {{ 'theoretical.generator.form.pagesRangeTo' | t }}
                    </span>
                    <generic-input
                      labelHidden
                      inputmode="numeric"
                      [chars]="3"
                      [label]="'theoretical.generator.form.pageToShort' | t"
                      [placeholder]="'' + document.pageCount"
                      [disabled]="disabled()"
                      [value]="pageText(choice.pageTo)"
                      (valueChange)="setPage(document.id, 'pageTo', $event)"
                    />
                  </div>
                }
              }
            </li>
          }
        </ul>
      }
    </div>
  `,
  styleUrl: './generation-material-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GenerationMaterialPickerComponent {
  private readonly i18n = inject(I18nPort);

  /** Documents the generator can read for the selected cohort. */
  readonly material = input.required<GenerationMaterialDocument[]>();
  /** The documents chosen in the form, with their page ranges. */
  readonly documents = model.required<GenerationFormDocument[]>();
  /** Turns every control off, while the request is being sent. */
  readonly disabled = input(false);

  protected readonly max = MAX_DOCUMENTS;
  /** What the professor typed in the search field. */
  protected readonly query = signal('');

  protected readonly searchable = computed(() => showsMaterialSearch(this.material().length));
  /** The search only applies while the field is on screen. */
  protected readonly searching = computed(() => this.searchable() && this.query().trim() !== '');
  protected readonly visible = computed(() =>
    filterMaterial(this.material(), this.searchable() ? this.query() : ''),
  );
  protected readonly atLimit = computed(() => isAtDocumentLimit(this.documents()));

  protected pagesLabel(pageCount: number): string {
    return this.i18n.t(
      pageCount === 1 ? 'theoretical.generator.form.onePage' : 'theoretical.generator.form.pages',
      { count: pageCount },
    );
  }

  protected pageText(page: number | null): string {
    return page === null ? '' : String(page);
  }

  protected choiceOf(documentId: string): GenerationFormDocument | undefined {
    return this.documents().find(document => document.documentId === documentId);
  }

  protected isChosen(documentId: string): boolean {
    return this.choiceOf(documentId) !== undefined;
  }

  protected toggle(documentId: string, checked: boolean): void {
    if (checked === this.isChosen(documentId)) {
      return;
    }
    this.documents.update(current =>
      checked
        ? [...current, { documentId, pageFrom: null, pageTo: null }]
        : current.filter(document => document.documentId !== documentId),
    );
  }

  protected setPage(documentId: string, edge: 'pageFrom' | 'pageTo', text: string): void {
    this.documents.update(current =>
      current.map(document =>
        document.documentId === documentId
          ? { ...document, [edge]: parseNumberField(text) }
          : document,
      ),
    );
  }
}
