// Tabla de datos de la pantalla SQL: filas de una tabla visible o resultado de una prueba. Solo presentación.
import { t } from './i18n';

export type SqlCell = string | number | boolean | null;

/** Qué se sabe de una columna cuando la tabla viene del esquema (el resultado de una consulta no lo trae). */
export interface ColumnMeta {
  readonly type?: string;
  readonly primaryKey?: boolean;
  readonly notNull?: boolean;
  readonly references?: string;
}

const LONG_TEXT = 36;

function element<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  text?: string,
  className?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className !== undefined) node.className = className;
  return node;
}

function badge(text: string, title: string): HTMLElement {
  const node = element('abbr', text, 'sql-badge');
  node.title = title;
  return node;
}

function headerCell(name: string, meta: ColumnMeta | undefined): HTMLElement {
  const cell = element('th');
  cell.scope = 'col';
  cell.append(element('span', name, 'sql-col-name'));
  if (meta === undefined) return cell;
  if (meta.primaryKey === true) cell.append(badge('PK', t('sql.table.pk')));
  if (meta.references !== undefined)
    cell.append(badge('FK', t('sql.table.fk', { ref: meta.references })));
  if (meta.notNull === true) cell.append(badge('NN', t('sql.table.nn')));
  if (meta.type !== undefined) cell.append(element('span', meta.type, 'sql-col-type'));
  return cell;
}

function dataCell(value: SqlCell): HTMLElement {
  if (value === null) return element('td', 'NULL', 'sql-null');
  const text = String(value);
  const cell = element('td', text, typeof value === 'number' ? 'sql-num' : undefined);
  if (text.length > LONG_TEXT) cell.title = text;
  return cell;
}

/** La tabla con cabecera fija, `NULL` atenuado en cursiva, números a la derecha y desborde horizontal controlado. */
export function renderDataTable(
  columns: readonly string[],
  rows: readonly (readonly SqlCell[])[],
  meta: readonly ColumnMeta[] = [],
): HTMLElement {
  const wrap = element('div', undefined, 'sql-grid');
  wrap.tabIndex = 0;
  wrap.setAttribute('role', 'region');
  const table = element('table');
  const head = element('thead');
  const headRow = element('tr');
  columns.forEach((name, index) => {
    headRow.append(headerCell(name, meta[index]));
  });
  head.append(headRow);
  const body = element('tbody');
  rows.forEach((values) => {
    const row = element('tr');
    values.forEach((value) => {
      row.append(dataCell(value));
    });
    body.append(row);
  });
  table.append(head, body);
  wrap.append(table);
  return wrap;
}

/** "Se muestran N de M filas": solo cuando hay recorte. */
export function rowCountNote(shown: number, total: number): string {
  return shown < total ? t('sql.table.rowsShown', { shown, total }) : '';
}

export { element as dom };
