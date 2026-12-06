/** Returns a greeting for the supplied name. */
export function greet(name) {
  // TODO: replace this starter implementation with the challenge solution.
  return `Hello, ${name}!`;
}

function renderPreview(documentRef) {
  const app = documentRef.querySelector('#app');
  if (app === null) return;

  const card = documentRef.createElement('section');
  card.className = 'preview-card';

  const eyebrow = documentRef.createElement('p');
  eyebrow.className = 'eyebrow';
  eyebrow.textContent = 'TPI practical challenge';

  const heading = documentRef.createElement('h1');
  heading.textContent = greet('JavaScript');

  const detail = documentRef.createElement('p');
  detail.textContent = 'Edit src/index.js and refresh the preview to see your changes.';

  card.append(eyebrow, heading, detail);
  app.replaceChildren(card);
}

if (typeof document !== 'undefined') renderPreview(document);