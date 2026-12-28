import { useState } from 'react'
import { NavLink, Outlet, useLocation } from 'react-router-dom'
import { Activity, ArrowLeftToLine, ArrowRightToLine, BarChart3, Boxes, ChevronDown, Code2, ExternalLink, LayoutGrid, LogOut, Menu, Moon, Route, ShieldCheck, Sun, X } from 'lucide-react'
import { useAuth } from '../lib/auth'
import { cn } from '../lib/utils'

const nav = [
  { to: '/', label: 'Overview', icon: LayoutGrid, roles: ['PLATFORM_ADMIN', 'TENANT_ADMIN'] },
  { to: '/organizations', label: 'Organizations', icon: Boxes, roles: ['PLATFORM_ADMIN'] },
  { to: '/routes', label: 'API routes', icon: Route, roles: ['TENANT_ADMIN'] },
  { to: '/playground', label: 'Playground', icon: Code2, roles: ['TENANT_ADMIN'] },
  { to: '/analytics', label: 'Analytics', icon: BarChart3, roles: ['TENANT_ADMIN'] },
  { to: '/activity', label: 'Activity log', icon: Activity, roles: ['TENANT_ADMIN'] },
]

export function Brand({ compact = false }: { compact?: boolean }) { return <div className="brand"><span className="brand-mark"><ShieldCheck size={19} strokeWidth={1.9} /></span>{!compact && <span className="brand-copy"><strong>gatekeeper<span className="brand-dot">.</span></strong><small>by Pradeep</small></span>}</div> }

export function Layout({ dark, toggleTheme }: { dark: boolean; toggleTheme: () => void }) {
  const { session, signOut } = useAuth()
  const [collapsed, setCollapsed] = useState(false)
  const [mobile, setMobile] = useState(false)
  const location = useLocation()
  const current = nav.find((item) => item.to === location.pathname)?.label || 'Workspace'
  if (!session) return null
  const link = (item: typeof nav[number]) => <NavLink key={item.to} to={item.to} end={item.to === '/'} title={collapsed ? item.label : undefined} onClick={() => setMobile(false)} className={({ isActive }) => cn('nav-item', isActive && 'nav-active')}><item.icon size={18} strokeWidth={1.7} /><span>{item.label}</span>{item.to === '/playground' && <span className="nav-tag">LIVE</span>}</NavLink>
  return <div className={cn('shell', collapsed && 'shell-collapsed')}>
    {mobile && <button className="mobile-scrim" aria-label="Close navigation" onClick={() => setMobile(false)} />}
    <aside className={cn('sidebar', mobile && 'sidebar-open')}>
      <div className="sidebar-top"><Brand compact={collapsed} /><button className="icon-button mobile-close" aria-label="Close navigation" onClick={() => setMobile(false)}><X size={18}/></button></div>
      <div className="workspace"><div className="workspace-icon">P</div><div className="workspace-copy"><strong>Pradeep's workspace</strong><small>{session.role === 'PLATFORM_ADMIN' ? 'Platform admin' : 'Tenant workspace'}</small></div><ChevronDown size={15} className="workspace-chevron" /></div>
      <div className="nav-caption">WORKSPACE</div>
      <nav className="navigation">{nav.filter((item) => item.roles.includes(session.role)).map(link)}</nav>
      <div className="sidebar-spacer" />
      <div className="sidebar-note"><div className="sidebar-note-icon"><ShieldCheck size={16}/></div><div><strong>Built for control.</strong><p>Your APIs, all in one place.</p></div></div>
      <button className="collapse-button" onClick={() => setCollapsed(!collapsed)} title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}>{collapsed ? <ArrowRightToLine size={17}/> : <><ArrowLeftToLine size={17}/><span>Collapse sidebar</span></>}</button>
      <div className="user-area"><div className="avatar">{session.username.slice(0, 1).toUpperCase()}</div><div className="user-copy"><strong>{session.username}</strong><small>{session.role === 'PLATFORM_ADMIN' ? 'Platform admin' : 'Tenant admin'}</small></div><button className="icon-button" onClick={signOut} title="Sign out" aria-label="Sign out"><LogOut size={16}/></button></div>
    </aside>
    <div className="main-column"><header className="topbar"><div className="breadcrumb"><button className="icon-button mobile-menu" aria-label="Open navigation" onClick={() => setMobile(true)}><Menu size={19}/></button><span>Workspace</span><span className="breadcrumb-slash">/</span><strong>{current}</strong></div><div className="top-actions"><a className="top-docs" href="/management/" target="_blank" rel="noreferrer">Legacy console <ExternalLink size={13}/></a><span className="top-divider"/><button className="icon-button" onClick={toggleTheme} aria-label={dark ? 'Switch to light theme' : 'Switch to dark theme'}>{dark ? <Sun size={17}/> : <Moon size={17}/>}</button><div className="top-avatar">{session.username.slice(0, 1).toUpperCase()}</div></div></header><main className="content"><Outlet /></main><footer className="footer"><span>© GateKeeper by Pradeep <i>·</i> Built on Coder Army's foundation</span><span>API management, made clear.</span></footer></div>
  </div>
}
