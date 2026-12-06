import {
  GenericButton,
  GenericIcon,
  GenericInput,
  GenericPopover,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui';
import {
  AfterViewInit,
  afterRenderEffect,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  effect,
  inject,
  input,
  model,
  signal,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CHALLENGES_HELP_TOPICS } from '../../help-topics';
import { FieldHelpComponent } from '../field-help/field-help.component';
import {
  buildPreviewDocument,
  DESCRIPTION_HTML_MAX_LENGTH,
  normalizeDescription,
  safeChallengeUrl,
} from '../../utils/challenge-html.util';

type FormatCommand = 'bold' | 'italic' | 'code' | 'link' | 'list';

/** Preview popover width, and the kit popover's default gap and viewport margin around it. */
const PREVIEW_WIDTH = 560;
const PREVIEW_GAP = 8;
const PREVIEW_VIEWPORT_MARGIN = 12;

/** Markdown marks inserted around the selection by the toolbar. */
const WRAP_MARKS: Record<'bold' | 'italic' | 'code', [string, string]> = {
  bold: ['**', '**'],
  italic: ['*', '*'],
  code: ['`', '`'],
};

/**
 * The challenge title (GenericInput) and its description, written as Markdown in a
 * GenericTextarea. The preview renders it as the challenges screens will show it. The stored
 * description is the Markdown as typed; it is sanitized when it is rendered. Manual mode swaps the
 * box for plain text via GenericTextarea.
 */
/** Nearest ancestor that scrolls, or null when only the page does. */
function scrollParent(element: HTMLElement): HTMLElement | null {
  for (let node = element.parentElement; node; node = node.parentElement) {
    const overflowY = getComputedStyle(node).overflowY;
    if (overflowY === 'auto' || overflowY === 'scroll') return node;
  }
  return null;
}

@Component({
  selector: 'app-challenge-rich-text-field',
  standalone: true,
  imports: [
    FieldHelpComponent,
    HelpHintComponent,
    GenericButton,
    GenericIcon,
    GenericInput,
    GenericPopover,
    GenericTextarea,
    GenericTooltip,
    TPipe,
  ],
  templateUrl: './challenge-rich-text-field.component.html',
  styleUrl: './challenge-rich-text-field.component.css',
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'field nochg full rt-field', '[attr.aria-disabled]': 'disabled() || readOnly()' },
})
export class ChallengeRichTextFieldComponent implements AfterViewInit {
  protected readonly help = CHALLENGES_HELP_TOPICS;
  readonly title = model('');
  readonly description = model('');
  readonly mode = model<'rich' | 'manual'>('rich');
  readonly disabled = input(false);
  readonly readOnly = input(false);
  readonly titleHidden = input(false, { transform: booleanAttribute });
  readonly titleError = input('');
  readonly titleFromNode = input(false);
  readonly descriptionLabel = input('');
  readonly descriptionPlaceholder = input('');
  readonly descriptionError = input('');
  readonly previewOpen = signal(false);
  readonly previewWidth = PREVIEW_WIDTH;
  /**
   * Beside the eye when the panel fits to its right, else under it with no gap. The kit shifts a
   * flipped panel by the gap after keeping it in the viewport, which left it partly off screen on
   * narrow windows and at 200 % zoom; without the gap every fallback stays inside.
   */
  readonly previewPlacement = signal<'right' | 'bottom'>('right');
  readonly previewGap = computed(() => (this.previewPlacement() === 'right' ? PREVIEW_GAP : 0));
  /** The page shown in the preview: title plus description, rendered in a sandboxed iframe. */
  readonly previewDoc = signal('');
  readonly descriptionMax = DESCRIPTION_HTML_MAX_LENGTH;

  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private initialized = false;
  private ownOutput: [string, string] | null = null;
  private linkSelection: { start: number; end: number } | null = null;

  private readonly sync = effect(() => {
    const title = this.title();
    const description = this.description();
    const mode = this.mode();
    const ro = this.readOnly();
    const titleHidden = this.titleHidden();
    this.descriptionLabel();
    if (!this.initialized) return;
    this.syncManualLabel();
    this.source().readOnly = ro;
    const titleInput = titleHidden ? null : this.titleInput();
    if (titleInput) titleInput.readOnly = ro;
    this.manualDescription().readOnly = ro;
    this.updatePreview(title, description);
    if (this.ownOutput?.[0] === title && this.ownOutput[1] === description) {
      this.showCount();
      return;
    }
    if (titleInput) titleInput.value = title;
    if (mode === 'manual') {
      if (this.manualDescription().value !== description) {
        this.manualDescription().value = description;
      }
    } else if (this.source().value !== description) {
      this.source().value = description;
    }
    this.showCount();
  });

