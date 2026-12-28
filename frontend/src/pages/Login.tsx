import { useState } from 'react'
import type { FormEvent } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { ArrowRight, Check, Eye, EyeOff, LockKeyhole, ShieldCheck, TerminalSquare } from 'lucide-react'
import { toast } from 'sonner'
import { Brand } from '../components/Layout'
import { Button, Input, Spinner } from '../components/ui'
import { useAuth } from '../lib/auth'
import { message } from '../lib/api'

export function LoginPage() {
  const { session, signIn } = useAuth()
  const navigate = useNavigate()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [visible, setVisible] = useState(false)
  const [busy, setBusy] = useState(false)
  if (session) return <Navigate to="/" replace />
  const submit = async (event: FormEvent) => { event.preventDefault(); setBusy(true); try { await signIn(username.trim(), password); setPassword(''); navigate('/', { replace: true }) } catch (error) { toast.error(message(error)) } finally { setBusy(false) } }
  return <div className="login-shell"><section className="login-aside"><Brand /><div className="login-aside-content"><div className="eyebrow"><span className="eyebrow-dot"/> YOUR API CONTROL PLANE</div><h1>Every request.<br/><span>One clear view.</span></h1><p>Bring your APIs, teams, and traffic together in one thoughtfully designed workspace.</p><div className="login-visual"><div className="visual-top"><span><i/><i/><i/></span><small>GATEKEEPER / WORKSPACE</small><ShieldCheck size={16}/></div><div className="visual-body"><div className="visual-icon"><TerminalSquare size={20}/></div><div><strong>Your gateway, under control</strong><p>Configure routes, inspect traffic, and build with confidence.</p></div></div><div className="visual-divider"/><div className="visual-row"><span><Check size={14}/> Tenant-aware routing</span><span><Check size={14}/> Real-time visibility</span></div></div></div><div className="login-aside-footer">A developer workspace by Pradeep <span>·</span> Built on Coder Army's foundation</div></section><section className="login-main"><div className="login-mobile-brand"><Brand /></div><div className="login-form-wrap"><div className="login-icon"><LockKeyhole size={19}/></div><div className="eyebrow muted-eyebrow">WELCOME TO GATEKEEPER</div><h2>Sign in to your workspace</h2><p className="login-intro">Your APIs are waiting. Enter your credentials to continue.</p><form onSubmit={submit} className="login-form"><label className="field"><span>Username</span><Input autoComplete="username" placeholder="Enter your username" value={username} onChange={(e) => setUsername(e.target.value)} required /></label><label className="field"><span>Password</span><div className="password-wrap"><Input type={visible ? 'text' : 'password'} autoComplete="current-password" placeholder="Enter your password" value={password} onChange={(e) => setPassword(e.target.value)} required/><button type="button" aria-label={visible ? 'Hide password' : 'Show password'} onClick={() => setVisible(!visible)}>{visible ? <EyeOff size={17}/> : <Eye size={17}/>}</button></div></label><Button type="submit" disabled={busy} className="login-submit">{busy ? <Spinner/> : <>Sign in <ArrowRight size={16}/></>}</Button></form><p className="login-security"><ShieldCheck size={14}/> Secure access to your GateKeeper workspace</p></div><p className="login-bottom">GateKeeper by Pradeep <span>·</span> API management platform</p></section></div>
}
