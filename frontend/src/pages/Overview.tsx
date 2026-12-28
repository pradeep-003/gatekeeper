import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Activity, ArrowRight, BarChart3, CheckCircle2, Clock3, Gauge, Layers3, ShieldAlert, Waypoints } from 'lucide-react'
import { Area, AreaChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Link } from 'react-router-dom'
import { analytics, gateway, management, message } from '../lib/api'
import { useAuth } from '../lib/auth'
import type { AnalyticsOverview, ApiRoute, Audit, Organization, RecentRequest } from '../lib/types'
import { formatDate, formatNumber } from '../lib/utils'
import { Badge, Empty, ErrorPanel, Skeleton } from '../components/ui'

type Filters = { from?: string; to?: string; routeId?: string }
const tooltipStyle = { background: '#171c23', border: '1px solid #303844', borderRadius: 8, color: '#edf1f4', fontSize: 12 }
const palette = ['#80d9c3', '#7c9af3', '#e8b969', '#e58282', '#ad97e3', '#6b788b']

function useMetrics(filters: Filters = {}) {
  const { session } = useAuth()
  const enabled = session?.role === 'TENANT_ADMIN'
  const overview = useQuery({ queryKey: ['analytics', 'overview', filters], queryFn: async () => (await analytics.get<AnalyticsOverview>('/api/analytics/overview', { params: filters })).data, enabled, refetchInterval: 15000 })
  const recent = useQuery({ queryKey: ['analytics', 'recent', filters], queryFn: async () => (await analytics.get<RecentRequest[]>('/api/analytics/recent', { params: filters })).data, enabled, refetchInterval: 15000 })
  return { overview, recent }
}

function Services() {
  const health = useQuery({ queryKey: ['health'], queryFn: async () => {
    const checks = await Promise.allSettled([management.get('/health'), gateway.get('/health'), analytics.get('/health')])
    return checks.map((result, index) => {
      if (result.status !== 'fulfilled' || result.value.status !== 200) return false
      const body = result.value.data as { dbStatus?: string; appStatus?: string }
      return index === 0 ? body.dbStatus === 'UP' : body.appStatus === 'UP'
    })
  }, refetchInterval: 30000 })
  const names = ['Management', 'Gateway', 'Analytics']
  return <div className="service-list">{names.map((name, index) => <div className="service-row" key={name}><span><span className={`service-dot ${health.isLoading ? 'pending' : health.data?.[index] ? 'up' : 'down'}`}/>{name}</span><small>{health.isLoading ? 'Checking' : health.data?.[index] ? 'Responding' : 'Unavailable'}</small></div>)}</div>
}

