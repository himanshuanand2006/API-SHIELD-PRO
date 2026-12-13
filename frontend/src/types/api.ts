export type AlgorithmType = 'TOKEN_BUCKET' | 'SLIDING_WINDOW';

export interface RateLimitPolicy {
  policyId: string;
  policyName: string;
  algorithm: AlgorithmType;
  maxRequests: number;
  windowSeconds: number;
  burstCapacity: number;
  refillRate: number;
  active: boolean;
  createdAt?: string;
}

export interface ApiKeySummary {
  keyId: string;
  keyPrefix: string;
  clientName: string;
  policyName: string;
  status: string;
  createdAt: string;
}

export interface IssuedKeyResponse {
  keyId: string;
  keyPrefix: string;
  rawApiKey: string;
  clientName: string;
  policyName: string;
}

export interface IpRule {
  ruleId: string;
  cidrOrIp: string;
  ruleType: 'ALLOW' | 'BLOCK';
  reason?: string;
  expiresAt?: string;
  createdAt?: string;
}

export interface SecurityEvent {
  eventId: number;
  clientIp: string;
  httpMethod: string;
  requestPath: string;
  eventType: string;
  statusCode: number;
  ruleTriggered?: string;
  detectedAt: string;
}

export interface RequestLog {
  logId: number;
  clientIp: string;
  httpMethod: string;
  statusCode: number;
  latencyMs: number;
  rateDecision: string;
  loggedAt: string;
}

export interface OverviewResponse {
  totalRequests: number;
  allowedRequests: number;
  blockedRequests: number;
  activeApiKeys: number;
  activePolicies: number;
  recentEvents: SecurityEvent[];
  recentLogs: RequestLog[];
}

export interface AuthVerifyResponse {
  authenticated: boolean;
  role: string;
}

export interface GatewayTrafficResult {
  status: number;
  remainingTokens: string | null;
  retryAfter: string | null;
  contentType: string | null;
  body: string;
}

export type BackendConnectionState = 'checking' | 'connected' | 'disconnected';
