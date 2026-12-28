import React from 'react'
import ReactDOM from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter } from 'react-router-dom'
import { Toaster } from 'sonner'
import { AuthProvider } from './lib/auth'
import { App, AppErrorBoundary } from './App'
import './styles.css'

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false, staleTime: 10_000 } } })
ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode><AppErrorBoundary><QueryClientProvider client={queryClient}><BrowserRouter><AuthProvider><App /><Toaster theme="dark" richColors position="bottom-right" /></AuthProvider></BrowserRouter></QueryClientProvider></AppErrorBoundary></React.StrictMode>,
)
