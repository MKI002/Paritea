// A pretend Unraid server. It checks every query against Unraid's own published schema and limits.
import http from 'node:http'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { buildASTSchema, parse, validate, execute, specifiedRules, NoUnusedVariablesRule } from 'graphql'
import { ApolloArmor } from '@escape.tech/graphql-armor'

const armor = new ApolloArmor({
  blockFieldSuggestion: { enabled: false },
  costLimit: { maxCost: 1000, objectCost: 1, scalarCost: 1, depthCostFactor: 1, flattenFragments: true, ignoreIntrospection: false },
  maxAliases: { n: 100, allowList: [] }, maxDepth: { n: 20, flattenFragments: true, ignoreIntrospection: false },
  maxDirectives: { enabled: false }, maxTokens: { enabled: false },
}).protect()

/** Fields that older Unraid API versions do not have. */
const NEWER = { ArrayDisk: ['isSpinning'], Metrics: ['network', 'temperature'], DockerMutations: ['restart', 'updateAutostartConfiguration'], UnraidArray: ['bootDevices'],
  DockerContainer: ['iconUrl', 'webUiUrl', 'isUpdateAvailable', 'autoStartOrder', 'autoStartWait'], Docker: ['logs'] }

// Unraid's schema is not copied into this repository. It is loaded once from Unraid's own.
const SCHEMA = new URL('./schema.graphql', import.meta.url)
if (!existsSync(SCHEMA)) writeFileSync(SCHEMA, await (await fetch('https://raw.githubusercontent.com/unraid/api/v4.37.19/api/generated-schema.graphql')).text())

/** One picture for everything: a blue circle. */
const PNG = readFileSync(new URL('./circle.png', import.meta.url))
const KB = 1e9
const disk = (name, type, size, pct, temp, o = {}) => ({ id: 'srv:' + name, idx: 1, name, device: 'sd' + name, type, size: size * KB, status: 'DISK_OK', rotational: true, temp,
  numReads: 184220, numWrites: 20131, numErrors: 0, fsSize: pct == null ? null : size * KB, fsUsed: pct == null ? null : size * KB * pct / 100, fsFree: pct == null ? null : size * KB * (100 - pct) / 100,
  fsType: 'luks:xfs', transport: 'ata', warning: null, critical: null, isSpinning: temp != null, ...o })

