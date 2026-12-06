import http from 'k6/http';
import { check, fail } from 'k6';

// Roadmap de 150 nodos que siembra GateLoadFixtureSeeder al arrancar con el perfil `load` (T-20.4).
const baseUrl = __ENV.BASE_URL || 'http://localhost:18080';
const courseId = '10000000-0000-4000-8000-000000000001';

const students = {
  allDone: '30000000-0000-4000-8000-000000000001',
  newbie: '30000000-0000-4000-8000-000000000002',
  halfway: '30000000-0000-4000-8000-000000000003',
  lowXp: '30000000-0000-4000-8000-000000000004',
  enoughXp: '30000000-0000-4000-8000-000000000005',
  nearlyDone: '30000000-0000-4000-8000-000000000006',
};

// Alumno, nodo (unidad y tema) y qué responde el gate. Las reglas están en GateRoadmapFixture.
const cases = [
  { student: students.allDone, node: 'U10T15', eligible: true, reason: null },
  { student: students.newbie, node: 'U01T01', eligible: true, reason: null },
  { student: students.newbie, node: 'U01T05', eligible: false, reason: 'prerequisite_pending' },
  { student: students.newbie, node: 'U05T03', eligible: false, reason: 'unit_prerequisite_pending' },
  { student: students.halfway, node: 'U06T01', eligible: true, reason: null },
  { student: students.lowXp, node: 'U04T01', eligible: false, reason: 'unit_prerequisite_pending' },
  { student: students.enoughXp, node: 'U04T01', eligible: true, reason: null },
  { student: students.nearlyDone, node: 'U10T01', eligible: true, reason: null },
];

const userHeaders = {
  'X-Principal-Type': 'user',
  'X-User-Id': students.allDone,
  'X-User-Roles': 'STUDENT',
};

const serviceHeaders = {
  'X-Principal-Type': 'service',
  'X-Service-Id': 'challenge-service',
  'X-Service-Scopes': 'scope-supplied-by-gateway',
};

// La JVM arranca fría: las primeras decenas de segundos miden el JIT y no el gate. Un tramo de calentamiento
// a la misma carga corre primero y queda fuera del umbral; el P95 se evalúa solo en el tramo medido.
export const options = {
  scenarios: {
    warmup: {
      executor: 'constant-vus',
      vus: 120,
      duration: __ENV.K6_WARMUP || '20s',
      gracefulStop: '5s',
    },
    gate_eligibility: {
      executor: 'constant-vus',
      vus: 120,
      duration: __ENV.K6_DURATION || '30s',
      startTime: __ENV.K6_MEASURE_AFTER || '30s',
      gracefulStop: '5s',
    },
  },
  thresholds: {
    'http_req_duration{scenario:gate_eligibility}': ['p(95)<200'],
    http_req_failed: ['rate==0'],
  },
};

function eligibilityUrl(studentId, nodeId) {
  return `${baseUrl}/api/roadmap/courses/${courseId}/students/${studentId}/nodes/${nodeId}/eligibility`;
}

export function setup() {
  const roadmap = http.get(`${baseUrl}/api/roadmap/courses/${courseId}`, {
    headers: userHeaders,
    tags: { name: 'load-fixture-roadmap' },
  });
  if (!check(roadmap, { 'fixture roadmap responds 200': (response) => response.status === 200 })) {
    fail(`Cannot read load fixture: HTTP ${roadmap.status} ${roadmap.body}`);
  }

  const sections = roadmap.json('data.sections') || [];
  const nodes = sections.flatMap((section) => section.nodes || []);
  if (nodes.length !== 150) {
    fail(`The load fixture must have 150 nodes and has ${nodes.length}`);
  }
  const idByName = Object.fromEntries(nodes.map((node) => [node.name, node.id]));
  const urls = cases.map((entry) => {
    if (!idByName[entry.node]) {
      fail(`The load fixture does not contain the node ${entry.node}`);
    }
    return eligibilityUrl(entry.student, idByName[entry.node]);
  });

  // Una vuelta de calentamiento: llena la caché de reglas y la de vidas antes de medir.
  urls.forEach((url) => http.get(url, { headers: serviceHeaders, tags: { name: 'gate-cache-warmup' } }));
  return { urls };
}

export default function (data) {
  const index = (__VU + __ITER) % cases.length;
  const expected = cases[index];
  const response = http.get(data.urls[index], {
    headers: serviceHeaders,
    tags: { name: 'gate-eligibility' },
  });
  check(response, {
    'Gate responds 200': (result) => result.status === 200,
    'Gate gives the expected decision': (result) => result.json('data.eligible') === expected.eligible,
    'Gate gives the expected reason': (result) => result.json('data.reason') === expected.reason,
  });
}
