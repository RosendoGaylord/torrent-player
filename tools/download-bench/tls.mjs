// Test JVM trusts only the ephemeral localhost certificate in this temporary directory.
import { createSecureServer } from 'node:http2'
import { createServer } from 'node:https'
import { spawn } from 'node:child_process'
import { readFileSync, mkdirSync } from 'node:fs'
import { once } from 'node:events'
import assert from 'node:assert/strict'

const payload = Buffer.alloc(12 << 20)
for (let i = 0; i < payload.length; i++) payload[i] = i % 251
for (const [protocol, create] of [['http/1.1', createServer], ['h2', createSecureServer]]) {
  let sockets = 0, requests = 0, peak = 0, active = 0, sent = 0
  const server = create({pfx: readFileSync('fixture.p12'), passphrase: 'loopback'}, (req, res) => {
    requests++
    peak = Math.max(++active, peak)
    res.on('finish', () => --active)
    const match = /^bytes=(\d+)-(\d+)$/.exec(req.headers.range)
    assert.ok(match)
    const start = Number(match[1]), end = Number(match[2])
    if (start) assert.equal(req.headers['if-range'], '"fixture"')
    const chunk = payload.subarray(start, end + 1)
    setTimeout(() => {
      res.writeHead(206, {'Content-Length': chunk.length, ETag: '"fixture"',
        'Content-Range': `bytes ${start}-${end}/${payload.length}`})
      sent += chunk.length
      res.end(chunk)
    }, 25)
  })
  server.on('secureConnection', () => sockets++)
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  try {
    const dir = protocol === 'h2' ? 'two' : 'one'
    mkdirSync(dir)
    const proc = spawn('java', ['-Djavax.net.ssl.trustStore=trusted.p12',
      '-Djavax.net.ssl.trustStorePassword=loopback', '-cp', process.env.CP,
      'webtor.app.BenchKt', String(server.address().port), 'fresh', dir, 'tls'],
      {stdio: ['ignore', 'pipe', 'inherit']})
    let log = ''
    proc.stdout.on('data', chunk => { log += chunk })
    const [code] = await once(proc, 'close')
    assert.equal(code, 0)
    assert.ok(log.includes('protocols=[' + protocol + ']'))
    assert.ok(payload.equals(readFileSync(dir + '/track.part')))
    assert.equal(sent, payload.length)
    console.log(log.trim())
    console.log({protocol, sockets, requests, peak, sent})
  } finally {
    server.close()
  }
}
