import type { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { MAX_CLIPBOARD_FRAME_CODE_POINTS } from '../../editor/clipboard-capture';

/**
 * In-memory clipboard service implementation.
 * Replaces IClipboardService of monaco-vscode-api so that copying and pasting
 * stays purely internal to the assessment workbench in memory.
 * No access to navigator.clipboard, system clipboard, or Electron IPC.
 */
export class InMemoryClipboardService {
  readonly _serviceBrand: undefined;

  private text = '';
  private findText = '';
  private resources: URI[] = [];
  private image = new Uint8Array(0);
  private pasteTriggerHandler: (() => Promise<void> | void) | undefined = undefined;

  /**
   * Truncates text by Unicode code points up to the configured limit.
   */
  private clampText(input: string): string {
    let count = 0;
    let bounded = '';
    for (const codePoint of input) {
      if (count >= MAX_CLIPBOARD_FRAME_CODE_POINTS) {
        break;
      }
      bounded += codePoint;
      count += 1;
    }
    return bounded;
  }

  public setPasteTriggerHandler(handler?: () => Promise<void> | void): void {
    this.pasteTriggerHandler = handler;
  }

  public triggerPaste(): Promise<void> | undefined {
    if (this.pasteTriggerHandler) {
      const result = this.pasteTriggerHandler();
      return result ? Promise.resolve(result) : Promise.resolve();
    }
    return Promise.resolve();
  }

  public writeText(text: string): Promise<void> {
    this.text = this.clampText(text);
    return Promise.resolve();
  }

  public readText(): Promise<string> {
    return Promise.resolve(this.text);
  }

  public readFindText(): Promise<string> {
    return Promise.resolve(this.findText);
  }

  public writeFindText(text: string): Promise<void> {
    this.findText = this.clampText(text);
    return Promise.resolve();
  }

  public writeResources(resources: URI[]): Promise<void> {
    this.resources = [...resources];
    return Promise.resolve();
  }

  public readResources(): Promise<URI[]> {
    return Promise.resolve([...this.resources]);
  }

  public hasResources(): Promise<boolean> {
    return Promise.resolve(this.resources.length > 0);
  }

  public readImage(): Promise<Uint8Array> {
    return Promise.resolve(this.image);
  }

  public clearInternalState(): void {
    this.text = '';
    this.findText = '';
    this.resources = [];
    this.image = new Uint8Array(0);
  }
}

let sharedClipboardInstance: InMemoryClipboardService | undefined;

export function getSharedInMemoryClipboard(): InMemoryClipboardService {
  if (!sharedClipboardInstance) {
    sharedClipboardInstance = new InMemoryClipboardService();
  }
  return sharedClipboardInstance;
}