  // The iframe is set through the DOM: Angular's template binding would strip the page's styles.
  // The content is already sanitized and the iframe has no permissions (sandbox with no tokens).
  // The popover floats over the page: when its button scrolls out of sight inside the form, the
  // panel would stay pinned to the edge, away from the button that opened it. Close it instead.
  private readonly closePreviewWhenButtonLeaves = effect(onCleanup => {
    if (!this.previewOpen() || typeof IntersectionObserver === 'undefined') return;
    const button = this.element.nativeElement.querySelector<HTMLElement>(
      '.rt-preview-toggle button',
    );
    if (!button) return;
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (!entry.isIntersecting) this.previewOpen.set(false);
      },
      { root: scrollParent(button) },
    );
    observer.observe(button);
    onCleanup(() => observer.disconnect());
  });

  // The kit's closeOnOutsideClick/closeOnFocusOut would close the preview while typing in the
  // editor, which is what it follows live. Close it when a click or the focus lands outside both
  // this field and the panel instead.
  private readonly closePreviewOnOutsideInteraction = effect(onCleanup => {
    if (!this.previewOpen()) return;
    const host = this.element.nativeElement;
    const document = host.ownerDocument;
    const onOutside = (event: Event): void => {
      const target = event.target;
      if (!(target instanceof Node) || host.contains(target)) return;
      const panel = this.previewPanel()?.nativeElement;
      if (panel && (panel.closest('.tpi-popover-panel') ?? panel).contains(target)) return;
      this.previewOpen.set(false);
    };
    document.addEventListener('pointerdown', onOutside, true);
    document.addEventListener('focusin', onOutside, true);
    onCleanup(() => {
      document.removeEventListener('pointerdown', onOutside, true);
      document.removeEventListener('focusin', onOutside, true);
    });
  });

  private readonly previewPanel = viewChild<ElementRef<HTMLElement>>('previewPanel');
  private readonly previewFrame = viewChild<ElementRef<HTMLIFrameElement>>('previewFrame');
  private readonly showPreview = afterRenderEffect(() => {
    const doc = this.previewDoc();
    if (!this.previewOpen()) return;
    const frame = this.previewFrame()?.nativeElement;
    if (frame && frame.srcdoc !== doc) frame.srcdoc = doc;
  });

  ngAfterViewInit(): void {
    this.setupElementIds();
    const titleInput = this.titleInput();
    if (titleInput) titleInput.value = this.title();
    this.source().value = this.description();
    this.updatePreview(this.title(), this.description());
    this.initialized = true;
    this.showCount();
    this.element.nativeElement
      .querySelector('#tdLbl')
      ?.addEventListener('click', () => this.source().focus());
    this.placePreview();
    const view = this.element.nativeElement.ownerDocument.defaultView;
    const onResize = (): void => this.placePreview();
    view?.addEventListener('resize', onResize);
    this.destroyRef.onDestroy(() => view?.removeEventListener('resize', onResize));
  }

  setMode(mode: 'rich' | 'manual'): void {
    if (mode === this.mode()) return;
    // Both boxes hold the same Markdown: switching only moves the text from one to the other.
    if (mode === 'manual') {
      this.manualDescription().value = this.description();
    } else {
      const raw = this.manualDescription().value;
      this.source().value = raw.trim() ? raw : '';
    }
    this.mode.set(mode);
    this.showCount();
    this.setupElementIds();
  }

  onTitleInput(val?: string): void {
    const value = val ?? this.titleInput()?.value ?? '';
    this.ownOutput = [value, this.description()];
    this.title.set(value);
    this.updatePreview(value, this.description());
  }

  onManualInput(val?: string): void {
    const raw = val ?? this.manualDescription().value;
    const description = raw.trim() ? raw : '';
    this.ownOutput = [this.title(), description];
    this.description.set(description);
    this.updatePreview(this.title(), description);
    this.showCount();
  }

  /** The box changed: the description is the Markdown as typed (empty when only blank). */
  onEditorInput(val?: string): void {
    const raw = val ?? this.source().value;
    const description = raw.trim() ? raw : '';
    this.ownOutput = [this.title(), description];
    this.description.set(description);
    this.updatePreview(this.title(), description);
    this.showCount();
  }

  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' && this.previewOpen()) {
      event.preventDefault();
      this.closePreview();
      return;
    }
    if (event.altKey && event.key === 'F10') {
      event.preventDefault();
      this.element.nativeElement
        .querySelector<HTMLButtonElement>('.rt-bar button:not(:disabled)')
        ?.focus();
      return;
    }
    if (!(event.ctrlKey || event.metaKey) || this.disabled() || this.readOnly()) return;
    const key = event.key.toLowerCase();
    const command: FormatCommand | undefined =
      key === 'b'
        ? 'bold'
        : key === 'i'
          ? 'italic'
          : key === 'e'
            ? 'code'
            : key === 'k'
              ? 'link'
              : event.shiftKey && (key === '8' || key === '*')
                ? 'list'
                : undefined;
    if (command) {
      event.preventDefault();
      this.runCommand(command);
    }
  }

  onToolbarKeydown(event: KeyboardEvent): void {
    const toolbar = event.currentTarget as HTMLElement;
    const buttons = Array.from(
      toolbar.querySelectorAll<HTMLButtonElement>('button:not(:disabled)'),
    );
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if ((event.key === 'ArrowRight' || event.key === 'ArrowLeft') && buttons.length) {
      event.preventDefault();
      buttons[
        (index + (event.key === 'ArrowRight' ? 1 : -1) + buttons.length) % buttons.length
      ]?.focus();
    } else if (event.key === 'Escape') {
      event.preventDefault();
      this.source().focus();
    }
  }

  runCommand(command: FormatCommand): void {
    if (this.disabled() || this.readOnly()) return;
    const box = this.source();
    const start = box.selectionStart;
    const end = box.selectionEnd;
    if (command === 'link') {
      this.linkSelection = { start, end };
      this.linkBox().hidden = false;
      this.linkInput().focus();
      return;
    }
    if (command === 'list') {
      const lines = box.value
        .slice(start, end)
        .split('\n')
        .map(line => line.trim())
        .filter(Boolean);
      const items = (lines.length ? lines : ['']).map(line => `- ${line}`).join('\n');
      this.replaceSelection(items, start, end);
      return;
    }
    const [open, close] = WRAP_MARKS[command];
    this.wrapSelection(open, close, start, end);
  }

  addLink(): void {
    const url = safeChallengeUrl(this.linkInput().value);
    const error = this.linkBox().querySelector<HTMLElement>('.rt-link-err')!;
    if (!url) {
      error.hidden = false;
      this.linkInput().focus();
      return;
    }
    error.hidden = true;
    this.linkBox().hidden = true;
    const box = this.source();
    const { start, end } = this.linkSelection ?? {
      start: box.selectionStart,
      end: box.selectionEnd,
    };
    const label = box.value.slice(start, end) || url.replace(/^https:\/\//, '');
    this.replaceSelection(`[${label}](${url})`, start, end);
    this.linkSelection = null;
  }

  onLinkKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter') {
      event.preventDefault();
      this.addLink();
    }
    if (event.key === 'Escape') {
      event.preventDefault();
      this.linkBox().hidden = true;
      this.source().focus();
    }
  }

  togglePreview(): void {
    this.previewOpen.update(value => !value);
  }
  closePreview(): void {
    this.previewOpen.set(false);
    this.element.nativeElement
      .querySelector<HTMLButtonElement>('.rt-preview-toggle > button')
      ?.focus();
  }

  /** Chooses the preview side from the room beside the eye; also run right before it opens. */
  placePreview(): void {
    const eye = this.element.nativeElement.querySelector<HTMLElement>('.rt-preview-toggle button');
    if (!eye) return;
    const room = eye.ownerDocument.documentElement.clientWidth - eye.getBoundingClientRect().right;
    const fitsRight = room >= PREVIEW_GAP + PREVIEW_WIDTH + PREVIEW_VIEWPORT_MARGIN;
    this.previewPlacement.set(fitsRight ? 'right' : 'bottom');
  }

  private setupElementIds(): void {
    if (!this.titleHidden()) {
      const titleInput = this.element.nativeElement.querySelector<HTMLInputElement>(
        '.rt-title generic-input input, .rt-title input',
      );
      if (titleInput) {
        titleInput.id = 'tm';
        titleInput.setAttribute('name', 'title');
        titleInput.addEventListener('input', () => this.onTitleInput(titleInput.value));
      }
      const titleLabel = this.element.nativeElement.querySelector<HTMLLabelElement>(
        '.rt-title generic-input label, .rt-title label',
      );
      if (titleLabel) {
        titleLabel.classList.add('lbl');
        titleLabel.setAttribute('for', 'tm');
        titleLabel.innerHTML = `${this.i18n.t('challengeCreate.richText.titleLabel')} <span class="req">*</span>`;
      }
    }

    const sourceArea = this.element.nativeElement.querySelector<HTMLTextAreaElement>(
      '.rt-doc generic-textarea textarea, .rt-doc textarea',
    );
    if (sourceArea) {
      sourceArea.id = 'rtEditor';
      sourceArea.setAttribute('name', 'description');
      sourceArea.addEventListener('input', () => this.onEditorInput(sourceArea.value));
    }

    const manualArea = this.element.nativeElement.querySelector<HTMLTextAreaElement>(
      '.rt-manual generic-textarea textarea, .rt-manual textarea',
    );
    if (manualArea) {
      manualArea.id = 'dm';
      manualArea.setAttribute('name', 'description');
      manualArea.addEventListener('input', () => this.onManualInput(manualArea.value));
      manualArea.addEventListener('focus', () => this.onManualInput(manualArea.value));
    }
    this.syncManualLabel();
  }

  private syncManualLabel(): void {
    const manualLabel = this.element.nativeElement.querySelector<HTMLLabelElement>(
      '.rt-manual generic-textarea label, .rt-manual label',
    );
    if (!manualLabel) return;
    manualLabel.classList.add('lbl');
    manualLabel.setAttribute('for', 'dm');
    const label = this.resolvedDescriptionLabel();
    if (this.descriptionLabel().trim()) {
      manualLabel.textContent = label;
      return;
    }
    const opt = manualLabel.ownerDocument.createElement('span');
    opt.className = 'opt';
    opt.textContent = this.i18n.t('challengeCreate.richText.optional');
    manualLabel.replaceChildren(manualLabel.ownerDocument.createTextNode(`${label} `), opt);
  }

  private source(): HTMLTextAreaElement {
    return (
      this.element.nativeElement.querySelector<HTMLTextAreaElement>('#rtEditor') ??
      this.element.nativeElement.querySelector<HTMLTextAreaElement>('.rt-doc textarea')!
    );
  }
  private titleInput(): HTMLInputElement | null {
    if (this.titleHidden()) return null;
    return (
      this.element.nativeElement.querySelector<HTMLInputElement>('#tm') ??
      this.element.nativeElement.querySelector<HTMLInputElement>('.rt-title input')
    );
  }
  private manualDescription(): HTMLTextAreaElement {
    return (
      this.element.nativeElement.querySelector<HTMLTextAreaElement>('#dm') ??
      this.element.nativeElement.querySelector<HTMLTextAreaElement>('.rt-manual textarea')!
    );
  }
  private linkBox(): HTMLElement {
    return this.element.nativeElement.querySelector<HTMLElement>('.rt-link')!;
  }
  private linkInput(): HTMLInputElement {
    return (
      this.linkBox().querySelector<HTMLInputElement>('generic-input input') ??
      this.linkBox().querySelector<HTMLInputElement>('input')!
    );
  }

  /** Wraps the selection in a tag; with nothing selected, leaves the caret between the tags. */
  private wrapSelection(open: string, close: string, start: number, end: number): void {
    const selected = this.source().value.slice(start, end);
    this.replaceSelection(
      `${open}${selected}${close}`,
      start,
      end,
      selected ? undefined : open.length,
    );
  }

  /** Replaces a range of the code box; the caret goes after the text, or `caret` characters in. */
  private replaceSelection(text: string, start: number, end: number, caret?: number): void {
    const box = this.source();
    box.focus();
    box.setRangeText(text, start, end, 'end');
    if (caret !== undefined) box.setSelectionRange(start + caret, start + caret);
    this.onEditorInput();
  }

  private updatePreview(title: string, description: string): void {
    this.previewDoc.set(buildPreviewDocument(title, normalizeDescription(description)));
  }

  private resolvedDescriptionLabel(): string {
    return (
      this.descriptionLabel().trim() || this.i18n.t('challengeCreate.richText.descriptionLabel')
    );
  }

  private showCount(): void {
    const count = this.element.nativeElement.querySelector<HTMLElement>('.rt-count');
    if (!count) return;
    const value = this.description().length;
    const counter = `${value}/${DESCRIPTION_HTML_MAX_LENGTH}`;
    const customLabel = this.descriptionLabel().trim();
    const expectedText = `${customLabel || this.resolvedDescriptionLabel()} ${counter}`;
    const hasSrOnly = count.querySelector('.tpi-sr-only') !== null;
    if (count.textContent !== expectedText || hasSrOnly !== Boolean(customLabel)) {
      if (customLabel) {
        // Keep the field name inside the aria-live region without repeating it beside #tdLbl.
        const srLabel = count.ownerDocument.createElement('span');
        srLabel.className = 'tpi-sr-only';
        srLabel.textContent = `${customLabel} `;
        const visibleCount = count.ownerDocument.createElement('span');
        visibleCount.className = 'rt-count-value';
        visibleCount.textContent = counter;
        count.replaceChildren(srLabel, visibleCount);
      } else {
        count.textContent = expectedText;
      }
    }
    count.title = this.i18n.t('challengeCreate.richText.countTitle');
    count.classList.toggle('over', value > DESCRIPTION_HTML_MAX_LENGTH);
  }
}
