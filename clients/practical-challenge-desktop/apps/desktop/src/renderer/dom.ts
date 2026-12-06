// Helpers para buscar elementos del index.html: si falta uno, la pantalla está rota y se avisa.

export function required(id: string): HTMLElement {
  const node = document.getElementById(id);
  if (node === null) {
    throw new Error(`Missing element #${id}`);
  }
  return node;
}

export function requiredButton(id: string): HTMLButtonElement {
  const node = required(id);
  if (!(node instanceof HTMLButtonElement)) {
    throw new Error(`#${id} is not a button`);
  }
  return node;
}

export function requiredInput(id: string): HTMLInputElement {
  const node = required(id);
  if (!(node instanceof HTMLInputElement)) {
    throw new Error(`#${id} is not an input`);
  }
  return node;
}

export function requiredTextArea(id: string): HTMLTextAreaElement {
  const node = required(id);
  if (!(node instanceof HTMLTextAreaElement)) {
    throw new Error(`#${id} is not a textarea`);
  }
  return node;
}

export function requiredFieldset(id: string): HTMLFieldSetElement {
  const node = required(id);
  if (!(node instanceof HTMLFieldSetElement)) {
    throw new Error(`#${id} is not a fieldset`);
  }
  return node;
}
