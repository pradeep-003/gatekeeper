import { Component, Suspense, lazy, useState } from 'react'
import type { ErrorInfo, ReactNode } from 'react'
import { Link, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { useAuth } from './lib/auth'
import { Layout } from './components/Layout'
import { Button } from './components/ui'
import { LoginPage } from './pages/Login'
const OverviewPage = lazy(() => import('./pages/Overview').then((m) => ({ default: m.OverviewPage })))
const AnalyticsPage = lazy(() => import('./pages/Overview').then((m) => ({ default: m.AnalyticsPage })))
const OrganizationsPage = lazy(() => import('./pages/Organizations').then((m) => ({ default: m.OrganizationsPage })))
const RoutesPage = lazy(() => import('./pages/Routes').then((m) => ({ default: m.RoutesPage })))
const ActivityPage = lazy(() => import('./pages/Routes').then((m) => ({ default: m.ActivityPage })))
const PlaygroundPage = lazy(() => import('./pages/Playground').then((m) => ({ default: m.PlaygroundPage })))

export class AppErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() { return { failed: true } }
  componentDidCatch(error: Error, info: ErrorInfo) { console.error('Dashboard error', error.name, info.componentStack) }
  render() { return this.state.failed ? <main className="fatal"><h1>Something went wrong.</h1><p>The dashboard could not render this view.</p><Button onClick={() => window.location.reload()}>Reload dashboard</Button></main> : this.props.children }
}

function Protected({ children, role }: { children: ReactNode; role?: 'PLATFORM_ADMIN' | 'TENANT_ADMIN' }) {
  const { session } = useAuth()
  const location = useLocation()
  if (!session) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  if (role && session.role !== role) return <Navigate to="/unauthorized" replace />
  return children
}

function Unauthorized() { return <div className="page"><div className="page-head"><div><div className="eyebrow">ACCESS RESTRICTED</div><h1>Not authorized</h1><p>Your account does not have permission to view this page.</p></div></div><Button asChild><Link to="/">Return to overview</Link></Button></div> }

export function App() {
  const [dark, setDark] = useState(() => localStorage.getItem('gatekeeper-theme') !== 'light')
  const toggleTheme = () => setDark((old) => { localStorage.setItem('gatekeeper-theme', old ? 'light' : 'dark'); return !old })
  return <div className={dark ? 'app dark' : 'app'}><Suspense fallback={<div className="page"><div className="skeleton h-12 w-64"/></div>}><Routes>
    <Route path="/login" element={<LoginPage />} />
    <Route element={<Protected><Layout dark={dark} toggleTheme={toggleTheme} /></Protected>}>
      <Route index element={<OverviewPage />} />
      <Route path="organizations" element={<Protected role="PLATFORM_ADMIN"><OrganizationsPage /></Protected>} />
      <Route path="routes" element={<Protected role="TENANT_ADMIN"><RoutesPage /></Protected>} />
      <Route path="playground" element={<Protected role="TENANT_ADMIN"><PlaygroundPage /></Protected>} />
      <Route path="analytics" element={<Protected role="TENANT_ADMIN"><AnalyticsPage /></Protected>} />
      <Route path="activity" element={<Protected role="TENANT_ADMIN"><ActivityPage /></Protected>} />
      <Route path="unauthorized" element={<Unauthorized />} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Route>
  </Routes></Suspense></div>
}
