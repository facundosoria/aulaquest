// Zero-dependency stand-in for the "java-backend" backend: a page that names its component.
import { createServer } from 'node:http';

const component = 'java-backend';
const page = `<!doctype html><html><head><meta charset="utf-8"><title>${component} - Swagger</title></head>
<body><h1>${component}</h1><p>Mock Swagger UI served by the ${component} component.</p></body></html>`;

createServer((request, response) => {
  if (request.url === '/swagger-ui/index.html' || request.url === '/') {
    response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
    response.end(page);
    return;
  }
  response.writeHead(404, { 'content-type': 'text/plain' });
  response.end('not found');
}).listen(8080, '0.0.0.0', () => console.log(`${component} listening on 8080`));
