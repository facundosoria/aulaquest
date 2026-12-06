import '@xterm/xterm/css/xterm.css';
import type { ITerminalOptions, Terminal } from '@xterm/xterm';
import type { TpiApi } from '../../../../shared/ipc';
import { TerminalViewController } from '../../terminal/terminal-view-controller';

export interface CreateTerminalViewOptions {
  readonly api: TpiApi;
  readonly terminalFactory?: ((options: ITerminalOptions) => Terminal) | undefined;
  readonly document?: Document | undefined;
}

export interface TerminalViewInstance {
  readonly element: HTMLElement;
  /** Opens xterm: call it once `element` is attached, because xterm measures its container. */
  readonly mount: () => void;
  readonly focus: () => void;
  readonly dispose: () => void;
}

/**
 * The bounded terminal as a view of the workbench panel. It only wraps the controller in a sized
 * element; the commands it accepts and how they run stay in the controller and the main process.
 */
export function createTerminalView(options: CreateTerminalViewOptions): TerminalViewInstance {
  const doc = options.document ?? document;
  const element = doc.createElement('div');
  element.className = 'tpi-terminal-view';
  element.style.flex = '1 1 auto';
  element.style.minWidth = '0';
  element.style.height = '100%';
  element.style.boxSizing = 'border-box';
  // Keeps the text off the left edge of the panel; `fit()` discounts it.
  element.style.paddingLeft = '12px';
  const controller = new TerminalViewController({
    api: options.api,
    container: element,
    ...(options.terminalFactory === undefined ? {} : { terminalFactory: options.terminalFactory }),
  });
  let observer: ResizeObserver | undefined;
  return {
    element,
    mount: () => {
      controller.mount();
      controller.fit();
      if (typeof ResizeObserver === 'undefined') return;
      observer = new ResizeObserver(() => {
        controller.fit();
      });
      observer.observe(element);
    },
    focus: () => {
      controller.focus();
    },
    dispose: () => {
      observer?.disconnect();
      controller.dispose();
    },
  };
}
