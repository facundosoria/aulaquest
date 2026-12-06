// Zero-dependency stand-in for the "web" dev server.
import { createServer } from 'node:http';

const component = 'web';
const page = `<!doctype html><html><head><meta charset="utf-8"><title>${component}</title></head>
<body><h1>${component}</h1><p>Mock dev server.</p></body></html>`;

createServer((_request, response) => {
  response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
  response.end(page);
}).listen(4200, '0.0.0.0', () => console.log(`${component} listening on 4200`));
