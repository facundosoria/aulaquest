import { boundClipboardText } from './clipboard-capture';

export interface InsertionFrame {
  readonly t: 'editor-insertion';
  readonly file: string;
  readonly text: string;
  readonly insertedChars: number;
  readonly insertedLines: number;
}

export interface ModelChange {
  readonly changes: readonly {
    readonly text: string;
    readonly rangeOffset: number;
    readonly rangeLength: number;
  }[];
  readonly isUndoing: boolean;
  readonly isRedoing: boolean;
  readonly isFlush: boolean;
}

export interface InsertionModel {
  readonly uri: { readonly scheme: string; readonly path: string };
  getValue(): string;
  isAttachedToEditor(): boolean;
  onDidChangeContent(listener: (event: ModelChange) => void): { dispose(): void };
}

export interface InsertionCaptureOptions {
  readonly relativeFile: (model: InsertionModel) => string | undefined;
  readonly clipboardText: () => Promise<string>;
  readonly capture: (frame: InsertionFrame) => Promise<void>;
}

/** Observe only edits to attached workspace models; disk refreshes and undo/redo are excluded. */
export function observeEditorInsertion(
  model: InsertionModel,
  options: InsertionCaptureOptions,
): () => void {
  let before = model.getValue();
  const subscription = model.onDidChangeContent((event) => {
    const previous = before;
    before = model.getValue();
    if (event.isUndoing || event.isRedoing || event.isFlush || !model.isAttachedToEditor()) return;
    const file = options.relativeFile(model);
    if (file === undefined) return;
    for (const change of event.changes) {
      const insertedChars = Array.from(change.text).length;
      if (insertedChars < 100) continue;
      const replaced = previous.slice(change.rangeOffset, change.rangeOffset + change.rangeLength);
      if (replaced !== '' && change.text.replace(/\s+/g, '') === replaced.replace(/\s+/g, '')) {
        continue;
      }
      const frame: InsertionFrame = {
        t: 'editor-insertion',
        file,
        text: boundClipboardText(change.text).text,
        insertedChars,
        insertedLines: change.text.split('\n').length,
      };
      void options
        .clipboardText()
        .then((clipboard) => {
          // The workbench paste guard records this edit as EDITOR_PASTE.
          if (clipboard === change.text) return;
          return options.capture(frame);
        })
        .catch(() => {
          // Capture is best effort and must never interrupt editing.
        });
    }
  });
  return () => {
    subscription.dispose();
  };
}
