const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const routes = {
  '/': ['index.html', 'text/html; charset=utf-8'],
  '/style.css': ['style.css', 'text/css'],
  '/app.js': ['app.js', 'text/javascript; charset=utf-8'],
  ...Object.fromEntries(['dmsans','lora','notosanstelugu'].map(name=>['/'+name+'.ttf',['../app/src/main/res/font/'+name+'.ttf','font/ttf']]))
}
http.createServer((req, res) => {
  if (!Object.hasOwn(routes, req.url)) return res.writeHead(404).end()
  const [file, type] = routes[req.url]
  res.writeHead(200, {'Content-Type':type, 'Cache-Control':'no-store',
    'Content-Security-Policy':"default-src 'self'; connect-src 'none'; frame-ancestors 'self'"})
  if (file === 'app.js') res.write('const paths = '+fs.readFileSync(path.join(__dirname,'../app/src/main/res/raw/icons.json'),'utf8')+';\n')
  fs.createReadStream(path.join(__dirname,file)).pipe(res)
}).listen(Number(process.env.CLOSE_PORT || 4189),'127.0.0.1')

