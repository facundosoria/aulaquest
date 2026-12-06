// Los dos paneles de decisión de la pantalla SQL: la confirmación de la entrega y el conflicto de guardado.
// Son secciones dentro de la pantalla (no `window.confirm`): se leen, se recorren con teclado y devuelven el foco.
import { t } from './i18n';
import { dom } from './sql-data-table';

export interface DeliveryConfirmation {
  readonly element: HTMLElement;
  /** El resumen y la etiqueta son funciones: al cambiar de idioma con el panel abierto se vuelven a pedir. */
  readonly open: (summary: () => string, confirmLabel: () => string) => void;
  readonly close: () => void;
  /** Vuelve a escribir los textos en el idioma actual. */
  readonly relabel: () => void;
}

/** Entregar es irreversible: dice qué se corrige y recién después, con un segundo paso, se entrega. */
export function createDeliveryConfirmation(
  rule: () => string,
  onConfirm: () => void,
  onCancel: () => void,
): DeliveryConfirmation {
  const element = dom('section', undefined, 'sql-card sql-confirm');
  element.hidden = true;
  element.setAttribute('role', 'group');
  element.setAttribute('aria-labelledby', 'sql-confirm-title');
  const title = dom('h3');
  title.id = 'sql-confirm-title';
  const summary = dom('p');
  const yes = dom('button', undefined, 'btn btn--primary');
  yes.type = 'button';
  const no = dom('button', undefined, 'btn btn--ghost');
  no.type = 'button';
  const ruleText = dom('p', undefined, 'sql-muted');
  const actions = dom('div', undefined, 'sql-card-actions');
  actions.append(yes, no);
  element.append(title, summary, ruleText, actions);

  let shown: { summary: () => string; label: () => string } | undefined;
  const relabel = (): void => {
    title.textContent = t('sql.confirm.title');
    no.textContent = t('sql.confirm.cancel');
    ruleText.textContent = rule();
    summary.textContent = shown?.summary() ?? '';
    yes.textContent = shown?.label() ?? t('sql.confirm.submit');
  };
  relabel();

  const close = (): void => {
    element.hidden = true;
    shown = undefined;
  };
  yes.addEventListener('click', () => {
    close();
    onConfirm();
  });
  no.addEventListener('click', () => {
    close();
    onCancel();
  });
  element.addEventListener('keydown', (event) => {
    if (event.key !== 'Escape') return;
    event.stopPropagation();
    close();
    onCancel();
  });
  return {
    element,
    open: (text, label) => {
      shown = { summary: text, label };
      relabel();
      element.hidden = false;
      yes.focus();
    },
    close,
    relabel,
  };
}

export interface ConflictCard {
  readonly element: HTMLElement;
  readonly show: (mine: string, remote: string | undefined) => void;
  readonly hide: () => void;
  readonly buttons: readonly HTMLButtonElement[];
  /** Vuelve a escribir los textos en el idioma actual. */
  readonly relabel: () => void;
}

function side(heading: string, text: string): HTMLElement {
  const column = dom('div', undefined, 'sql-conflict-side');
  const pre = dom('pre');
  pre.tabIndex = 0;
  pre.append(dom('code', text));
  column.append(dom('h4', heading), pre);
  return column;
}

/** Conflicto de guardado: los dos textos lado a lado y las dos salidas. Nunca se sobrescribe nada en silencio. */
export function createConflictCard(
  keepMine: HTMLButtonElement,
  takeRemote: HTMLButtonElement,
): ConflictCard {
  const element = dom('section', undefined, 'sql-card sql-card--warn sql-conflict');
  element.hidden = true;
  element.tabIndex = -1;
  const title = dom('h3');
  const lead = dom('p');
  const compare = dom('div', undefined, 'sql-conflict-compare');
  const actions = dom('div', undefined, 'sql-card-actions');
  actions.append(keepMine, takeRemote);
  element.append(title, lead, compare, actions);

  let texts: { mine: string; remote: string | undefined } | undefined;
  const relabel = (): void => {
    title.textContent = t('sql.conflict.title');
    lead.textContent = t('sql.conflict.text');
    if (texts === undefined) return;
    const { mine, remote } = texts;
    compare.replaceChildren(
      side(t('sql.conflict.mine'), mine),
      remote === undefined
        ? (() => {
            const column = dom('div', undefined, 'sql-conflict-side');
            column.append(
              dom('h4', t('sql.conflict.remote')),
              dom('p', t('sql.conflict.remoteUnknown'), 'sql-muted'),
            );
            return column;
          })()
        : side(t('sql.conflict.remote'), remote),
    );
  };
  relabel();
  return {
    element,
    buttons: [keepMine, takeRemote],
    show: (mine, remote) => {
      texts = { mine, remote };
      relabel();
      element.hidden = false;
      element.focus();
    },
    hide: () => {
      element.hidden = true;
      texts = undefined;
    },
    relabel,
  };
}
