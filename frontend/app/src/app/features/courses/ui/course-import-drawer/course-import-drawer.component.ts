import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericIcon,
  GenericImportButton,
  GenericModal,
  GenericStep,
  GenericStepper,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CONTENT_FILE_ACCEPT, formatFileSize } from '../../data-access/course-content.models';
import {
  CourseImportAssetsService,
  CourseImportLanguage,
} from '../../data-access/course-import/course-import-assets.service';
import type { CourseImportKeyLanguage } from '../../data-access/course-import/course-import.aliases';
import {
  ImportFilePlace,
  ImportFilesPlan,
  importPlaceText,
  importPlacesOf,
  planImportFiles,
} from '../../data-access/course-import/course-import.files';
import { parseCourseImport } from '../../data-access/course-import/course-import.parser';
import {
  CourseImportDocument,
  CourseImportParseResult,
  courseImportIssueKey,
} from '../../data-access/course-import/course-import.schema';

/**
 * Steps in the order the teacher follows: ask an AI with the prompt and the template, load the
 * result, then deliver the files the document declares as pending (optional).
 */
const STEP_IDS = ['guide', 'json', 'files'] as const;
type DrawerStep = (typeof STEP_IDS)[number];
/** The two read-and-edit viewers. */
type EditableViewer = 'prompt' | 'template';

/** One row of the error list: the path the teacher wrote and the translated problem. */
interface IssueRow {
  /** Where in the document the problem is; empty when it is the document as a whole. */
  readonly path: string;
  readonly message: string;
  /** Position of the problem in the text, when the parser knows it (invalid JSON). */
  readonly line?: number;
  readonly column?: number;
}

/** A declared file in the preview: its name, and where it goes in words. */
interface FileRow {
  readonly name: string;
  readonly place: string;
}

/** The file preview as the template shows it: names, and the translated reason of each rejection. */
interface FileRows {
  /** Pending files the document declares, matched or not. */
  readonly declared: number;
  readonly matched: readonly FileRow[];
  readonly missing: readonly FileRow[];
  readonly extra: readonly string[];
  readonly rejected: readonly { readonly name: string; readonly reason: string }[];
}

/** 1-based line and column of a character offset. */
function positionOf(text: string, offset: number): { line: number; column: number } {
  const before = text.slice(0, offset);
  const line = before.split('\n').length;
  return { line, column: offset - (before.lastIndexOf('\n') + 1) + 1 };
}

/** Two picks of the same file are one file: same name, size and modification time. */
function fileKey(file: File): string {
  return `${file.name}|${file.size}|${file.lastModified}`;
}

/** Name the template gets when the browser downloads it. */
const TEMPLATE_FILE_NAME = 'plantilla-curso.json';
/** Name the prompt and the template get together when the browser downloads them. */
const GUIDE_FILE_NAME = 'prompt-y-plantilla-curso.md';

/**
 * Drawer to create a whole course from one JSON document, as a three-step flow: (1) copy the prompt
 * and the template for an AI assistant, (2) paste or pick the JSON and review it (nothing is created
 * here), (3) optionally deliver the files the document declares as pending. Steps are free to visit
 * in any order, because a teacher may already hold a JSON.
 */
