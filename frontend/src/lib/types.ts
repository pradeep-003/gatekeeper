export type Role = 'PLATFORM_ADMIN' | 'TENANT_ADMIN' | 'GATEWAY_SERVICE'
export interface LoginResponse { token: string; tokenType: string; expiresInSeconds: number; role: Role; organizationId: number | null }
export interface Organization { id: number; name: string; slug: string; status: 'PENDING' | 'ACTIVE' | 'SUSPENDED' | 'DELETED'; createdAt: string; updatedAt: string }
export interface TenantAdmin { id: number; organizationId: number; username: string; enabled: boolean }
export interface HeaderRule { id?: number; direction: 'REQUEST' | 'RESPONSE'; action: 'ADD' | 'REMOVE'; headerName: string; headerValue: string | null }
export interface ApiRoute { id: number; organizationId: number; routeId: string; name: string; pathPattern: string; targetBaseUrl: string; targetPathPrefix: string; requestsPerMinute: number | null; responseTimeoutMs: number; idempotencyEnabled: boolean; active: boolean; configurationVersion: number; allowedMethods: string[]; headerRules: HeaderRule[]; createdAt: string; updatedAt: string }
export type RouteInput = Omit<ApiRoute, 'id' | 'organizationId' | 'configurationVersion' | 'createdAt' | 'updatedAt'>
export interface RouteVersion { id: number; routeId: string; versionNumber: number; changeType: string; configurationSnapshot: string; createdAt: string }
export interface Audit { id: number; actor: string; action: string; resourceType: string; resourceId: string; correlationId: string | null; durationMs: number; result: string; details: string; createdAt: string }
export interface Bucket { label: string; count: number }
export interface AnalyticsOverview { totalRequests: number; successfulRequests: number; failedRequests: number; rateLimitedRequests: number; averageLatencyMs: number; p95LatencyMs: number; statusDistribution: Bucket[]; perRoute: Bucket[]; traffic: Bucket[] }
export interface RecentRequest { requestId: string; routeId: string; method: string; status: number; durationMs: number; timestamp: string }