function Stat({ label, value, detail, icon: Icon, loading }: { label: string; value: string; detail: string; icon: typeof Activity; loading?: boolean }) {
  return <div className="stat-card"><div className="stat-top"><span>{label}</span><Icon size={17}/></div>{loading ? <Skeleton className="h-9 w-24"/> : <div className="stat-value">{value}</div>}<div className="stat-detail">{detail}</div></div>
}
function ChartHeader({ title, subtitle, action }: { title: string; subtitle: string; action?: React.ReactNode }) { return <div className="panel-heading"><div><h3>{title}</h3><p>{subtitle}</p></div>{action}</div> }
function TrafficChart({ data }: { data: AnalyticsOverview['traffic'] }) {
  if (!data.length) return <Empty title="No traffic yet" text="Requests through your gateway will appear here." />
  return <div className="chart-area"><ResponsiveContainer width="100%" height="100%"><AreaChart data={data} margin={{ top: 12, right: 8, left: -24, bottom: 0 }}><defs><linearGradient id="trafficFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#80d9c3" stopOpacity={0.22}/><stop offset="95%" stopColor="#80d9c3" stopOpacity={0}/></linearGradient></defs><CartesianGrid strokeDasharray="3 5" stroke="var(--line)" vertical={false}/><XAxis dataKey="label" tickLine={false} axisLine={false} tick={{ fill: '#88939f', fontSize: 11 }} tickFormatter={(value: string) => value.slice(5)} minTickGap={22}/><YAxis allowDecimals={false} tickLine={false} axisLine={false} tick={{ fill: '#88939f', fontSize: 11 }}/><Tooltip contentStyle={tooltipStyle}/><Area type="monotone" dataKey="count" name="Requests" stroke="#80d9c3" strokeWidth={2} fill="url(#trafficFill)"/></AreaChart></ResponsiveContainer></div>
}
function StatusChart({ data }: { data: AnalyticsOverview['statusDistribution'] }) {
  if (!data.length) return <Empty title="No responses yet" text="Status codes appear after the first request." />
  return <div className="status-chart"><div className="donut"><ResponsiveContainer width="100%" height="100%"><PieChart><Pie data={data} dataKey="count" nameKey="label" innerRadius={51} outerRadius={70} paddingAngle={3} stroke="none">{data.map((entry, i) => <Cell key={entry.label} fill={palette[i % palette.length]}/>)}</Pie><Tooltip contentStyle={tooltipStyle}/></PieChart></ResponsiveContainer><div className="donut-center"><strong>{formatNumber(data.reduce((sum, item) => sum + item.count, 0))}</strong><small>RESPONSES</small></div></div><div className="status-legend">{data.map((entry, i) => <div key={entry.label}><span><i style={{ background: palette[i % palette.length] }}/>{entry.label}</span><strong>{formatNumber(entry.count)}</strong></div>)}</div></div>
}
function ActivityList({ items }: { items: Audit[] }) { return items.length ? <div className="activity-list">{items.slice(0, 5).map((item) => <div className="activity-item" key={item.id}><span className="activity-icon"><Activity size={15}/></span><div><strong>{item.action.replaceAll('_', ' ').toLowerCase()}</strong><p>{item.resourceType.replaceAll('_', ' ').toLowerCase()} · {item.resourceId}</p></div><small>{formatDate(item.createdAt)}</small></div>)}</div> : <Empty title="Nothing to report" text="Changes to your workspace will show up here." /> }

