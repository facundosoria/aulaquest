import {
  ChangeDetectionStrategy,
  Component,
  Pipe,
  PipeTransform,
  computed,
  input,
} from '@angular/core';

import { GenericCodeBlock } from '@2026-p4-fe/ui';

import { statementSummary } from '../../data-access/statement-code';
import { parseStatementSegments } from '../../data-access/statement-segments';

/**
 * A statement read in full: the text and the code blocks the professor fenced with ```, in the
 * order they are written. Each block is a code block, and the text is escaped, never HTML. Use
 * {@link StatementTextPipe} where only a one-line summary fits.
 */
@Component({
  selector: 'app-statement-view',
  imports: [GenericCodeBlock],
  template: `
    @for (segment of segments(); track $index; let index = $index) {
      @if (segment.kind === 'code') {
        <generic-code-block [code]="segment.value" [language]="segment.lang ?? ''" />
      } @else if (segment.kind === 'reading') {
        <!-- The text to read is always shown: a heading holds the statement's text, not this. -->
        <div class="statement-reading" [attr.lang]="segment.lang || null">
          @for (paragraph of paragraphsOf(segment.value); track $index) {
            <p>{{ paragraph }}</p>
          }
        </div>
      } @else if (showText()) {
        <p class="statement-text">{{ textOf(index, segment.value) }}</p>
      }
    }
  `,
  styles: `
    :host {
      display: grid;

      /* A wide line of code scrolls inside its block instead of stretching the whole statement. */
      grid-template-columns: minmax(0, 1fr);
      gap: 0.75rem;
      min-width: 0;
    }

    .statement-text {
      margin: 0;
      font: inherit;
      white-space: pre-line;
    }

    /*
     * A text to read, like a page of a book: a flat paper with its ink (the arcade gives the colors
     * of the scene, checked for contrast; elsewhere it is a light tint of the surface), a reading
     * font, a line no longer than 70 characters and room between lines and paragraphs.
     */
    .statement-reading {
      box-sizing: border-box;
      max-width: 70ch;
      padding: 1rem 1.25rem;
      color: var(--sign-paper-ink, inherit);
      font-family: Georgia, 'Iowan Old Style', 'Times New Roman', serif;
      font-size: 1.0625rem;
      line-height: 1.7;
      hyphens: auto;
      overflow-wrap: anywhere;
      background: var(--sign-paper, color-mix(in srgb, currentcolor 8%, transparent));
      border-left: 0.25rem solid var(--sign-accent, currentcolor);
    }

    .statement-reading p {
      margin: 0 0 0.9em;
    }

    .statement-reading p:last-child {
      margin-bottom: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StatementViewComponent {
  /** The statement as the backend stores it. */
  readonly statement = input.required<string>();

  /** Goes before the text, e.g. the number of the question. */
  readonly prefix = input('');

  /** False where a heading already shows the text, so only the code is added. */
  readonly showText = input(true);

  /** The statement in the order it is written: prose and code blocks (O-3). */
  protected readonly segments = computed(() => parseStatementSegments(this.statement()));

  /** Where the prefix goes: the first prose segment, whatever comes before it. */
  protected readonly firstTextIndex = computed(() =>
    this.segments().findIndex(segment => segment.kind === 'text'),
  );

  /**
   * The words of a prose segment: the prefix goes before the first one, and nothing else is added.
   * @param index the segment's position in the statement
   * @param value the prose
   * @returns the text the paragraph shows
   */
  protected textOf(index: number, value: string): string {
    return index === this.firstTextIndex() ? `${this.prefix()}${value}` : value;
  }

  /**
   * The paragraphs of a text to read, split where the professor left a blank line.
   * @param passage the text inside the reading fence
   * @returns the paragraphs, trimmed
   */
  protected paragraphsOf(passage: string): string[] {
    return passage.split(/\n\s*\n/).map(paragraph => paragraph.trim());
  }
}

/** The text of a statement without any code block, for headings and labels. */
@Pipe({ name: 'statementText' })
export class StatementTextPipe implements PipeTransform {
  transform(statement: string): string {
    return statementSummary(statement);
  }
}