export function start({ port = 0, old = false, key = 'good_key', pass = 'open-sesame', slowStop = 1500 } = {}) {
  const ast = parse(readFileSync(SCHEMA, 'utf8'))
  if (old) for (const d of ast.definitions) if (NEWER[d.name?.value] && d.fields) d.fields = d.fields.filter((f) => !NEWER[d.name.value].includes(f.name.value))
  const schema = buildASTSchema(ast, { assumeValidSDL: true })
  const st = { array: 'STARTED', check: null, paused: false, seen: [], calls: [], logN: 0,
    notes: [['Docker updates available', 'mealie', 'INFO'], ['Array health report', 'disk2 has 3 errors', 'ALERT'], ['UPS', 'On battery for 12 seconds', 'WARNING']] }
  st.cts = [['adguard-home', 0], ['immich', 0], ['jellyfin', 0], ['mealie', 1], ['dozzle', 2], ['paperless-ngx', 3], ['redis', 0]].map(([n, s], i) => ({
    id: `srv:${n}-1`, names: ['/' + n], image: n, state: ['RUNNING', 'RUNNING', 'EXITED', 'PAUSED'][s], status: s === 2 ? 'Exited (0) 3 days ago' : 'Up 19 days', autoStart: s !== 2, autoStartOrder: s === 2 ? null : 10 - i, autoStartWait: i === 1 ? 30 : 0,
    isUpdateAvailable: s === 1, iconUrl: null, webUiUrl: n === 'redis' ? null : `http://127.0.0.1:1/${n}`, imageId: 'x', command: 'x', created: 1, ports: [], isOrphaned: false, tailscaleEnabled: false }))
  st.vms = [{ id: 'srv:win', name: 'Windows 11', state: 'RUNNING' }, { id: 'srv:ubu', name: 'Ubuntu', state: 'SHUTOFF' }]
  const ct = (id) => { const c = st.cts.find((c) => c.id === id); if (!c) throw new Error(`Container ${id} not found`); return c }
  const setCt = (state, status) => ({ id }) => { const c = ct(id); c.state = state; c.status = status; return c }
  const vm = (state) => ({ id }) => { const v = st.vms.find((v) => v.id === id); if (!v) throw new Error('VM not found'); v.state = state; return true }
  const wave = () => 10 + Math.random() * 40
  const up = () => st.array === 'STARTED'
  const root = {
    info: () => ({ id: 'i', time: new Date().toISOString(), os: { id: 'o', hostname: 'Tower', uptime: new Date(Date.now() - 19 * 864e5).toISOString(), kernel: '6.12.24-Unraid' }, cpu: { id: 'c', manufacturer: 'Intel', brand: 'Core™ i5-12400', threads: 8 },
      baseboard: { id: 'b', manufacturer: 'Example', model: 'Board' }, versions: { id: 'v', core: { unraid: '7.3.3', api: old ? '4.29.2' : '4.37.19', kernel: '6.12.24' } } }),
    vars: () => ({ id: 'v', name: 'Tower', version: '7.3.3' }),
    array: () => {
      const hide = (d) => up() ? d : { ...d, fsSize: null, fsFree: null, fsUsed: null }
      const disks = [disk('disk1', 'DATA', 16, 92, 36), disk('disk2', 'DATA', 16, 86, null, { numErrors: 3 }), disk('disk3', 'DATA', 14, 60, 47)]
      const sum = (k) => String(up() ? disks.reduce((a, d) => a + d[k], 0) : 0)
      const p = st.check == null ? 0 : Math.min(100, st.paused ? st.check : (st.check += 1))
      return { id: 'array', state: st.array, capacity: { kilobytes: { used: sum('fsUsed'), free: sum('fsFree'), total: sum('fsSize') }, disks: { free: '27', used: '3', total: '30' } },
        parities: [disk('parity', 'PARITY', 16, null, null, { fsType: null })], disks: disks.map(hide),
        caches: [disk('cache', 'CACHE', 2, 57, 44, { rotational: false, transport: 'nvme' }), disk('cache2', 'CACHE', 2, null, 43, { rotational: false, transport: 'nvme' }), disk('fast_vms', 'CACHE', 1, 20, 40, { rotational: false, transport: 'nvme' })].map(hide),
        boot: disk('flash', 'FLASH', 0.032, 6, null, { rotational: false, transport: 'usb', fsType: 'vfat' }), bootDevices: [disk('flash', 'FLASH', 0.032, 6, null, { rotational: false, transport: 'usb', fsType: 'vfat' })],
        parityCheckStatus: { status: st.check == null ? 'COMPLETED' : st.paused ? 'PAUSED' : 'RUNNING', progress: p, speed: st.check != null && !st.paused ? '212' : '0', date: null, duration: null } }
    },
    parityHistory: () => [{ date: '2026-07-01T04:00:00.000Z', duration: 9, status: 'CANCELLED', errors: 0, speed: '1' }, { date: '2026-10-01T04:00:00.000Z', duration: 91000, status: 'COMPLETED', errors: 0, speed: '200' }],
    metrics: () => ({ id: 'm', cpu: { id: 'c', percentTotal: wave(), cpus: Array.from({ length: 8 }, () => ({ percentTotal: wave() })) }, memory: { id: 'm', total: 33285996544, available: 10485760000, percentTotal: 68.5 },
      network: [['lo', 1e9], ['veth1', 2e8], ['br-4fa2', 3e8], ['eth0', 4e7], ['br0', 4.2e7]].map(([name, v]) => ({ id: name, name, operstate: 'up', rxSec: v, txSec: v / 8 })),
      temperature: { id: 't', sensors: [['CPU_CORE', 51], ['CPU_PACKAGE', 47.6], ['NVME', 60]].map(([type, value]) => ({ id: type, name: type, type, current: { value, unit: 'CELSIUS' } })) } }),
    docker: () => { if (!up()) throw new Error('Docker is not running'); return { id: 'docker', containers: () => st.cts,
      logs: ({ id, tail }) => { ct(id); st.logN++; return { containerId: id, lines: Array.from({ length: Math.min(tail, 60 + st.logN) }, (_, i) => ({ timestamp: new Date().toISOString(), message: `\u001b[32m[info]\u001b[0m line ${i + 1}` })) } } } },
    vms: () => { if (!up()) throw new Error('Failed to retrieve VM domains: Libvirt is not running'); return { id: 'vms', domains: st.vms } },
    shares: () => up() ? [['media', 'Films, series, music', 46.2, false, []], ['appdata', 'Application data', .31, true, []], ['isos', '', .018, false, ['disk1', 'disk3']]].map(([name, comment, u, cache, include]) => ({ id: 'srv:' + name, name, comment, used: u * KB, free: 19.4 * KB, cache, include })) : [],
    notifications: () => ({ id: 'n', overview: { unread: { total: st.notes.length }, archive: { total: 0 } }, list: ({ filter }) => st.notes.map(([title, subject, importance], i) => ({ id: 'n' + i, title, subject, description: subject, importance, type: filter.type, timestamp: '2026-12-29T08:00:00Z', formattedTimestamp: 'Tue 29 Dec 2026 09:00' })) }),
    upsDevices: () => [{ id: 'u', name: 'ups', model: 'x', status: 'ONLINE', battery: { chargeLevel: 100, estimatedRuntime: 2520, health: 'Good' }, power: { loadPercentage: 11 } }],
    installedUnraidPlugins: () => ['community.applications.plg', 'user.scripts.plg', 'ca.mover.tuning.plg'],
    logFile: ({ path, lines }) => { if (path !== '/var/log/syslog') throw new Error('no'); return { path, content: Array.from({ length: lines }, (_, i) => `Dec 29 09:00:0${i % 10} Tower kernel: line ${i + 1}`).join('\n') + '\n', totalLines: lines } },
    archiveAll: () => { st.notes = []; return { unread: { total: 0 }, archive: { total: 3 } } },
    parityCheck: () => ({ start: ({ correct }) => { st.check = 40; st.paused = false; st.correct = correct; return {} }, pause: () => { st.paused = true; return {} }, resume: () => { st.paused = false; return {} }, cancel: () => { st.check = null; st.paused = false; return {} } }),
    array_: null,
  }
  const mutations = { ...root,
    docker: () => ({ start: setCt('RUNNING', 'Up 1 second'), stop: setCt('EXITED', 'Exited (0) 1 second ago'), restart: setCt('RUNNING', 'Up 1 second'), pause: setCt('PAUSED', 'Up 19 days (Paused)'), unpause: setCt('RUNNING', 'Up 19 days'),
      updateContainer: ({ id }) => { const c = ct(id); if (st.timeoutUpdates) { setTimeout(() => { c.isUpdateAvailable = false; c.id += 'x' }, 3000); throw Object.assign(new Error('gateway'), { gateway: true }) } c.isUpdateAvailable = false; c.id += 'x'; return c },
      // As in Unraid: the whole autostart file is replaced by what was sent.
      updateAutostartConfiguration: ({ entries }) => { st.autostart = entries.map((e) => ({ ...e })); for (const c of st.cts) { const i = entries.findIndex((e) => e.id === c.id && e.autoStart); c.autoStart = i >= 0; c.autoStartWait = i >= 0 ? entries[i].wait : null; c.autoStartOrder = i >= 0 ? i : null } return true } }),
    vm: () => ({ start: vm('RUNNING'), stop: vm('SHUTOFF'), pause: vm('PAUSED'), resume: vm('RUNNING'), reboot: vm('RUNNING'), forceStop: vm('SHUTOFF') }),
    array: () => ({ setState: ({ input }) => { const want = input.desiredState === 'START' ? 'STARTED' : 'STOPPED'; if (want === st.array) throw new Error(`The array is already ${want}`)
      if (want === 'STARTED' && input.decryptionPassword !== pass) return root.array(); setTimeout(() => { st.array = want }, slowStop); return root.array() } }),
  }
  const server = http.createServer((req, res) => {
    const send = (code, body, head = {}) => { res.writeHead(code, { 'content-type': 'application/json', ...head }); res.end(typeof body === 'string' ? body : JSON.stringify(body)) }
    const url = new URL(req.url, 'http://x')
    if (url.pathname === '/_state') return send(200, { ...st })
    if (url.pathname === '/_set') { Object.assign(st, JSON.parse(url.searchParams.get('v'))); return send(200, {}) }
    if (url.pathname !== '/graphql') return pages(req, res, url, key, st)
    let raw = ''
    req.on('data', (d) => (raw += d)).on('end', async () => {
      if (st.offline) return send(502, '{"errors":[{"error":{"message":"Graphql is offline."}}]}')
      const { query, variables } = JSON.parse(raw)
      let doc; try { doc = parse(query, { maxTokens: 5000 }) } catch (e) { st.seen.push(e.message); return send(400, { errors: [{ message: e.message }] }) }
      const bad = validate(schema, doc, [...specifiedRules, NoUnusedVariablesRule, ...armor.validationRules])
      if (bad.length) { st.seen.push(bad[0].message); return send(400, { errors: bad.map((e) => ({ message: e.message, extensions: { code: 'GRAPHQL_VALIDATION_FAILED' } })) }) }
      if (req.headers['x-api-key'] !== key) return send(200, { data: null, errors: [{ message: 'API key validation failed', extensions: { code: 'UNAUTHENTICATED' } }] })
      const op = doc.definitions[0].operation
      if (op === 'mutation') st.calls.push(query.replace(/\s+/g, ' ') + ' ' + JSON.stringify(variables ?? {}))
      const out = await execute({ schema, document: doc, rootValue: op === 'mutation' ? mutations : root, variableValues: variables })
      if (out.errors?.some((e) => e.originalError?.gateway)) return send(504, '<html>504 Gateway Time-out</html>', { 'content-type': 'text/html' })
      send(200, out)
    })
  })
  return new Promise((r) => server.listen(port, '127.0.0.1', () => r({ port: server.address().port, st, server })))
}

