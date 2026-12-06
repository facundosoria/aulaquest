/**
 * Telemetry capture for Monaco editor copy & paste events.
 * Produces frames matching the exact schema and field shapes of agent/vscode-extension/extension.mjs (WBK-004).
 */

export const MAX_CLIPBOARD_FRAME_CODE_POINTS = 64 * 1024;

export interface ZeroBasedPosition {
  readonly line: number;
  readonly character: number;
}

export interface EditorSelectionRange {
  readonly startLine: number;
  readonly startColumn: number;
  readonly endLine: number;
  readonly endColumn: number;
}

export interface EditorCopyCaptureFrame {
  readonly t: 'editor-copy';
  readonly file: string;
  readonly range: EditorSelectionRange;
  readonly text: string;
  readonly truncated: boolean;
  readonly characters: number;
  readonly lines: number;
}

export interface EditorPasteCaptureFrame {
  readonly t: 'editor-paste';
  readonly file: string;
  readonly range: EditorSelectionRange;
  readonly text: string;
  readonly applied: boolean;
  readonly originalBytes: number;
}

export type EditorCaptureFrame = EditorCopyCaptureFrame | EditorPasteCaptureFrame;

export interface CaptureTransport {
  capture(event: unknown): Promise<void>;
}

/**
 * Converts 0-based Monaco / VS Code positions to 1-based capture coordinates.
 */
export function toCaptureRange(
  start: ZeroBasedPosition,
  end: ZeroBasedPosition,
): EditorSelectionRange {
  return {
    startLine: start.line + 1,
    startColumn: start.character + 1,
    endLine: end.line + 1,
    endColumn: end.character + 1,
  };
}

/**
 * Computes the 1-based range that inserted text spans starting from a 0-based position.
 */
export function insertedRange(start: ZeroBasedPosition, text: string): EditorSelectionRange {
  const lines = text.split('\n');
  const startLine = start.line + 1;
  const startColumn = start.character + 1;
  if (lines.length === 1) {
    return {
      startLine,
      startColumn,
      endLine: startLine,
      endColumn: startColumn + (lines[0] ?? '').length,
    };
  }
  const lastLine = lines[lines.length - 1] ?? '';
  return {
    startLine,
    startColumn,
    endLine: startLine + lines.length - 1,
    endColumn: lastLine.length + 1,
  };
}

/**
 * Bounds text without cutting code points (supports surrogate pairs and emojis).
 */
export function boundClipboardText(
  text: string,
  maxCodePoints = MAX_CLIPBOARD_FRAME_CODE_POINTS,
): { readonly text: string; readonly truncated: boolean } {
  let count = 0;
  let bounded = '';
  for (const codePoint of text) {
    if (count >= maxCodePoints) {
      return { text: bounded, truncated: true };
    }
    bounded += codePoint;
    count += 1;
  }
  return { text: bounded, truncated: false };
}

/**
 * Computes UTF-8 byte length across browser and Node environments.
 */
export function computeUtf8Bytes(text: string): number {
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(text).byteLength;
  }
  // Fallback for Node buffer if TextEncoder is unavailable
  return Buffer.byteLength(text, 'utf8');
}

/**
 * Builds an editor-copy capture frame.
 */
export function buildCopyFrame(
  file: string,
  start: ZeroBasedPosition,
  end: ZeroBasedPosition,
  selectedText: string,
): EditorCopyCaptureFrame {
  const bounded = boundClipboardText(selectedText);
  return {
    t: 'editor-copy',
    file,
    range: toCaptureRange(start, end),
    text: bounded.text,
    truncated: bounded.truncated,
    characters: Array.from(selectedText).length,
    lines: selectedText.split('\n').length,
  };
}

/**
 * Builds an editor-paste capture frame.
 */
export function buildPasteFrame(
  file: string,
  range: EditorSelectionRange,
  clipboardText: string,
  applied: boolean,
  appliedText?: string,
): EditorPasteCaptureFrame {
  const textToBound = applied && appliedText !== undefined ? appliedText : clipboardText;
  const bounded = boundClipboardText(textToBound);
  return {
    t: 'editor-paste',
    file,
    range,
    text: bounded.text,
    applied,
    originalBytes: computeUtf8Bytes(clipboardText),
  };
}

/**
 * Manages clipboard telemetry capture and delivery to window.tpi.workbench.capture.
 */
export function createClipboardCapture(transport: CaptureTransport) {
  return {
    async captureCopy(
      file: string,
      start: ZeroBasedPosition,
      end: ZeroBasedPosition,
      text: string,
    ): Promise<void> {
      if (text.length === 0) return;
      const frame = buildCopyFrame(file, start, end, text);
      try {
        await transport.capture(frame);
      } catch {
        // Telemetry capture is best effort and must not disrupt the editor.
      }
    },

    async capturePaste(
      file: string,
      targetRange: EditorSelectionRange,
      clipboardText: string,
      applied: boolean,
      appliedText?: string,
    ): Promise<void> {
      const frame = buildPasteFrame(file, targetRange, clipboardText, applied, appliedText);
      try {
        await transport.capture(frame);
      } catch {
        // Best effort
      }
    },
  };
}
