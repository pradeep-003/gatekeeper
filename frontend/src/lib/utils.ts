import { clsx, type ClassValue } from 'clsx'
import { twMerge } from 'tailwind-merge'
export function cn(...values: ClassValue[]) { return twMerge(clsx(values)) }
export function formatDate(value: string) { const d = new Date(value); return Number.isNaN(d.valueOf()) ? '—' : d.toLocaleString(undefined, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' }) }
export function formatNumber(value: number) { return new Intl.NumberFormat().format(value) }
