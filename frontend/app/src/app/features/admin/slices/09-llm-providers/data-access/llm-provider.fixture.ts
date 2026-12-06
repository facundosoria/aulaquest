import { ProviderCard, ProviderProtocol } from './llm-provider.models';

/** Groq as the mockup shows it: rotated, with the Tutor and the Moderator on it. */
export const GROQ_CARD: ProviderCard = {
  id: 'p1',
  providerKey: 'openai-compatible',
  displayName: 'Groq',
  configuration: { baseUrl: 'https://api.groq.com/openai/v1' },
  mask: 'gsk_••••a91F',
  state: 'ACTIVE',
  createdAt: '2026-08-11T12:00:00Z',
  rotatedAt: '2026-10-02T09:30:00Z',
  models: [
    { id: 'd1', modelId: 'llama-3.3-70b-versatile', kind: 'chat' },
    { id: 'd2', modelId: 'meta-llama/llama-guard-4-12b', kind: 'chat' },
  ],
  usage: [
    {
      function: 'TUTOR',
      role: 'principal',
      deploymentId: 'd1',
      modelId: 'llama-3.3-70b-versatile',
      courseCohortId: null,
    },
    {
      function: 'MODERATOR',
      role: 'principal',
      deploymentId: 'd2',
      modelId: 'meta-llama/llama-guard-4-12b',
      courseCohortId: null,
    },
  ],
};

/** Anthropic, loaded and never rotated, unused. */
export const ANTHROPIC_CARD: ProviderCard = {
  id: 'p2',
  providerKey: 'anthropic',
  displayName: 'Anthropic',
  configuration: {},
  mask: 'sk-a••••7Qx2',
  state: 'ACTIVE',
  createdAt: '2026-09-03T10:00:00Z',
  rotatedAt: null,
  models: [{ id: 'd3', modelId: 'claude-haiku-5-5', kind: 'chat' }],
  usage: [],
};

/** The built-in local provider. */
export const ONNX_CARD: ProviderCard = {
  id: 'p4',
  providerKey: 'onnx-local',
  displayName: 'Local ONNX',
  configuration: {},
  mask: 'No necesita clave',
  state: 'ACTIVE',
  createdAt: '2026-08-11T12:00:00Z',
  rotatedAt: null,
  models: [{ id: 'd4', modelId: 'all-MiniLM-L6-v2', kind: 'embedding' }],
  usage: [],
};

/** Installed protocols with the fields each one asks for. */
export const PROTOCOLS: readonly ProviderProtocol[] = [
  {
    key: 'openai-compatible',
    displayName: 'OpenAI compatible',
    credentialFields: [
      { key: 'baseUrl', label: 'URL base', secret: false, required: true, hint: null },
      { key: 'apiKey', label: 'Clave de API', secret: true, required: true, hint: null },
    ],
  },
  {
    key: 'anthropic',
    displayName: 'Anthropic',
    credentialFields: [
      { key: 'apiKey', label: 'Clave de API', secret: true, required: true, hint: null },
    ],
  },
  { key: 'onnx-local', displayName: 'Local ONNX', credentialFields: [] },
];
