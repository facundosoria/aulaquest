/**
 * Diagrama de relaciones de un ejercicio SQL: tablas con sus columnas y una flecha por cada `references`
 * de una columna. El modelo es puro (se prueba sin DOM); `renderRelations` lo dibuja con SVG propio, sin
 * librerías, y siempre acompaña el dibujo con la lista de las mismas relaciones en texto.
 */
import { t } from './i18n';

export interface RelationColumn {
  readonly name: string;
  readonly primary_key: boolean;
  readonly references: { readonly table: string; readonly column: string } | null;
}

export interface RelationTable {
  readonly name: string;
  readonly columns: readonly RelationColumn[];
}

export interface RelationNode {
  readonly table: string;
  readonly columns: readonly RelationColumn[];
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
}

export interface RelationEdge {
  readonly fromTable: string;
  readonly fromColumn: string;
  readonly toTable: string;
  readonly toColumn: string;
  /** "employee.department_id → department.id", el texto alternativo de la flecha. */
  readonly label: string;
  /** Trazo del SVG; vacío si la tabla de destino no está entre las visibles. */
  readonly path: string;
}

export interface RelationModel {
  readonly nodes: readonly RelationNode[];
  readonly edges: readonly RelationEdge[];
  readonly width: number;
  readonly height: number;
  readonly description: string;
}

const NODE_WIDTH = 190;
const HEADER = 26;
const ROW = 20;
const GAP_X = 70;
const GAP_Y = 36;
const MARGIN = 12;
const PER_ROW = 2;
const LOOP = 28;

export function buildRelationModel(tables: readonly RelationTable[]): RelationModel {
  const nodes: RelationNode[] = tables.map((table, index) => ({
    table: table.name,
    columns: table.columns,
    x: MARGIN + (index % PER_ROW) * (NODE_WIDTH + GAP_X),
    y: 0,
    width: NODE_WIDTH,
    height: HEADER + table.columns.length * ROW,
  }));
  // Cada fila de tablas arranca debajo de la más alta de la anterior.
  let top = MARGIN;
  for (let start = 0; start < nodes.length; start += PER_ROW) {
    const row = nodes.slice(start, start + PER_ROW);
    const tallest = Math.max(...row.map((node) => node.height));
    row.forEach((node, offset) => {
      nodes[start + offset] = { ...node, y: top };
    });
    top += tallest + GAP_Y;
  }
  const byName = new Map(nodes.map((node) => [node.table, node]));
  const edges: RelationEdge[] = tables.flatMap((table) =>
    table.columns.flatMap((column) => {
      const reference = column.references;
      if (reference === null) return [];
      return [
        {
          fromTable: table.name,
          fromColumn: column.name,
          toTable: reference.table,
          toColumn: reference.column,
          label: `${table.name}.${column.name} → ${reference.table}.${reference.column}`,
          path: edgePath(byName, table.name, column.name, reference.table, reference.column),
        },
      ];
    }),
  );
  const width =
    nodes.length === 0 ? 0 : Math.max(...nodes.map((node) => node.x + node.width)) + MARGIN;
  const height =
    nodes.length === 0 ? 0 : Math.max(...nodes.map((node) => node.y + node.height)) + MARGIN;
  return { nodes, edges, width, height, description: describeRelations(tables, edges) };
}

function rowY(node: RelationNode, column: string): number {
  const index = node.columns.findIndex((candidate) => candidate.name === column);
  return node.y + HEADER + (Math.max(index, 0) + 0.5) * ROW;
}

function edgePath(
  nodes: ReadonlyMap<string, RelationNode>,
  fromTable: string,
  fromColumn: string,
  toTable: string,
  toColumn: string,
): string {
  const from = nodes.get(fromTable);
  const to = nodes.get(toTable);
  if (from === undefined || to === undefined) return '';
  const y1 = rowY(from, fromColumn);
  const y2 = rowY(to, toColumn);
  if (from === to) {
    const x = from.x + from.width;
    return `M ${x} ${y1} C ${x + LOOP} ${y1}, ${x + LOOP} ${y2}, ${x} ${y2}`;
  }
  const toTheRight = to.x >= from.x + from.width;
  const toTheLeft = to.x + to.width <= from.x;
  if (toTheRight || toTheLeft) {
    const x1 = toTheRight ? from.x + from.width : from.x;
    const x2 = toTheRight ? to.x : to.x + to.width;
    const bend = (x2 - x1) / 2;
    return `M ${x1} ${y1} C ${x1 + bend} ${y1}, ${x2 - bend} ${y2}, ${x2} ${y2}`;
  }
  // Misma columna de tablas: la flecha rodea por la derecha.
  const x = Math.max(from.x, to.x) + from.width;
  return `M ${x} ${y1} C ${x + LOOP} ${y1}, ${x + LOOP} ${y2}, ${x} ${y2}`;
}

function describeRelations(
  tables: readonly RelationTable[],
  edges: readonly RelationEdge[],
): string {
  if (tables.length === 0) return t('sql.tables.none');
  const names = tables.map((table) => table.name).join(', ');
  if (edges.length === 0) return t('sql.relations.noEdges', { names });
  return t('sql.relations.describe', { names, edges: edges.map((edge) => edge.label).join('; ') });
}

