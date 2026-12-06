import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

let nextWorkbenchId = 0;

/**
 * Frame of the code of an inline challenge, shaped like an editor: the file name and its tools on
 * top, the instruction of the current step, the code itself (projected) and a status bar. It only
 * lays things out; every action lives in the projected tools.
 */
@Component({
  selector: 'app-code-workbench',
  imports: [GenericIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="ide" [attr.aria-labelledby]="fileId">
      <header class="ide-top">
        <div class="ide-title">
          <span class="ide-dots" aria-hidden="true">
            <span class="ide-dot"></span>
            <span class="ide-dot"></span>
            <span class="ide-dot"></span>
          </span>
          <span class="ide-file" [id]="fileId">
            <generic-icon class="ide-file-icon" name="terminal" [size]="16" />
            {{ fileName() }}
          </span>
        </div>
        <div class="ide-tools"><ng-content select="[workbenchTools]" /></div>
      </header>
      @if (instruction()) {
        <p class="ide-instruction">{{ instruction() }}</p>
      }
      <div class="ide-body"><ng-content /></div>
      <footer class="ide-status">
        <span>{{ status() }}</span>
        <span>{{ meta() }}</span>
      </footer>
    </section>
  `,
  styleUrl: './code-workbench.component.css',
})
export class CodeWorkbenchComponent {
  /** Name of the file shown, which also names the region. */
  readonly fileName = input.required<string>();
  /** What to do in the current step, shown under the tools. */
  readonly instruction = input('');
  /** Left side of the status bar: what is marked or answered. */
  readonly status = input('');
  /** Right side of the status bar: the language and the size of the code. */
  readonly meta = input('');

  readonly fileId = `code-workbench-file-${nextWorkbenchId++}`;
}
