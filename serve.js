// 极简静态服务器：node serve.js <端口> <目录>
// PC 后台和移动端都是纯静态页，用它起 8088 / 8089
const http = require('http')
const fs = require('fs')
const path = require('path')

const port = Number(process.argv[2] || 8088)
const rootDir = path.resolve(process.argv[3] || '.')

const mime = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon'
}

http.createServer((req, res) => {
  let urlPath = decodeURIComponent((req.url || '/').split('?')[0])
  if (urlPath === '/') urlPath = '/index.html'
  const filePath = path.join(rootDir, urlPath)
  fs.readFile(filePath, (err, data) => {
    if (err) {
      fs.readFile(path.join(rootDir, 'index.html'), (e2, d2) => {
        if (e2) { res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); res.end('404 Not Found'); return }
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }); res.end(d2)
      })
      return
    }
    res.writeHead(200, { 'Content-Type': mime[path.extname(filePath).toLowerCase()] || 'application/octet-stream' })
    res.end(data)
  })
}).listen(port, '0.0.0.0', () => {
  console.log(`serving ${rootDir} on http://localhost:${port}`)
})