/** Sign-in like Unraid: wrong pages go to /login, and after login the start page opens, not the page asked for. */
function pages(req, res, url, key, st) {
  const html = (t, head = {}) => { res.writeHead(200, { 'content-type': 'text/html', ...head }); res.end(`<!doctype html><meta name=viewport content="width=device-width"><title>Tower</title><body style="font:18px sans-serif;padding:24px">${t}`) }
  const go = (to, head = {}) => { res.writeHead(302, { location: to, ...head }); res.end() }
  const inside = /unraid=1/.test(req.headers.cookie ?? '')
  if (url.pathname === '/login') return req.method === 'POST' ? go('/Main', { 'set-cookie': 'unraid=1; Path=/' }) : html('<form method=post action=/login><h2>Tower</h2><button style="font-size:22px;padding:16px;width:100%">Login</button></form>')
  if (!inside) return go('/login')
  if (url.pathname === '/ApiKeyAuthorize') { st.authorize = Object.fromEntries(url.searchParams)
    const back = new URL(url.searchParams.get('redirect_uri')); back.searchParams.set('api_key', key); back.searchParams.set('state', url.searchParams.get('state'))
    return html(`<h2>${url.searchParams.get('name')}</h2><p>${url.searchParams.get('scopes')}</p><button style="font-size:22px;padding:16px;width:100%" onclick="location.href='${back}'">Authorize</button>`) }
  if (url.pathname.endsWith('.png')) { st.pictures = (st.pictures ?? 0) + 1
    const known = url.pathname.includes('/templates/images/') || /\/(adguard-home|jellyfin|mealie)-icon\.png$/.test(url.pathname)
    res.writeHead(known ? 200 : 404, { 'content-type': 'image/png' }); return res.end(known ? PNG : '') }
  if (url.pathname.endsWith('/VMMachines.php')) return html(st.vms.map((v) => `<tr parent-id='1'><td class='vm-name'><span class='outer'><span id='vm-${v.id.split(':').pop()}' onclick="addVMContext('x')" class='hand'><img src='/plugins/dynamix.vm.manager/templates/images/${v.name === 'Ubuntu' ? 'ubuntu' : 'windows11'}.png' class='img'></span></span></td></tr>`).join('') + "\0kvm")
  html('Main page')
}

if (process.argv[2]) for (const [port, old] of [[+process.argv[2], false], [+process.argv[2] + 1, true]]) start({ port, old }).then((s) => console.log('mock on', s.port, old ? 'old' : 'new'))
