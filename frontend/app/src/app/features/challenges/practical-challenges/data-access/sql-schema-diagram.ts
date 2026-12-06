import { SqlTable } from './sql-attempt.models';

/** Geometry of the diagram, in the units of its SVG view box. */
export const BOX_WIDTH = 208;
export const BOX_HEADER = 30;
export const BOX_ROW = 24;
const BOX_FOOT = 8;
const GAP_X = 56;
const GAP_Y = 48;
const PADDING = 20;
/** Tables per row; a third one starts the next row. */
const MAX_PER_ROW = 2;
/** Space a link leaves the box before turning, and the offset of the cardinality labels. */
const STUB = 28;
const LABEL_OFFSET = 12;

/** A column of a box. */
export interface DiagramColumn {
  readonly name: string;
  /** Type without its length: `NVARCHAR(50)` is `NVARCHAR`. */
  readonly baseType: string;
  readonly primaryKey: boolean;
  readonly foreignKey: boolean;
  /** Vertical center of the row. */
  readonly y: number;
}

/** A table drawn as a box. */
export interface DiagramBox {
  readonly name: string;
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
  readonly columns: readonly DiagramColumn[];
}

/** A reference between two tables, from the foreign key (N) to the referenced column (1). */
export interface DiagramLink {
  readonly id: string;
  readonly fromTable: string;
  readonly fromColumn: string;
  readonly toTable: string;
  readonly toColumn: string;
  /** Path of the line, as SVG `d`. */
  readonly path: string;
  /** Where the "N" of the foreign key side goes. */
  readonly manyLabel: { readonly x: number; readonly y: number };
  /** Where the "1" of the referenced side goes. */
  readonly oneLabel: { readonly x: number; readonly y: number };
}

/** The whole diagram. */
export interface SchemaDiagram {
  readonly width: number;
  readonly height: number;
  readonly boxes: readonly DiagramBox[];
  readonly links: readonly DiagramLink[];
}

/**
 * Type of a column without its length or precision.
 * @param type the type as the schema declares it
 * @returns the base type in upper case
 */
export const baseTypeOf = (type: string): string =>
  type
    .replace(/\(.*\)/, '')
    .trim()
    .toUpperCase();

const boxHeight = (table: SqlTable): number =>
  BOX_HEADER + table.columns.length * BOX_ROW + BOX_FOOT;

/** Side of a box a link leaves or enters by, with the point on it. */
interface Anchor {
  readonly x: number;
  readonly y: number;
  readonly side: 'left' | 'right';
}

const columnY = (box: DiagramBox, columnName: string): number => {
  const column = box.columns.find(candidate => candidate.name === columnName);
  return column?.y ?? box.y + BOX_HEADER / 2;
};

/**
 * Picks the sides two boxes are joined by: facing sides when they sit in
 * different columns of the grid, and the right side of both when they share
 * one (or when a table references itself).
 */
const anchorsOf = (
  from: DiagramBox,
  fromY: number,
  to: DiagramBox,
  toY: number,
): { start: Anchor; end: Anchor } => {
  if (from.x + from.width < to.x) {
    return {
      start: { x: from.x + from.width, y: fromY, side: 'right' },
      end: { x: to.x, y: toY, side: 'left' },
    };
  }
  if (to.x + to.width < from.x) {
    return {
      start: { x: from.x, y: fromY, side: 'left' },
      end: { x: to.x + to.width, y: toY, side: 'right' },
    };
  }
  return {
    start: { x: from.x + from.width, y: fromY, side: 'right' },
    end: { x: to.x + to.width, y: toY, side: 'right' },
  };
};

const pathOf = (start: Anchor, end: Anchor): string => {
  if (start.side === end.side) {
    const turn = Math.max(start.x, end.x) + (start.side === 'right' ? STUB : -STUB);
    return `M ${start.x} ${start.y} H ${turn} V ${end.y} H ${end.x}`;
  }
  const middle = (start.x + end.x) / 2;
  return `M ${start.x} ${start.y} H ${middle} V ${end.y} H ${end.x}`;
};

const labelAt = (anchor: Anchor): { x: number; y: number } => ({
  x: anchor.x + (anchor.side === 'right' ? LABEL_OFFSET : -LABEL_OFFSET),
  y: anchor.y - 6,
});

/**
 * Lays the tables out as boxes (up to two per row, more rows when they do
 * not fit) and joins each foreign key to the column it references.
 * @param tables the tables of the visible dataset
 * @returns the boxes and the links, ready to draw
 */
export const buildSchemaDiagram = (tables: readonly SqlTable[]): SchemaDiagram => {
  const perRow = Math.max(1, Math.min(tables.length, MAX_PER_ROW));
  const rowCount = Math.ceil(tables.length / perRow);
  const rowTops: number[] = [];
  let top = PADDING;
  for (let row = 0; row < rowCount; row++) {
    rowTops.push(top);
    const heights = tables.slice(row * perRow, (row + 1) * perRow).map(boxHeight);
    top += Math.max(...heights) + GAP_Y;
  }
  const boxes: DiagramBox[] = tables.map((table, index) => {
    const x = PADDING + (index % perRow) * (BOX_WIDTH + GAP_X);
    const y = rowTops[Math.floor(index / perRow)];
    return {
      name: table.name,
      x,
      y,
      width: BOX_WIDTH,
      height: boxHeight(table),
      columns: table.columns.map((column, position) => ({
        name: column.name,
        baseType: baseTypeOf(column.type),
        primaryKey: column.primaryKey,
        foreignKey: column.references !== null,
        y: y + BOX_HEADER + position * BOX_ROW + BOX_ROW / 2,
      })),
    };
  });
  const byName = new Map(boxes.map(box => [box.name, box]));
  const links: DiagramLink[] = [];
  tables.forEach((table, index) => {
    for (const column of table.columns) {
      const target = column.references ? byName.get(column.references.table) : undefined;
      if (!column.references || !target) continue;
      const from = boxes[index];
      const { start, end } = anchorsOf(
        from,
        columnY(from, column.name),
        target,
        columnY(target, column.references.column),
      );
      links.push({
        id: `${table.name}.${column.name}`,
        fromTable: table.name,
        fromColumn: column.name,
        toTable: column.references.table,
        toColumn: column.references.column,
        path: pathOf(start, end),
        manyLabel: labelAt(start),
        oneLabel: labelAt(end),
      });
    }
  });
  const widest = boxes.length ? Math.max(...boxes.map(box => box.x + box.width)) : 0;
  const lowest = boxes.length ? Math.max(...boxes.map(box => box.y + box.height)) : 0;
  return {
    // Room on the right for the line that loops out of a column of boxes.
    width: widest + PADDING + STUB,
    height: lowest + PADDING,
    boxes,
    links,
  };
};
