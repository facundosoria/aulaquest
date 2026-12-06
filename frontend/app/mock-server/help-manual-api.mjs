/**
 * Help Center mock: the structured manual of llm-service (`GET /api/llm/v1/help/features` and
 * `/features/{number}`), with the shapes of the backend SDD (snake_case, blocks already split in
 * items). Local development ONLY: the content is the administrators' manual, converted into
 * `help-manual-data.json`. No guide carries a `route`, so the front falls back to its own table.
 */

import { readFileSync } from 'node:fs';

// The administrators' manual, converted to the structured shape of the backend: one chapter per
// group, one guide per feature, every block already split in items.
const DATA = JSON.parse(readFileSync(new URL('./help-manual-data.json', import.meta.url), 'utf8'));
const MANUAL = DATA.manual;
const GUIDES = DATA.guides;
const groupOf = number => DATA.groups.find(group => group.number === GUIDES[number].group);

const LABELS = {
  LOGICA: 'Cómo funciona',
  UBICACION: 'Dónde encontrarlo',
  PROCEDIMIENTO: 'Paso a paso',
  RESULTADO: 'Qué esperar',
  ERRORES: 'Errores comunes, límites y reversibilidad',
};

export function registerHelpManualMock(app, { requireSession }) {
  app.get('/api/llm/v1/help/features', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      manual: MANUAL,
      groups: DATA.groups.map(group => ({
        ...group,
        features: Object.entries(GUIDES)
          .filter(([, guide]) => guide.group === group.number)
          .map(([number, guide]) => ({ number, title: guide.title, purpose: guide.purpose })),
      })),
    });
  });

  app.get('/api/llm/v1/help/features/:number', (req, res) => {
    if (!requireSession(req, res)) return;
    const guide = GUIDES[req.params.number];
    if (!guide) {
      res.status(404).json({ title: 'Not found', status: 404, code: 'NOT_FOUND' });
      return;
    }
    res.json({
      number: req.params.number,
      title: guide.title,
      purpose: guide.purpose,
      group: groupOf(req.params.number),
      manual: MANUAL,
      location: guide.location,
      route: guide.route,
      blocks: guide.blocks.map(([type, page, items]) => ({
        type,
        label: LABELS[type],
        page,
        items,
      })),
      references: (guide.references ?? []).map(number => ({ number, title: GUIDES[number].title })),
    });
  });
}