export function OverviewPage() {
  const { session } = useAuth()
  const tenant = session?.role === 'TENANT_ADMIN'
  const orgs = useQuery({ queryKey: ['organizations'], queryFn: async () => (await management.get<Organization[]>('/api/platform/organizations')).data, enabled: !tenant })
  const routes = useQuery({ queryKey: ['routes'], queryFn: async () => (await management.get<ApiRoute[]>('/api/tenant/routes')).data, enabled: tenant })
  const audits = useQuery({ queryKey: ['audit'], queryFn: async () => (await management.get<Audit[]>('/api/tenant/audit-records')).data, enabled: tenant })
  const { overview } = useMetrics()
  const data = overview.data
  return <div className="page"><div className="page-head"><div><div className="eyebrow">YOUR WORKSPACE <span>/</span> OVERVIEW</div><h1>Good to see you<span className="heading-period">.</span></h1><p>Here's what's happening across your API infrastructure.</p></div><div className="head-meta"><span className="live-dot"/> LIVE WORKSPACE</div></div>
    <div className="notice-bar"><span className="notice-icon"><ShieldAlert size={16}/></span><span><strong>Built for a clearer view.</strong> {tenant ? 'Traffic insights are scoped to your organization.' : 'Manage organizations and keep your platform running smoothly.'}</span><Link to={tenant ? '/routes' : '/organizations'}>Explore workspace <ArrowRight size={14}/></Link></div>
    <div className="section-label"><h2>At a glance</h2><span>{tenant ? 'LAST 7 DAYS' : 'PLATFORM OVERVIEW'}</span></div>
    {tenant ? <div className="stats-grid"><Stat label="Total requests" value={data ? formatNumber(data.totalRequests) : '—'} detail={overview.isError ? 'Analytics unavailable' : 'Across your routes'} icon={Activity} loading={overview.isLoading}/><Stat label="Active routes" value={routes.data ? String(routes.data.filter((r) => r.active).length) : '—'} detail={routes.isError ? 'Management unavailable' : `${routes.data?.length ?? 0} routes configured`} icon={Waypoints} loading={routes.isLoading}/><Stat label="Avg. response time" value={data ? `${Math.round(data.averageLatencyMs)} ms` : '—'} detail={data ? `P95 ${data.p95LatencyMs} ms` : 'Analytics unavailable'} icon={Clock3} loading={overview.isLoading}/><Stat label="Success rate" value={data && data.totalRequests ? `${(100 * data.successfulRequests / data.totalRequests).toFixed(1)}%` : '—'} detail={data ? `${formatNumber(data.failedRequests)} unsuccessful` : 'Analytics unavailable'} icon={Gauge} loading={overview.isLoading}/></div> : <div className="stats-grid platform-stats"><Stat label="Organizations" value={orgs.data ? formatNumber(orgs.data.length) : '—'} detail={orgs.isError ? 'Management unavailable' : 'Total in workspace'} icon={Layers3} loading={orgs.isLoading}/><Stat label="Active organizations" value={orgs.data ? formatNumber(orgs.data.filter((o) => o.status === 'ACTIVE').length) : '—'} detail="Ready to manage APIs" icon={CheckCircle2} loading={orgs.isLoading}/><Stat label="Pending setup" value={orgs.data ? formatNumber(orgs.data.filter((o) => o.status === 'PENDING').length) : '—'} detail="Organizations awaiting activation" icon={Clock3} loading={orgs.isLoading}/><Stat label="Request analytics" value="—" detail="Available in tenant workspaces" icon={BarChart3}/></div>}
    {tenant && overview.isError && <ErrorPanel text={message(overview.error)} retry={() => void overview.refetch()}/>}
    <div className="overview-grid"><section className="panel traffic-panel"><ChartHeader title="Request traffic" subtitle={tenant ? 'A closer look at your gateway activity.' : 'Traffic is available to tenant administrators.'} action={<span className="period-pill">Last 7 days</span>}/>{tenant && data ? <TrafficChart data={data.traffic}/> : tenant && overview.isLoading ? <Skeleton className="h-56 w-full"/> : <Empty title={tenant ? 'Analytics unavailable' : 'Tenant-level insights'} text={tenant ? 'Check the analytics service and try again.' : 'Sign in as a tenant administrator to view request traffic.'}/>}</section><section className="panel status-panel"><ChartHeader title="Service health" subtitle="Live status of core services."/><Services/><div className="service-note"><span className="service-note-icon"><Activity size={15}/></span><p>Endpoint availability is checked every 30 seconds. Management includes its database check.</p></div></section></div>
    <div className="overview-bottom"><section className="panel"><ChartHeader title={tenant ? 'Recent activity' : 'Organizations'} subtitle={tenant ? 'The latest changes in your workspace.' : 'Manage the teams connected to your platform.'} action={<Link className="text-link" to={tenant ? '/activity' : '/organizations'}>View all <ArrowRight size={14}/></Link>}/>{tenant ? audits.isLoading ? <Skeleton className="h-36 w-full"/> : audits.isError ? <ErrorPanel text={message(audits.error)}/> : <ActivityList items={audits.data ?? []}/> : orgs.isLoading ? <Skeleton className="h-36 w-full"/> : orgs.data?.length ? <div className="activity-list">{orgs.data.slice(0, 4).map((org) => <div className="activity-item" key={org.id}><span className="activity-icon"><Layers3 size={15}/></span><div><strong>{org.name}</strong><p>/{org.slug}</p></div><Badge tone={org.status === 'ACTIVE' ? 'green' : org.status === 'PENDING' ? 'amber' : 'red'}>{org.status}</Badge></div>)}</div> : <Empty title="No organizations yet" text="Create an organization to get started."/>}</section><section className="panel"><ChartHeader title="Response status" subtitle="A breakdown of gateway responses."/>{tenant && data ? <StatusChart data={data.statusDistribution}/> : <Empty title={tenant ? 'No data available' : 'Tenant-level insights'} text={tenant ? 'Response data will appear when analytics is available.' : 'Response metrics are available to tenant admins.'}/>}</section></div>
  </div>
}

