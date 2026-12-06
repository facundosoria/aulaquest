import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  untracked,
} from '@angular/core';
import { GenericDrawer, GenericEmptyState, GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import {
  QuestionTypeChoice,
  QuestionTypePickerComponent,
} from '../question-type-picker/question-type-picker.component';

let nextSidebarId = 0;

/**
 * Where a question is written (HU122), the same in the quiz and in the bank. It opens like any
 * drawer of the platform, over the page that stays blurred behind. A header on top names the
 * question; below it the form shows on the left, in a card, and the types are on the right in a
 * sidebar that folds into an icon rail. The sidebar opens wide when there is no type yet and
 * folds by itself once the first one is picked; an existing question opens with it folded. The
 * page puts the form in `[editor]` and its actions in `[editorActions]`; it keeps one form per
 * type so switching never loses what was written.
 */
@Component({
  selector: 'app-question-workspace',
  // OverlayFocusDirective is not named in the template: its selector takes the <generic-drawer>
  // below by itself, and check-overlay-focus-coverage fails the build when the import is missing.
  imports: [
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    OverlayFocusDirective,
    QuestionTypePickerComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-drawer
      class="workspace"
      side="right"
      size="xl"
      [open]="open()"
      [ariaLabel]="title()"
      [closeLabel]="closeLabel()"
      (closed)="closed.emit()"
    >
      <div class="workspace-shell">
        <header class="workspace-head">
          <h2 class="workspace-title">
            {{ title() }}
            @if (typeName(); as name) {
              <span class="workspace-type">· {{ name }}</span>
            }
          </h2>
          @if (subtitle()) {
            <p class="workspace-subtitle">{{ subtitle() }}</p>
          }
        </header>
        <div class="workspace-body" [class.collapsed]="collapsed()">
          <!--
            The drawer is stretched over the whole window (ui-kit#223), so the space around the form
            is its own panel and not the backdrop: pressing that empty space closes it like the X.
            Keyboard users close it with Escape or the X; this only mirrors the backdrop for a pointer.
          -->
          <div class="main" (pointerdown)="pressStart($event)" (pointerup)="pressEnd($event)">
            @if (value()) {
              <section class="editor-card" [attr.aria-label]="editorLabel()">
                <div class="editor-body">
                  <ng-content select="[editor]" />
                </div>
                <footer class="editor-foot">
                  <ng-content select="[editorActions]" />
                </footer>
              </section>
            } @else {
              <generic-empty-state
                class="types-empty"
                appearance="plain"
                [title]="'theoryForm.workspace.emptyTitle' | t"
                [description]="'theoryForm.workspace.emptyBody' | t"
              />
            }
          </div>
          <aside class="types-sidebar" [id]="sidebarId">
            <div class="types-head">
              <button
                genericIconButton
                size="sm"
                type="button"
                class="types-toggle"
                [attr.aria-controls]="sidebarId"
                [attr.aria-expanded]="!collapsed()"
                [attr.aria-label]="
                  (collapsed() ? 'theoryForm.workspace.show' : 'theoryForm.workspace.hide') | t
                "
                (click)="collapsed.set(!collapsed())"
              >
                <generic-icon class="toggle-icon" name="chevron" [size]="16" />
              </button>
              @if (!collapsed()) {
                <h3 class="types-heading">{{ 'theoryForm.workspace.heading' | t }}</h3>
              }
            </div>
            <app-question-type-picker
              class="types-list"
              [label]="typesLabel()"
              [choices]="choices()"
              [value]="value()"
              [locked]="locked()"
              [collapsed]="collapsed()"
              (picked)="onPicked($event)"
            />
          </aside>
        </div>
      </div>
    </generic-drawer>
  `,
  styles: `
    /*
     * ui-kit#223: the drawer has no size that leaves room for a form beside its sidebar.
     * TODO(ui-kit#223): these ::ng-deep rules lean on the kit's inner classes (.panel,
     * .tpi-drawer-body); drop them when the kit ships a full-width drawer, and check them on
     * every kit upgrade.
     */
    .workspace ::ng-deep .panel.side-right.size-xl {
      width: 100vw;
      background: transparent;
      border: 0;
    }

    .workspace ::ng-deep .tpi-drawer-body {
      padding: 0;
    }

    .workspace-shell {
      flex: 1;
      min-height: 0;
      display: flex;
      flex-direction: column;
    }

    /* Over the page: the title on its own surface, with room left for the close button of the drawer. */
    .workspace-head {
      flex: none;
      padding: var(--space-4) 4rem var(--space-4) var(--space-5);
      background: var(--bg-surface);
      border-bottom: var(--border-width) solid var(--border-subtle);
    }

    .workspace-title {
      margin: 0;
      font-size: var(--fs-title-3);
      line-height: 1.2;
    }

    .workspace-type {
      font-weight: 400;
      color: var(--text-secondary);
    }

    .workspace-subtitle {
      margin: var(--space-1) 0 0;
      font-size: var(--fs-small);
      color: var(--text-secondary);
    }

    /* The form on the left, the types on the right; the sidebar's width is what animates. */
    .workspace-body {
      position: relative;
      flex: 1;
      min-height: 0;
      display: grid;
      grid-template-columns: minmax(0, 1fr) 22rem;
      transition: grid-template-columns var(--duration-base) var(--ease-out);
    }

    .workspace-body.collapsed {
      grid-template-columns: minmax(0, 1fr) 4rem;
    }

    /*
     * The card sits in the middle of what is left. Auto margins center it while it is shorter than
     * the window and never cut its top when it is taller: then this column scrolls.
     */
    .main {
      min-width: 0;
      min-height: 0;
      display: flex;
      overflow-y: auto;
      padding: var(--space-5);
    }

    .types-empty {
      flex: 1;
      align-self: stretch;
      color: var(--text-secondary);
    }

    .editor-card {
      width: min(100%, 80rem);
      margin: auto;
      display: flex;
      flex-direction: column;
      gap: var(--space-4);
      padding: var(--space-5);
      border: var(--border-width) solid var(--border-subtle);
      border-radius: var(--radius-card);
      background: var(--bg-surface);
      animation: editor-in var(--duration-base) var(--ease-out);
    }

    @keyframes editor-in {
      from {
        opacity: 0;
        transform: translateX(1rem);
      }
    }

    .editor-body {
      flex: 1;
      min-height: 0;
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }

    /* Cancel and the main action together on the right. */
    .editor-foot {
      display: flex;
      align-items: center;
      justify-content: flex-end;
      flex-wrap: wrap;
      gap: var(--space-3);
      padding-top: var(--space-4);
      border-top: var(--border-width) solid var(--border-subtle);
    }

    /* Full height of the window: the list scrolls inside, the head stays on top. */
    .types-sidebar {
      min-width: 0;
      min-height: 0;
      display: flex;
      flex-direction: column;
      overflow: hidden;
      border-left: var(--border-width) solid var(--border-subtle);
      background: var(--bg-surface);
    }

    .types-head {
      flex: none;
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-height: 3.5rem;
      padding: var(--space-3);
    }

    .collapsed .types-head {
      justify-content: center;
    }

    .types-heading {
      margin: 0;
      font-size: var(--fs-ui);
      white-space: nowrap;
    }

    .types-toggle:focus-visible {
      outline: var(--focus-ring-width) solid var(--focus-ring-color);
      outline-offset: var(--focus-ring-offset);
    }

    /* The kit chevron points right: it hides the sidebar open, and points back to open it. */
    .toggle-icon {
      transition: transform var(--duration-base) var(--ease-out);
    }

    .collapsed .toggle-icon {
      transform: scaleX(-1);
    }

    .types-list {
      flex: 1;
      min-height: 0;
    }

    /*
     * A narrow screen keeps the rail beside the form; opening the sidebar lays it over the form
     * instead of squeezing both, and nothing overflows sideways.
     */
    @media (width <= 64rem) {
      .workspace-body,
      .workspace-body.collapsed {
        grid-template-columns: minmax(0, 1fr) 4rem;
      }

      .main {
        padding: var(--space-4);
      }

      .workspace-body:not(.collapsed) .types-sidebar {
        position: absolute;
        inset-block: 0;
        right: 0;
        z-index: 1;
        width: min(22rem, 100%);
        box-shadow: var(--shadow-card);
      }
    }

    @media (prefers-reduced-motion: reduce) {
      .workspace-body,
      .toggle-icon {
        transition: none;
      }

      .editor-card {
        animation: none;
      }
    }
  `,
})
export class QuestionWorkspaceComponent {
  readonly sidebarId = `question-types-${nextSidebarId++}`;

  readonly open = input(false);
  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly closeLabel = input('');
  /** Accessible name of the list of types (the radiogroup inside the sidebar). */
  readonly typesLabel = input('');
  /** Accessible name of the card with the form. */
  readonly editorLabel = input('');
  readonly choices = input.required<readonly QuestionTypeChoice[]>();
  /** The type being written; the form shows only once there is one. */
  readonly value = input<TheoryItemType | null>(null);
  /** An existing question keeps its type: the other types cannot be picked. */
  readonly locked = input(false);
  readonly picked = output<TheoryItemType>();
  readonly closed = output<void>();

  /** The name of the type being written, for the title. */
  readonly typeName = computed(
    () => this.choices().find(choice => choice.type === this.value())?.title ?? '',
  );

  /** Wide on a new question, folded on an existing one; each opening starts over. */
  readonly collapsed = linkedSignal({
    source: this.open,
    computation: () => untracked(this.value) !== null,
  });

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Puts the focus on the first enabled field of the editor card, e.g. after a blank form shows. */
  focusEditor(): void {
    this.host.nativeElement
      .querySelector<HTMLElement>(
        '.editor-card :is(textarea:not([disabled]), input:not([type="hidden"]):not([disabled]))',
      )
      ?.focus();
  }

  /** The first type of the session folds the sidebar; after that only the toggle moves it. */
  onPicked(type: TheoryItemType): void {
    if (this.value() === null) this.collapsed.set(true);
    this.picked.emit(type);
  }

  /** Whether the current press started on the empty space itself, not on the form inside it. */
  private pressedOutside = false;

  /**
   * Remembers where a press started, so a text selection that begins in the form and is released
   * outside it does not close the drawer.
   * @param event the press on the space around the form
   */
  protected pressStart(event: Event): void {
    this.pressedOutside = this.isEmptySpace(event);
  }

  /**
   * Closes like the X when the press started and ended on the empty space around the form. The
   * host decides as with the X: it may ask before discarding what was written.
   * @param event the release on the space around the form
   */
  protected pressEnd(event: Event): void {
    const outside = this.pressedOutside && this.isEmptySpace(event);
    this.pressedOutside = false;
    if (outside) this.closed.emit();
  }

  /**
   * A main-button press on the space itself: not on the form, not a right or middle click, and not
   * on the scrollbar of the space (it belongs to the same element, past its client width).
   * @param event the press or release
   * @returns whether it counts as pressing the empty space
   */
  private isEmptySpace(event: Event): boolean {
    if (event.target !== event.currentTarget) return false;
    const press = event as MouseEvent;
    if (press.button > 0) return false;
    const space = event.currentTarget as HTMLElement;
    return !(space.clientWidth > 0 && press.offsetX >= space.clientWidth);
  }
}
