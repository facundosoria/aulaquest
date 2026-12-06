/** The Angular builder inlines `?raw` imports as strings; used by the specs that read shipped assets. */
declare module '*.md?raw' {
  const content: string;
  export default content;
}
