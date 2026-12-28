import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { login, setAccessToken } from './api'
import type { Role } from './types'

interface Session { username: string; role: Role; organizationId: number | null; expiresAt: number }
interface AuthContextValue { session: Session | null; signIn: (username: string, password: string) => Promise<void>; signOut: () => void }
const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const queryClient = useQueryClient()
  const signOut = useCallback(() => { setAccessToken(null); setSession(null); queryClient.clear() }, [queryClient])
  const signIn = useCallback(async (username: string, password: string) => {
    const data = await login(username, password)
    if (data.role !== 'PLATFORM_ADMIN' && data.role !== 'TENANT_ADMIN') throw new Error('This account cannot use the dashboard.')
    queryClient.clear()
    setAccessToken(data.token)
    setSession({ username, role: data.role, organizationId: data.organizationId, expiresAt: Date.now() + data.expiresInSeconds * 1000 })
  }, [queryClient])
  useEffect(() => {
    const expired = () => { signOut(); toast.info('Your session has expired. Please sign in again.') }
    window.addEventListener('gatekeeper:expired', expired)
    return () => window.removeEventListener('gatekeeper:expired', expired)
  }, [signOut])
  useEffect(() => {
    if (!session) return
    const timer = window.setTimeout(() => { signOut(); toast.info('Your session has expired. Please sign in again.') }, Math.max(0, session.expiresAt - Date.now()))
    return () => window.clearTimeout(timer)
  }, [session, signOut])
  const value = useMemo(() => ({ session, signIn, signOut }), [session, signIn, signOut])
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
export function useAuth() { const context = useContext(AuthContext); if (!context) throw new Error('Missing auth provider'); return context }