@Component({
  selector: 'app-course-import-drawer',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericIcon,
    GenericImportButton,
    GenericModal,
    GenericStepper,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './course-import-drawer.component.html',
  styleUrl: './course-import-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseImportDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly assets = inject(CourseImportAssetsService);
  private readonly document = inject(DOCUMENT);

  readonly open = input(false);
  readonly openChange = output<boolean>();
  readonly apply = output<CourseImportDocument>();
  /** Language of the keys of the applied document, sent just before `apply` so the form can name paths. */
  readonly applyLanguages = output<Readonly<Record<string, CourseImportKeyLanguage>>>();
  /** Files delivered with the document, sent just before `apply`; they are uploaded once the import stops. */
  readonly applyFiles = output<readonly File[]>();

  /** Index into STEP_IDS of the visible step. */
  readonly currentStep = signal(0);
  /** Viewers the teacher already confirmed they want to edit. */
  private readonly unlockedViewers = signal<ReadonlySet<EditableViewer>>(new Set());
  readonly editConfirmOpen = signal(false);
  private readonly pendingViewer = signal<EditableViewer | null>(null);
  readonly editConfirmTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`courses.import.ui.${this.pendingViewer() ?? 'prompt'}.editTitle`);
  });
  readonly editConfirmMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`courses.import.ui.${this.pendingViewer() ?? 'prompt'}.editWarning`);
  });
  readonly activeStep = computed<DrawerStep>(() => STEP_IDS[this.currentStep()]);
  readonly isFirstStep = computed(() => this.currentStep() === 0);
  readonly isLastStep = computed(() => this.currentStep() === STEP_IDS.length - 1);
  readonly rawJson = signal('');
  readonly fileName = signal('');
  readonly result = signal<CourseImportParseResult | null>(null);
  /** Set when the picked file cannot be read: the browser refused it, not the document. */
  readonly readError = signal('');
  /** Text the guide says after a copy or a download. Also read by screen readers. */
  readonly feedback = signal('');
  /** Prompt shown read-only in the guide; empty until the step is first opened. */
  readonly promptText = signal('');
  /** The prompt as the server shipped it, to restore it after the teacher edited it. */
  private readonly promptOriginal = signal('');
  readonly promptEdited = computed(() => this.promptText() !== this.promptOriginal());
  private promptLang: CourseImportLanguage | null = null;
  /** Template shown read-only in the guide; empty until the step is first opened. */
  readonly templateText = signal('');
  private readonly templateOriginal = signal('');
  readonly templateEdited = computed(() => this.templateText() !== this.templateOriginal());
  private templateLang: CourseImportLanguage | null = null;
  /** Text the picked file held; a review of any other text is a review of pasted or edited text. */
  private fileText = '';
  /** Files delivered for the document's pending files, in the order they were picked. */
  readonly files = signal<readonly File[]>([]);
  /** Types the file picker offers: the ones the content upload accepts. */
  readonly acceptFiles = CONTENT_FILE_ACCEPT;

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return STEP_IDS.map(id => ({ id, label: this.i18n.t(`courses.import.ui.steps.${id}`) }));
  });

  /** The assets ship in es, en and pt; any other language gets Spanish. */
  private readonly assetLang = computed<CourseImportLanguage>(() => {
    const lang = this.i18n.lang();
    return lang === 'en' || lang === 'pt' ? lang : 'es';
  });

  readonly canApply = computed(() => this.result()?.ok === true);

  /** The reviewed document has a practical, which the Motor creates only once GitHub is linked. */
  readonly hasPractical = computed(() =>
    (this.result()?.document?.units ?? []).some(unit =>
      unit.challenges.some(challenge => challenge.type === 'PRACTICAL'),
    ),
  );

  /** How the delivered files fit the reviewed document; null while there is no valid document. */
  readonly filePlan = computed<ImportFilesPlan | null>(() => {
    const document = this.result()?.document;
    return this.canApply() && document ? planImportFiles(document, this.files()) : null;
  });

  readonly fileRows = computed<FileRows | null>(() => {
    this.i18n.lang();
    const plan = this.filePlan();
    if (!plan) return null;
    const document = this.result()?.document;
    const places = document ? importPlacesOf(document) : new Map<string, ImportFilePlace>();
    const placeOf = (sectionRef: string): string =>
      importPlaceText(places.get(sectionRef), (key, params) => this.i18n.t(key, params));
    return {
      declared: plan.matched.length + plan.missing.length,
      matched: plan.matched.map(match => ({
        name: match.file.name,
        place: placeOf(match.sectionRef),
      })),
      missing: plan.missing.map(item => ({
        name: item.pending.name,
        place: placeOf(item.sectionRef),
      })),
      extra: plan.extra.map(file => file.name),
      rejected: plan.rejected.map(item => ({
        name: item.file.name,
        reason: this.i18n.t(`courses.import.ui.files.reason.${item.reason}`),
      })),
    };
  });

  /** Issues listed at most; a document with many broken units would otherwise flood the drawer. */
  private static readonly MAX_ISSUE_ROWS = 50;

  private readonly allErrorRows = computed<IssueRow[]>(() => {
    this.i18n.lang();
    return (this.result()?.errors ?? []).map(issue => {
      const line = issue.params?.['line'];
      const column = issue.params?.['column'];
      return {
        path: issue.path,
        message: this.i18n.t(courseImportIssueKey(issue.code, issue.params), issue.params),
        ...(typeof line === 'number' && typeof column === 'number' ? { line, column } : {}),
      };
    });
  });

  readonly errorRows = computed<IssueRow[]>(() =>
    this.allErrorRows().slice(0, CourseImportDrawerComponent.MAX_ISSUE_ROWS),
  );

  /** Issues not listed because of the cap. */
  readonly hiddenErrorCount = computed(() => this.allErrorRows().length - this.errorRows().length);

  readonly warningRows = computed<string[]>(() => {
    this.i18n.lang();
    return (this.result()?.warnings ?? []).map(issue =>
      this.i18n.t(courseImportIssueKey(issue.code, issue.params), issue.params),
    );
  });

  constructor() {
    // The drawer stays mounted while closed: read the preview of the step shown whenever it opens.
    effect(() => {
      if (this.open()) untracked(() => this.enterStep());
    });
  }

  /** Line and column of the caret in the JSON field, so the teacher can find a reported position. */
  readonly cursor = signal({ line: 1, column: 1 });

  /** Follows the caret of the JSON field (keyboard, mouse and typing all bubble up to it). */
  updateCursor(event: Event): void {
    const field = event.target;
    if (!(field instanceof HTMLTextAreaElement)) return;
    this.cursor.set(positionOf(field.value, field.selectionStart));
  }

  /**
   * Puts the caret on the reported line and selects it, scrolling the field so it is in view. The
   * field has no line numbers, so this is how the teacher gets from "line 199" to the text.
   */
  goToPosition(line: number, column: number): void {
    const field = this.document.querySelector<HTMLTextAreaElement>('#importJson textarea');
    if (!field) return;
    const lines = field.value.split('\n');
    const index = Math.min(Math.max(line, 1), lines.length) - 1;
    const start = lines.slice(0, index).reduce((offset, text) => offset + text.length + 1, 0);
    const caret = start + Math.min(Math.max(column - 1, 0), lines[index].length);
    field.focus();
    field.setSelectionRange(start, start + lines[index].length);
    const lineHeight = parseFloat(getComputedStyle(field).lineHeight) || 20;
    field.scrollTop = Math.max(0, index * lineHeight - field.clientHeight / 2);
    this.cursor.set(positionOf(field.value, caret));
  }

  onJsonChange(value: string): void {
    this.rawJson.set(value);
    this.result.set(null);
    this.readError.set('');
    if (value === '') {
      this.fileName.set('');
      this.fileText = '';
    }
  }

  async onFilesSelected(files: FileList | File[]): Promise<void> {
    const file = files[0];
    if (!file) return;
    this.fileName.set(file.name);
    try {
      const text = await file.text();
      this.fileText = text;
      this.rawJson.set(text);
    } catch {
      // The file can vanish or lose its permission after being picked: say so, do not throw.
      this.fileText = '';
      this.rawJson.set('');
      this.result.set(null);
      this.readError.set(this.i18n.t('courses.import.ui.load.unreadableFile'));
      return;
    }
    this.review();
  }

  /**
   * Reads the text as a course document. Nothing is created or applied here. The header keeps the
   * file name only while the text is still the picked file's; other text was pasted or edited.
   */
  review(): void {
    this.readError.set('');
    if (!this.fileName() || this.rawJson() !== this.fileText) {
      this.fileName.set(this.i18n.t('courses.import.ui.load.pastedText'));
    }
    this.result.set(parseCourseImport(this.rawJson()));
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    const file = event.dataTransfer?.files[0];
    if (file) void this.onFilesSelected([file]);
  }

  /** Adds the picked files to the delivered ones; a file already listed is not listed twice. */
  onFilesPicked(picked: FileList | File[]): void {
    const known = new Set(this.files().map(fileKey));
    const added = Array.from(picked).filter(file => {
      const key = fileKey(file);
      if (known.has(key)) return false;
      known.add(key);
      return true;
    });
    this.files.update(list => [...list, ...added]);
  }

  onFilesDrop(event: DragEvent): void {
    event.preventDefault();
    const dropped = event.dataTransfer?.files;
    if (dropped?.length) this.onFilesPicked(dropped);
  }

  removeFile(index: number): void {
    this.files.update(list => list.filter((_, position) => position !== index));
  }

  /** Size of a delivered file in the list, in the same format the content pages use. */
  formatSize(bytes: number): string {
    return formatFileSize(bytes);
  }

  applyImport(): void {
    const parsed = this.result();
    if (!parsed?.ok || !parsed.document) return;
    this.applyLanguages.emit(parsed.keyLanguages ?? {});
    this.applyFiles.emit(this.files());
    this.apply.emit(parsed.document);
    this.openChange.emit(false);
  }

  /** Stepper click: every step is reachable. */
  onStepClick(event: { index: number }): void {
    this.goToStep(event.index);
  }

  goToStep(index: number): void {
    if (index < 0 || index >= STEP_IDS.length) return;
    this.currentStep.set(index);
    this.enterStep();
  }

  nextStep(): void {
    this.goToStep(this.currentStep() + 1);
  }

  previousStep(): void {
    this.goToStep(this.currentStep() - 1);
  }

  /** Clears the last copy/download message and loads the texts the new step shows. */
  private enterStep(): void {
    this.feedback.set('');
    if (this.activeStep() === 'guide') {
      void this.loadPromptPreview();
      void this.loadTemplatePreview();
    }
  }

  /** Reads the prompt once per language so the guide can show it before it is copied. */
  private async loadPromptPreview(): Promise<void> {
    const lang = this.assetLang();
    if (this.promptLang === lang) return;
    this.promptLang = lang;
    const prompt = await this.readAsset(() => firstValueFrom(this.assets.prompt(lang)));
    if (prompt === null) {
      this.promptLang = null;
      return this.failAsset();
    }
    this.promptOriginal.set(prompt);
    this.promptText.set(prompt);
  }

  /** Reads the template once per language so the guide can show it before it is downloaded. */
  private async loadTemplatePreview(): Promise<void> {
    const lang = this.assetLang();
    if (this.templateLang === lang) return;
    this.templateLang = lang;
    const template = await this.readAsset(() => firstValueFrom(this.assets.template(lang)));
    if (template === null) {
      this.templateLang = null;
      return this.failAsset();
    }
    this.templateOriginal.set(template);
    this.templateText.set(template);
  }

  /** The teacher typed in the prompt viewer. */
  onPromptEdit(value: string): void {
    this.promptText.set(value);
  }

  /** The teacher typed in the template viewer. */
  onTemplateEdit(value: string): void {
    this.templateText.set(value);
  }

  restorePrompt(): void {
    this.promptText.set(this.promptOriginal());
  }

  restoreTemplate(): void {
    this.templateText.set(this.templateOriginal());
  }

  /**
   * First attempt to write in a viewer: the edit is held back and the teacher is asked to confirm,
   * because a changed prompt or template can make the AI answer wrongly. Once confirmed, that viewer
   * stays editable. Reading, selecting and scrolling are never blocked.
   */
  guardEdit(event: Event, viewer: EditableViewer): void {
    if (this.unlockedViewers().has(viewer)) return;
    event.preventDefault();
    this.pendingViewer.set(viewer);
    this.editConfirmOpen.set(true);
  }

  confirmEdit(): void {
    const viewer = this.pendingViewer();
    if (!viewer) return;
    this.unlockedViewers.update(set => new Set(set).add(viewer));
    this.editConfirmOpen.set(false);
    window.setTimeout(
      () => this.document.querySelector<HTMLTextAreaElement>(`#${viewer}Viewer textarea`)?.focus(),
      0,
    );
  }

  cancelEdit(): void {
    this.editConfirmOpen.set(false);
  }

  close(): void {
    this.openChange.emit(false);
  }

  async copyPrompt(): Promise<void> {
    const prompt = await this.currentPrompt();
    if (prompt === null) return this.failAsset();
    const copied = await this.copyText(prompt);
    this.feedback.set(
      this.i18n.t(copied ? 'courses.import.ui.ai.copied' : 'courses.import.ui.ai.copyFailed'),
    );
  }

  async copyTemplate(): Promise<void> {
    const template = await this.currentTemplate();
    if (template === null) return this.failAsset();
    const copied = await this.copyText(template);
    this.feedback.set(
      this.i18n.t(copied ? 'courses.import.ui.ai.copied' : 'courses.import.ui.ai.copyFailed'),
    );
  }

  async downloadTemplate(): Promise<void> {
    const template = await this.currentTemplate();
    if (template === null) return this.failAsset();
    this.download(TEMPLATE_FILE_NAME, template, 'application/json');
    this.feedback.set(this.i18n.t('courses.import.ui.ai.downloaded'));
  }

  /** Copies the prompt and the template as one text: the prompt, then the template in a JSON block. */
  async copyGuide(): Promise<void> {
    const guide = await this.guideText();
    if (guide === null) return this.failAsset();
    const copied = await this.copyText(guide);
    this.feedback.set(
      this.i18n.t(copied ? 'courses.import.ui.ai.copied' : 'courses.import.ui.ai.copyFailed'),
    );
  }

  /** Downloads the same text `copyGuide` copies, as one file. */
  async downloadGuide(): Promise<void> {
    const guide = await this.guideText();
    if (guide === null) return this.failAsset();
    this.download(GUIDE_FILE_NAME, guide, 'text/markdown');
    this.feedback.set(this.i18n.t('courses.import.ui.ai.downloaded'));
  }

  /** The prompt as the teacher sees it, edits included; read from the server when the viewer is empty. */
  private async currentPrompt(): Promise<string | null> {
    return (
      this.promptText() ||
      (await this.readAsset(() => firstValueFrom(this.assets.prompt(this.assetLang()))))
    );
  }

  /** The template as the teacher sees it, edits included; read from the server when the viewer is empty. */
  private async currentTemplate(): Promise<string | null> {
    return (
      this.templateText() ||
      (await this.readAsset(() => firstValueFrom(this.assets.template(this.assetLang()))))
    );
  }

  /** The prompt, a blank line, and the template in a ```json block. Null when an asset cannot be read. */
  private async guideText(): Promise<string | null> {
    const prompt = await this.currentPrompt();
    if (prompt === null) return null;
    const template = await this.currentTemplate();
    if (template === null) return null;
    return `${prompt.trimEnd()}\n\n\`\`\`json\n${template.trimEnd()}\n\`\`\`\n`;
  }

  /** Reads an asset; null when it cannot be read, so the caller says so on screen. */
  private async readAsset(read: () => Promise<string>): Promise<string | null> {
    try {
      return await read();
    } catch {
      return null;
    }
  }

  private failAsset(): void {
    this.feedback.set(this.i18n.t('courses.import.ui.ai.assetError'));
  }

  /** Clipboard first; a hidden textarea and `execCommand` when the browser refuses the clipboard. */
  private async copyText(text: string): Promise<boolean> {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      const textarea = this.document.createElement('textarea');
      textarea.value = text;
      this.document.body.appendChild(textarea);
      textarea.select();
      const copied = this.document.execCommand('copy');
      textarea.remove();
      return copied;
    }
  }

  private download(name: string, text: string, type: string): void {
    const link = this.document.createElement('a');
    link.href = URL.createObjectURL(new Blob([text], { type }));
    link.download = name;
    this.document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(link.href), 1000);
  }
}
