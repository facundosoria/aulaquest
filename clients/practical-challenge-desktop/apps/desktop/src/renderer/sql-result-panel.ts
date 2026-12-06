// El panel de resultado de la pantalla SQL: línea de estado (la única región aria-live de la pantalla), tabla de
// filas, esqueleto mientras corre y tarjetas de error o de aviso. Solo presentación.
import type { SqlRun } from '@tpi/contracts';
import { t, tn } from './i18n';
import { dom, renderDataTable, rowCountNote } from './sql-data-table';

type SqlError = Extract<SqlRun, { status: 'ERROR' }>['error'];

export type TrialSource = 'local' | 'server';

export interface ResultPanel {
  readonly element: HTMLElement;
  /** La línea de estado: `role=status`, el único anuncio para lectores de pantalla. */
  readonly status: HTMLElement;
  readonly clear: () => void;
  readonly showLoading: () => void;
  readonly showRun: (run: SqlRun, source: TrialSource) => void;
  /** Una tarjeta con título y texto (Docker ausente, 429, 503...). Son funciones para poder volver a escribirlas. */
  readonly showNotice: (title: () => string, text: () => string) => void;
  /** Un aviso en la línea de estado; es una función para volver a escribirlo al cambiar de idioma. */
  readonly say: (text: () => string) => void;
  /**
   * Vuelve a escribir en el idioma actual lo que está a la vista: el título, el último resultado y,
   * si llegó después, el último aviso de la línea de estado.
   */
  readonly relabel: () => void;
}

/** Con una tarjeta en pantalla la línea de estado sigue anunciándose pero no repite el texto a la vista. */
const SR_ONLY = 'sr-only';

const whereOf = (source: TrialSource): string =>
  t(source === 'local' ? 'sql.result.where.local' : 'sql.result.where.server');

/** "N filas · X ms · prueba local · no es la nota oficial." */
export function summarizeRun(run: SqlRun & { status: 'OK' }, source: TrialSource): string {
  const count = tn('sql.result.rows.one', 'sql.result.rows.many', run.row_count);
  const rows = run.truncated ? t('sql.result.truncated', { rows: count }) : count;
  return t('sql.result.summary', { rows, ms: run.duration_ms, where: whereOf(source) });
}

function skeleton(): HTMLElement {
  const block = dom('div', undefined, 'sql-skeleton');
  block.setAttribute('aria-hidden', 'true');
  for (let line = 0; line < 4; line += 1) block.append(dom('span'));
  return block;
}

function errorCard(
  error: SqlError,
  source: TrialSource,
  onGoTo: (position: { line: number; column: number }) => void,
): HTMLElement {
  const card = dom('article', undefined, 'sql-card sql-card--error');
  card.append(
    dom('h4', t(`sql.result.error.${error.kind}`)),
    dom('p', error.message),
    dom('p', `${error.code} · ${whereOf(source)}`, 'sql-muted sql-card-code'),
  );
  const { position } = error;
  if (position !== undefined) {
    const where = t('sql.result.position', { line: position.line, column: position.column });
    const go = dom('button', t('sql.result.goTo'), 'btn btn--small');
    go.type = 'button';
    go.setAttribute('aria-label', t('sql.result.goToLabel', { line: position.line }));
    go.addEventListener('click', () => {
      onGoTo(position);
    });
    card.append(dom('p', where, 'sql-card-where'), go);
  }
  return card;
}

export function createResultPanel(
  onGoTo: (position: { line: number; column: number }) => void,
): ResultPanel {
  const element = dom('section', undefined, 'sql-result');
  element.setAttribute('aria-labelledby', 'sql-result-title');
  const title = dom('h3');
  title.id = 'sql-result-title';
  const status = dom('p', undefined, 'sql-status');
  status.setAttribute('role', 'status');
  const head = dom('header', undefined, 'sql-result-head');
  head.append(title, status);
  const body = dom('div', undefined, 'sql-result-body');
  element.append(head, body);

  const visibleStatus = (visible: boolean): void => {
    status.classList.toggle(SR_ONLY, !visible);
  };

  // Lo que se ve en el cuerpo, como una función: al cambiar de idioma se vuelve a dibujar tal cual.
  let draw: () => void = () => {
    body.replaceChildren(dom('p', t('sql.result.empty'), 'sql-empty'));
  };
  // El último aviso de `say`, si nada se dibujó después: un cambio de idioma lo repone sobre el resultado.
  let said: (() => string) | undefined;
  const show = (next: () => void): void => {
    said = undefined;
    draw = next;
    draw();
  };
  const sayNow = (text: () => string): void => {
    // Un aviso suelto (guardado, conflicto...) sí se ve: la tarjeta, si la hay, lo dice por separado.
    if (body.querySelector('.sql-card') === null) visibleStatus(true);
    status.textContent = text();
  };

  function showOk(run: SqlRun & { status: 'OK' }, source: TrialSource): void {
    visibleStatus(true);
    status.textContent = summarizeRun(run, source);
    if (run.rows.length === 0) {
      body.replaceChildren(dom('p', t('sql.result.noRows'), 'sql-empty'));
      return;
    }
    const note = rowCountNote(run.rows.length, run.row_count);
    body.replaceChildren(renderDataTable(run.columns, run.rows));
    if (note !== '' && run.truncated) body.append(dom('p', note, 'sql-muted'));
  }

  title.textContent = t('sql.result.title');
  draw();
  return {
    element,
    status,
    clear: () => {
      show(() => {
        body.replaceChildren();
      });
    },
    showLoading: () => {
      show(() => {
        visibleStatus(true);
        body.replaceChildren(skeleton());
      });
    },
    showRun: (run, source) => {
      show(() => {
        if (run.status === 'OK') {
          showOk(run, source);
          return;
        }
        visibleStatus(false);
        status.textContent = `${run.error.code}: ${run.error.message} (${whereOf(source)})`;
        body.replaceChildren(errorCard(run.error, source, onGoTo));
      });
    },
    showNotice: (heading, text) => {
      show(() => {
        visibleStatus(false);
        const card = dom('article', undefined, 'sql-card');
        card.append(dom('h4', heading()), dom('p', text()));
        body.replaceChildren(card);
      });
    },
    say: (text) => {
      said = text;
      sayNow(text);
    },
    relabel: () => {
      title.textContent = t('sql.result.title');
      draw();
      if (said !== undefined) sayNow(said);
    },
  };
}
