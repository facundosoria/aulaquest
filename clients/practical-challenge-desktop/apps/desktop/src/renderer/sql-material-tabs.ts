// El material del ejercicio en pestañas (Enunciado · Tablas · Relaciones · Esquema) con el patrón ARIA de pestañas.
import type { SqlGitAttemptView } from '@tpi/contracts';
import { t } from './i18n';
import { dom, renderDataTable, rowCountNote, type ColumnMeta } from './sql-data-table';
import { buildRelationModel, renderRelations } from './sql-relations';

type VisibleTable = SqlGitAttemptView['visible_tables'][number];

export interface Tab {
  readonly id: string;
  readonly label: string;
  readonly panel: HTMLElement;
}

export interface MaterialTabs {
  readonly element: HTMLElement;
  /** Activa la pestaña `index` y, si `focus`, le deja el foco. */
  readonly select: (index: number, focus?: boolean) => void;
  /** La pestaña activa: se conserva al volver a armar las pestañas en otro idioma. */
  readonly selected: () => number;
}

function columnMeta(table: VisibleTable): ColumnMeta[] {
  return table.columns.map((column) => ({
    type: column.type,
    primaryKey: column.primary_key,
    notNull: !column.nullable,
    ...(column.references === null
      ? {}
      : { references: `${column.references.table}.${column.references.column}` }),
  }));
}

function tableBlock(table: VisibleTable): HTMLElement {
  const block = dom('article', undefined, 'sql-table-block');
  const note = rowCountNote(table.rows.length, table.row_count);
  block.append(
    dom('h4', table.name),
    renderDataTable(
      table.columns.map((column) => column.name),
      table.rows,
      columnMeta(table),
    ),
  );
  if (note !== '') block.append(dom('p', note, 'sql-muted'));
  return block;
}

/** Un bloque de código con su botón de copiar: el portapapeles falla en silencio si el sistema no lo permite. */
function codeBlock(title: string, code: string, label: string): HTMLElement {
  const block = dom('section', undefined, 'sql-code-block');
  const head = dom('div', undefined, 'sql-code-head');
  const copy = dom('button', t('action.copy'), 'btn btn--ghost btn--small');
  copy.type = 'button';
  copy.setAttribute('aria-label', t('sql.code.copyLabel', { what: label }));
  copy.addEventListener('click', () => {
    void navigator.clipboard
      .writeText(code)
      .then(() => {
        copy.textContent = t('action.copied');
      })
      .catch(() => {
        copy.textContent = t('sql.code.copyFailed');
      });
  });
  head.append(dom('h4', title), copy);
  const pre = dom('pre');
  pre.append(dom('code', code));
  pre.tabIndex = 0;
  block.append(head, pre);
  return block;
}

/** El enunciado conserva los párrafos del texto, pero nunca se interpreta como HTML. */
function statementPanel(view: SqlGitAttemptView): HTMLElement {
  const panel = dom('div');
  view.statement
    .split(/\n{2,}/)
    .filter((paragraph) => paragraph.trim() !== '')
    .forEach((paragraph) => {
      panel.append(dom('p', paragraph));
    });
  panel.append(dom('p', t('sql.statement.note', { kind: view.kind }), 'sql-muted'));
  return panel;
}

function tablesPanel(view: SqlGitAttemptView): HTMLElement {
  const panel = dom('div');
  if (view.visible_tables.length === 0) {
    panel.append(dom('p', t('sql.tables.none'), 'sql-muted'));
  }
  view.visible_tables.forEach((table) => {
    panel.append(tableBlock(table));
  });
  return panel;
}

export function buildTabs(view: SqlGitAttemptView): Tab[] {
  const relations = dom('div');
  relations.append(renderRelations(buildRelationModel(view.visible_tables), 'sql-relations'));
  const schema = dom('div');
  schema.append(
    codeBlock(t('sql.code.schema'), view.schema, t('sql.code.schemaLabel')),
    codeBlock(t('sql.code.data'), view.visible_dataset.seed, t('sql.code.dataLabel')),
  );
  return [
    { id: 'statement', label: t('sql.tab.statement'), panel: statementPanel(view) },
    { id: 'tables', label: t('sql.tab.tables'), panel: tablesPanel(view) },
    { id: 'relations', label: t('sql.tab.relations'), panel: relations },
    { id: 'schema', label: t('sql.tab.schema'), panel: schema },
  ];
}

/** Flechas, Inicio y Fin mueven entre pestañas; solo la activa está en el orden de tabulación. */
export function createMaterialTabs(tabs: readonly Tab[]): MaterialTabs {
  const root = dom('div', undefined, 'sql-tabs');
  const list = dom('div', undefined, 'sql-tablist');
  list.setAttribute('role', 'tablist');
  list.setAttribute('aria-label', t('sql.material.label'));
  const buttons = tabs.map((tab) => {
    const button = dom('button', tab.label, 'sql-tab');
    button.type = 'button';
    button.id = `sql-tab-${tab.id}`;
    button.setAttribute('role', 'tab');
    button.setAttribute('aria-controls', `sql-panel-${tab.id}`);
    tab.panel.id = `sql-panel-${tab.id}`;
    tab.panel.className = `${tab.panel.className} sql-tabpanel`.trim();
    tab.panel.setAttribute('role', 'tabpanel');
    tab.panel.setAttribute('aria-labelledby', button.id);
    return button;
  });

  let active = 0;
  function select(index: number, focus = false): void {
    active = index;
    buttons.forEach((button, position) => {
      const on = position === index;
      button.setAttribute('aria-selected', String(on));
      button.tabIndex = on ? 0 : -1;
      const panel = tabs[position]?.panel;
      if (panel !== undefined) panel.hidden = !on;
    });
    if (focus) buttons[index]?.focus();
  }

  buttons.forEach((button, index) => {
    button.addEventListener('click', () => {
      select(index);
    });
    button.addEventListener('keydown', (event) => {
      const last = buttons.length - 1;
      const target =
        event.key === 'ArrowRight'
          ? (index + 1) % buttons.length
          : event.key === 'ArrowLeft'
            ? (index + last) % buttons.length
            : event.key === 'Home'
              ? 0
              : event.key === 'End'
                ? last
                : undefined;
      if (target === undefined) return;
      event.preventDefault();
      select(target, true);
    });
  });

  list.append(...buttons);
  root.append(list, ...tabs.map((tab) => tab.panel));
  select(0);
  return { element: root, select, selected: () => active };
}