export function AnalyticsPage() {
  const today = new Date(); const start = new Date(Date.now() - 7 * 86400000)
  const dateInput = (d: Date) => d.toISOString().slice(0, 10)
  const [from, setFrom] = useState(dateInput(start)); const [to, setTo] = useState(dateInput(today)); const [routeId, setRouteId] = useState('')
  const routes = useQuery({ queryKey: ['routes'], queryFn: async () => (await management.get<ApiRoute[]>('/api/tenant/routes')).data })
  const validRange = !!from && !!to && from <= to && (Date.parse(to) - Date.parse(from)) <= 89 * 86400000
  const filters: Filters = validRange ? { from: `${from}T00:00:00Z`, to: new Date(Date.parse(`${to}T00:00:00Z`) + 86400000).toISOString(), ...(routeId ? { routeId } : {}) } : {}
  const { overview, recent } = useMetrics(filters)
  const data = validRange ? overview.data : undefined
  return <div className="page"><div className="page-head"><div><div className="eyebrow">WORKSPACE <span>/</span> ANALYTICS</div><h1>Traffic analytics<span className="heading-period">.</span></h1><p>Understand the requests flowing through your gateway.</p></div><div className="head-meta"><span className="live-dot"/> AUTO-REFRESHES</div></div>
    <div className="filter-bar"><label>From <input type="date" className="filter-input" value={from} onChange={(e) => setFrom(e.target.value)}/></label><label>To <input type="date" className="filter-input" value={to} onChange={(e) => setTo(e.target.value)}/></label><label>Route <select className="filter-input" value={routeId} onChange={(e) => setRouteId(e.target.value)}><option value="">All routes</option>{routes.data?.map((route) => <option value={route.routeId} key={route.id}>{route.name}</option>)}</select></label><span className="filter-note">UTC · max 90 days</span></div>
    {!validRange && <ErrorPanel text="Choose a valid date range of at most 90 days."/>}{validRange && overview.isError && <ErrorPanel text={message(overview.error)} retry={() => void overview.refetch()}/>}
    <div className="stats-grid"><Stat label="Total requests" value={data ? formatNumber(data.totalRequests) : '—'} detail="Selected period" icon={Activity} loading={overview.isLoading}/><Stat label="Success / errors" value={data ? `${formatNumber(data.successfulRequests)} / ${formatNumber(data.failedRequests)}` : '—'} detail="Responses below / at least 400" icon={CheckCircle2} loading={overview.isLoading}/><Stat label="Average latency" value={data ? `${Math.round(data.averageLatencyMs)} ms` : '—'} detail={data ? `P95 ${data.p95LatencyMs} ms` : 'No data'} icon={Clock3} loading={overview.isLoading}/><Stat label="Rate limited" value={data ? formatNumber(data.rateLimitedRequests) : '—'} detail="HTTP 429 responses" icon={Gauge} loading={overview.isLoading}/></div>
    <div className="overview-grid"><section className="panel"><ChartHeader title="Request traffic" subtitle="Daily gateway requests in UTC."/>{data ? <TrafficChart data={data.traffic}/> : <Empty title="No chart to show" text="Check the date range and service availability."/>}</section><section className="panel"><ChartHeader title="Status distribution" subtitle="Responses by HTTP status code."/>{data ? <StatusChart data={data.statusDistribution}/> : <Empty title="No chart to show" text="Metrics are currently unavailable."/>}</section></div>
    <div className="overview-bottom"><section className="panel"><ChartHeader title="Requests by route" subtitle="Traffic in the selected time range."/>{data?.perRoute.length ? <div className="route-breakdown">{data.perRoute.map((item) => <div key={item.label}><span><RouteMark/> {item.label}</span><strong>{formatNumber(item.count)}</strong></div>)}</div> : <Empty title="No route traffic" text="Run a request through a route to see its activity."/>}</section><section className="panel"><ChartHeader title="Recent requests" subtitle="Most recent 100 requests; metadata only."/>{recent.isError ? <ErrorPanel text={message(recent.error)}/> : recent.data?.length ? <div className="recent-list">{recent.data.slice(0, 8).map((item) => <div key={item.requestId}><span><b className="method">{item.method}</b> {item.routeId}</span><span><Badge tone={item.status < 400 ? 'green' : 'red'}>{item.status}</Badge> <small>{item.durationMs} ms</small></span></div>)}</div> : <Empty title="No requests yet" text="Gateway request metadata will appear here."/>}</section></div>
  </div>
}
function RouteMark() { return <span className="route-mark">↗</span> }
