import { TestClass } from '../test-tree.models';

/**
 * The `java21-junit` test classes of the HU-8.3-T6 spec (Taiga description), verbatim.
 */
export const TEST_CLASSES: readonly TestClass[] = [
  {
    name: 'ar.edu.utn.dijkstra.BasicDijkstraTest',
    methods: [
      'testCaminoDirectoDosNodos',
      'testGrafoLineaSimple',
      'testGrafoVacio',
      'testNodoAislado',
      'testPesoCero',
      'testPesosIguales',
    ],
  },
  {
    name: 'ar.edu.utn.dijkstra.ComplexGraphTest',
    methods: [
      'testGrafoConCiclosPonderados',
      'testGrafoDesconexoInfinito',
      'testGrafoDensoCompleto',
    ],
  },
  {
    name: 'ar.edu.utn.dijkstra.StressPerformanceTest',
    methods: ['testGrafoDeMilNodos', 'testGrafoDeDiezMilAristas'],
  },
  {
    name: 'ar.edu.utn.dijkstra.util.GraphBuilderTest$Fixtures',
    methods: ['buildsEmptyGraph'],
  },
];
