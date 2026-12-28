import { useState } from 'react'
import type { FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Braces, CircleHelp, Clock3, Play, Plus, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import { Badge, Button, Empty, ErrorPanel, Field, Input, Spinner } from '../components/ui'
import { gateway, management, message } from '../lib/api'
import type { ApiRoute } from '../lib/types'
import { formatDate } from '../lib/utils'

type Pair = { key: string; value: string }
type Result = { status: number; duration: number; body: string; headers: [string, string][] }
type History = { route: string; method: string; status: number; duration: number; at: string }
const demoEnabled = import.meta.env.DEV || import.meta.env.VITE_DEMO_ENABLED === 'true'
const restricted = /^(authorization|proxy-authorization|cookie|set-cookie|host|content-length|connection|transfer-encoding|forwarded|x-forwarded-.*|x-request-id)$/i
const sensitive = /authorization|cookie|token|secret|api[-_]?key|password/i
function renderBody(data: unknown): string {
  if (typeof data === 'string') { try { return JSON.stringify(JSON.parse(data), null, 2) } catch { return data } }
  try { return JSON.stringify(data, null, 2) ?? '' } catch { return String(data) }
}

export function PlaygroundPage() {
  const routes = useQuery({ queryKey: ['routes'], queryFn: async () => (await management.get<ApiRoute[]>('/api/tenant/routes')).data })
  const [routePk, setRoutePk] = useState(''); const [method, setMethod] = useState('GET'); const [suffix, setSuffix] = useState('items')
  const [params, setParams] = useState<Pair[]>([]); const [headers, setHeaders] = useState<Pair[]>([]); const [body, setBody] = useState('{\n  "example": true\n}')
  const [tab, setTab] = useState<'params' | 'headers' | 'body'>('params'); const [responseTab, setResponseTab] = useState<'body' | 'headers'>('body')
  const [result, setResult] = useState<Result | null>(null); const [history, setHistory] = useState<History[]>([]); const [busy, setBusy] = useState(false)
  const route = routes.data?.find((item) => String(item.id) === routePk)
  const supported = !!route && (route.pathPattern.endsWith('/**') ? !/[*?]/.test(route.pathPattern.slice(0, -3)) : !/[*?]/.test(route.pathPattern))
  const prefix = route ? route.pathPattern.endsWith('/**') ? route.pathPattern.slice(0, -3) : route.pathPattern : ''
  const path = route ? route.pathPattern.endsWith('/**') ? `${prefix}/${suffix.replace(/^\/+/, '')}` : prefix : ''
  const update = (list: Pair[], index: number, field: keyof Pair, value: string, setter: (items: Pair[]) => void) => setter(list.map((pair, i) => i === index ? { ...pair, [field]: value } : pair))
  const selectRoute = (id: string) => { setRoutePk(id); setResult(null); const found = routes.data?.find((item) => String(item.id) === id); setMethod(found?.allowedMethods.includes('GET') ? 'GET' : found?.allowedMethods[0] ?? 'GET') }
  const send = async (event: FormEvent) => {
    event.preventDefault()
    if (!route || !supported) { toast.error('Choose a supported configured route.'); return }
    if (!route.allowedMethods.includes(method)) { toast.error('This method is not allowed by the selected route.'); return }
    if (route.pathPattern.endsWith('/**') && (!/^[a-zA-Z0-9_~/-]*$/.test(suffix) || suffix.split('/').some((part) => part === '.' || part === '..'))) { toast.error('Path suffix can contain letters, numbers, hyphens, underscores and slashes.'); return }
    if (!path.startsWith('/') || path.includes('%') || path.includes('..') || path.includes('//')) { toast.error('Invalid route path.'); return }
    const requestHeaders: Record<string, string> = {}
    for (const item of headers) {
      if (!item.key && !item.value) continue
      if (!/^[a-zA-Z0-9!#$%&'*+.^_`|~-]+$/.test(item.key) || restricted.test(item.key) || /[\r\n]/.test(item.value)) { toast.error('A header is invalid or restricted by the gateway.'); return }
      requestHeaders[item.key] = item.value
    }
    let requestBody: unknown = undefined
    if (['POST', 'PUT', 'PATCH'].includes(method) && body.trim()) { try { requestBody = JSON.parse(body); requestHeaders['Content-Type'] = 'application/json' } catch { toast.error('Request body must be valid JSON.'); return } }
    const query = new URLSearchParams(); params.forEach((pair) => { if (pair.key) query.append(pair.key, pair.value) })
    setBusy(true); const start = performance.now()
    try {
      const response = await gateway.request({ url: `${path}${query.size ? `?${query}` : ''}`, method, headers: requestHeaders, data: requestBody })
      const duration = Math.round(performance.now() - start)
      const responseHeaders = Object.entries(response.headers).map(([key, value]) => [key, sensitive.test(key) ? '[redacted]' : String(value)] as [string, string])
      const resultBody = renderBody(response.data)
      setResult({ status: response.status, duration, body: resultBody.length > 100000 ? `${resultBody.slice(0, 100000)}\n… response truncated` : resultBody, headers: responseHeaders })
      setHistory((old) => [{ route: route.name, method, status: response.status, duration, at: new Date().toISOString() }, ...old].slice(0, 20))
    } catch (error) { toast.error(message(error)) } finally { setBusy(false) }
  }
  const pairs = (items: Pair[], setter: (next: Pair[]) => void) => <div className="pair-list">{items.length === 0 && <p className="muted small-copy">No {tab === 'params' ? 'query parameters' : 'custom headers'} added.</p>}{items.map((item, i) => <div className="pair-row" key={i}><Input placeholder="Key" aria-label={`${tab} key`} value={item.key} onChange={(e) => update(items, i, 'key', e.target.value, setter)}/><Input placeholder="Value" aria-label={`${tab} value`} value={item.value} onChange={(e) => update(items, i, 'value', e.target.value, setter)}/><button type="button" className="icon-button" aria-label="Remove row" onClick={() => setter(items.filter((_, index) => index !== i))}><Trash2 size={15}/></button></div>)}<Button type="button" variant="outline" size="small" onClick={() => setter([...items, { key: '', value: '' }])}><Plus size={14}/> Add {tab === 'params' ? 'parameter' : 'header'}</Button></div>
  const preset = (kind: 'get' | 'post' | 'delay' | 'error') => { setSuffix(kind === 'delay' ? 'delay' : kind === 'error' ? 'error' : 'items'); setMethod(kind === 'post' ? 'POST' : 'GET'); setParams(kind === 'delay' ? [{ key: 'ms', value: '3000' }] : []); if (kind === 'post') setTab('body') }
  const generateDemo = async () => {
    if (!route || route.routeId !== 'demo' || !route.active || route.targetBaseUrl !== 'http://127.0.0.1:8090' || !route.allowedMethods.includes('GET') || !route.pathPattern.endsWith('/**') || /[*?%\\]/.test(prefix) || prefix.includes('..') || prefix.includes('//')) { toast.error('Select the active local demo route first.'); return }
    setBusy(true)
    let sent = 0
    try {
      for (let i = 0; i < 5; i++) {
        const start = performance.now()
        const response = await gateway.get(`${prefix}/items`)
        const duration = Math.round(performance.now() - start)
        setHistory((old) => [{ route: route.name, method: 'GET', status: response.status, duration, at: new Date().toISOString() }, ...old].slice(0, 20))
        sent++
      }
      toast.success(`Sent ${sent} requests to the local demo route.`)
    } catch (error) { toast.error(message(error)) } finally { setBusy(false) }
  }
  return <div className="page"><div className="page-head"><div><div className="eyebrow">WORKSPACE <span>/</span> PLAYGROUND</div><h1>API playground<span className="heading-period">.</span></h1><p>Send a request through one of your configured gateway routes.</p></div><Badge tone="green">LIVE REQUESTS</Badge></div>
    <div className="playground-grid"><div className="playground-main"><form onSubmit={send} className="panel playground-panel"><div className="panel-heading"><div><h3>New request</h3><p>Requests use your tenant session and the selected route.</p></div><Braces size={19} className="muted"/></div>{routes.isError && <ErrorPanel text={message(routes.error)}/>}<Field label="Configured route"><select className="field-input" value={routePk} onChange={(e) => selectRoute(e.target.value)} required><option value="">Select a route</option>{routes.data?.map((item) => <option key={item.id} value={item.id}>{item.name} · {item.active ? 'active' : 'inactive'}</option>)}</select></Field>{route && !supported && <div className="inline-note">This route pattern uses a wildcard the playground cannot safely construct. Use an exact path or a trailing /** pattern.</div>}{route && !route.active && <div className="inline-note">This route is disabled; the gateway should return 404.</div>}<div className="request-bar"><select value={method} aria-label="HTTP method" onChange={(e) => setMethod(e.target.value)}>{(route?.allowedMethods ?? ['GET']).map((item) => <option key={item}>{item}</option>)}</select><div className="request-path"><span>{prefix || '/select-a-route'}</span>{route?.pathPattern.endsWith('/**') && <><span>/</span><input value={suffix} aria-label="Route path suffix" onChange={(e) => setSuffix(e.target.value)} placeholder="items"/></>}</div><Button type="submit" disabled={busy || !route || !supported}>{busy ? <Spinner/> : <><Play size={15}/> Send</>}</Button></div><div className="play-tabs">{(['params', 'headers', 'body'] as const).map((item) => <button type="button" key={item} className={tab === item ? 'active' : ''} onClick={() => setTab(item)}>{item === 'params' ? 'Params' : item === 'headers' ? 'Headers' : 'Body'}</button>)}</div>{tab === 'params' ? pairs(params, setParams) : tab === 'headers' ? <>{pairs(headers, setHeaders)}<p className="muted small-copy">Authorization, cookies and forwarding headers are managed by the gateway and cannot be set here.</p></> : <div><p className="editor-caption">JSON REQUEST BODY</p><textarea className="code-editor" spellCheck={false} value={body} onChange={(e) => setBody(e.target.value)} aria-label="JSON request body"/></div>}{demoEnabled && <div className="quick-examples"><span>DEMO PRESETS</span>{(['get', 'post', 'delay', 'error'] as const).map((item) => <button type="button" key={item} onClick={() => preset(item)}>{item === 'get' ? 'GET items' : item === 'post' ? 'POST item' : item === 'delay' ? 'Timeout' : 'Upstream error'}</button>)}</div>}</form>
      {demoEnabled && route?.routeId === 'demo' && <div className="inline-note demo-traffic"><span>Try the local demo with a bounded burst of five requests.</span><Button type="button" variant="outline" size="small" disabled={busy} onClick={() => void generateDemo()}>Generate 5 requests</Button></div>}
      <section className="panel response-panel"><div className="panel-heading"><div><h3>Response</h3><p>Inspect the result from your upstream service.</p></div>{result && <div className="response-meta"><Badge tone={result.status < 400 ? 'green' : 'red'}>{result.status}</Badge><span><Clock3 size={14}/> {result.duration} ms</span></div>}</div>{result ? <><div className="play-tabs"><button className={responseTab === 'body' ? 'active' : ''} onClick={() => setResponseTab('body')}>Body</button><button className={responseTab === 'headers' ? 'active' : ''} onClick={() => setResponseTab('headers')}>Headers</button></div>{responseTab === 'body' ? <pre className="response-code">{result.body || '(empty response)'}</pre> : <div className="response-headers">{result.headers.map(([key, value]) => <div key={key}><code>{key}</code><span>{value}</span></div>)}</div>}</> : <Empty title="Ready when you are" text="Choose a route and send a request to see the response."/>}</section></div>
    <aside><section className="panel history-panel"><div className="panel-heading"><div><h3>Request history</h3><p>Current session only.</p></div><Clock3 size={16} className="muted"/></div>{history.length ? <div className="history-list">{history.map((item, i) => <div key={`${item.at}-${i}`}><span><b className="method">{item.method}</b> {item.route}</span><span><Badge tone={item.status < 400 ? 'green' : 'red'}>{item.status}</Badge><small>{formatDate(item.at)} · {item.duration} ms</small></span></div>)}</div> : <Empty title="No requests yet" text="Your recent request metadata will appear here."/>}<div className="history-privacy"><CircleHelp size={15}/><span>History never stores headers, query values or request bodies.</span></div></section></aside></div>
  </div>
}