const SVG = 'http://www.w3.org/2000/svg';

function svg<K extends keyof SVGElementTagNameMap>(
  tag: K,
  attributes: Readonly<Record<string, string>> = {},
  text?: string,
): SVGElementTagNameMap[K] {
  const node = document.createElementNS(SVG, tag);
  Object.entries(attributes).forEach(([name, value]) => {
    node.setAttribute(name, value);
  });
  if (text !== undefined) node.textContent = text;
  return node;
}

/** Punto medio del trazo (de `M x y C ... x y`): ahí va la etiqueta de la columna. */
function midpoint(path: string): { x: number; y: number } {
  const numbers = path.match(/-?\d+(?:\.\d+)?/g)?.map(Number) ?? [];
  const [x1 = 0, y1 = 0] = numbers;
  const x2 = numbers.at(-2) ?? x1;
  const y2 = numbers.at(-1) ?? y1;
  return { x: (x1 + x2) / 2, y: (y1 + y2) / 2 };
}

function drawTable(node: RelationNode): SVGGElement {
  const group = svg('g', { class: 'sql-relation-table', 'data-table': node.table });
  group.append(
    svg('rect', {
      x: String(node.x),
      y: String(node.y),
      width: String(node.width),
      height: String(node.height),
    }),
    svg(
      'text',
      { x: String(node.x + 8), y: String(node.y + 17), class: 'sql-relation-name' },
      node.table,
    ),
  );
  node.columns.forEach((column, index) => {
    const y = node.y + HEADER + (index + 0.7) * ROW;
    group.append(svg('text', { x: String(node.x + 8), y: String(y) }, column.name));
    const marks = [column.primary_key ? 'PK' : '', column.references === null ? '' : 'FK'].filter(
      (mark) => mark !== '',
    );
    if (marks.length > 0) {
      group.append(
        svg(
          'text',
          { x: String(node.x + node.width - 8), y: String(y), class: 'sql-relation-badge' },
          marks.join(' '),
        ),
      );
    }
  });
  return group;
}

function drawEdge(edge: RelationEdge, tables: ReadonlyMap<string, SVGGElement>): SVGGElement {
  const arrow = svg('g', {
    class: 'sql-relation',
    tabindex: '0',
    role: 'img',
    'aria-label': edge.label,
  });
  const middle = midpoint(edge.path);
  arrow.append(
    svg('title', {}, edge.label),
    svg('path', { d: edge.path, fill: 'none' }),
    svg(
      'text',
      { x: String(middle.x), y: String(middle.y - 4), class: 'sql-relation-label' },
      edge.fromColumn,
    ),
  );
  const ends = [tables.get(edge.fromTable), tables.get(edge.toTable)];
  const mark = (active: boolean): void => {
    ends.forEach((end) => end?.classList.toggle('is-active', active));
  };
  arrow.addEventListener('focus', () => {
    mark(true);
  });
  arrow.addEventListener('blur', () => {
    mark(false);
  });
  arrow.addEventListener('mouseenter', () => {
    mark(true);
  });
  arrow.addEventListener('mouseleave', () => {
    mark(false);
  });
  return arrow;
}

/**
 * Dibuja el modelo. El SVG es una imagen con título y descripción; cada flecha entra en el orden de tabulación
 * y su `<title>` dice la relación. La lista de texto que lo acompaña dice lo mismo para quien no ve el dibujo.
 */
export function renderRelations(model: RelationModel, idPrefix: string): HTMLElement {
  const figure = document.createElement('figure');
  figure.className = 'sql-relations';
  if (model.nodes.length === 0) {
    const empty = document.createElement('p');
    empty.textContent = model.description;
    figure.append(empty);
    return figure;
  }
  const titleId = `${idPrefix}-title`;
  const descId = `${idPrefix}-desc`;
  const canvas = svg('svg', {
    viewBox: `0 0 ${model.width} ${model.height}`,
    width: String(model.width),
    height: String(model.height),
    role: 'img',
    'aria-labelledby': `${titleId} ${descId}`,
  });
  canvas.append(
    svg('title', { id: titleId }, t('sql.relations.title')),
    svg('desc', { id: descId }, model.description),
  );
  const tables = new Map(model.nodes.map((node) => [node.table, drawTable(node)] as const));
  tables.forEach((group) => {
    canvas.append(group);
  });
  // Las flechas van encima de las tablas: su etiqueta (con halo) se lee aunque la separación entre tablas sea corta.
  model.edges.forEach((edge) => {
    if (edge.path !== '') canvas.append(drawEdge(edge, tables));
  });
  const list = document.createElement('ul');
  model.edges.forEach((edge) => {
    const item = document.createElement('li');
    item.textContent = edge.label;
    list.append(item);
  });
  const caption = document.createElement('figcaption');
  caption.textContent = model.description;
  const legend = document.createElement('p');
  legend.className = 'sql-muted';
  legend.textContent = t('sql.relations.legend');
  figure.append(canvas, caption, ...(model.edges.length === 0 ? [] : [list]), legend);
  return figure;
}
