// Vite: un worker importado con `?worker&inline` se empaqueta dentro del JS y se crea desde un blob.
declare module '*?worker&inline' {
  const WorkerConstructor: { new (): Worker };
  export default WorkerConstructor;
}
