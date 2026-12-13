import type {
  AlgorithmType,
  ApiKeySummary,
  IpRule,
  IssuedKeyResponse,
  OverviewResponse,
  RateLimitPolicy,
  RequestLog,
  SecurityEvent,
} from '../types/api';

interface InternalKey extends ApiKeySummary {
  policyId: string;
  rawKey?: string;
}

interface DemoState {
  policies: RateLimitPolicy[];
  keys: InternalKey[];
  ipRules: IpRule[];
  events: SecurityEvent[];
  logs: RequestLog[];
  buckets: Record<string, { tokens: number; lastMs: number }>;
  windows: Record<string, number[]>;
  authFailures: Record<string, number>;
  tempBans: Record<string, number>;
  nextEventId: number;
  nextLogId: number;
}

const DEMO_RAW_KEY = 'asp_live_demo_ecommerce_key_2026';

function createInitialState(): DemoState {
  const now = new Date().toISOString();
  const policies: RateLimitPolicy[] = [
    {
      policyId: '10000000-0000-0000-0000-000000000001',
      policyName: 'standard-catalog',
      algorithm: 'TOKEN_BUCKET',
      maxRequests: 60,
      windowSeconds: 60,
      burstCapacity: 20,
      refillRate: 5,
      active: true,
      createdAt: now,
    },
    {
      policyId: '10000000-0000-0000-0000-000000000002',
      policyName: 'checkout-strict',
      algorithm: 'SLIDING_WINDOW',
      maxRequests: 10,
      windowSeconds: 60,
      burstCapacity: 10,
      refillRate: 1,
      active: true,
      createdAt: now,
    },
  ];
  return {
    policies,
    keys: [
      {
        keyId: '30000000-0000-0000-0000-000000000001',
        keyPrefix: 'asp_live_demo_',
        clientName: 'Demo E-Commerce Storefront',
        policyName: 'standard-catalog',
        policyId: policies[0].policyId,
        status: 'ACTIVE',
        createdAt: now,
        rawKey: DEMO_RAW_KEY,
      },
    ],
    ipRules: [
      {
        ruleId: '40000000-0000-0000-0000-000000000001',
        cidrOrIp: '203.0.113.0/24',
        ruleType: 'BLOCK',
        reason: 'Sample known scraper subnet',
        createdAt: now,
      },
    ],
    events: [],
    logs: [],
    buckets: {},
    windows: {},
    authFailures: {},
    tempBans: {},
    nextEventId: 1,
    nextLogId: 1,
  };
}

let state: DemoState = createInitialState();

function uuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'demo-' + Math.random().toString(36).slice(2, 10) + '-' + Date.now().toString(36);
}

function ipBlockedByRules(ip: string): boolean {
  const allow = state.ipRules.some((r) => r.ruleType === 'ALLOW' && ipMatches(ip, r.cidrOrIp));
  if (allow) return false;
  return state.ipRules.some((r) => r.ruleType === 'BLOCK' && ipMatches(ip, r.cidrOrIp));
}

function ipMatches(ip: string, cidrOrIp: string): boolean {
  const trimmed = cidrOrIp.trim();
  if (!trimmed.includes('/')) return ip === trimmed;
  const [net, prefixStr] = trimmed.split('/');
  const prefix = Number(prefixStr);
  const ipNum = ipv4ToInt(ip);
  const netNum = ipv4ToInt(net);
  if (ipNum === null || netNum === null || Number.isNaN(prefix) || prefix < 0 || prefix > 32) {
    return false;
  }
  const mask = prefix === 0 ? 0 : (~0 << (32 - prefix)) >>> 0;
  return (ipNum & mask) === (netNum & mask);
}

function ipv4ToInt(ip: string): number | null {
  const parts = ip.trim().split('.').map(Number);
  if (parts.length !== 4 || parts.some((p) => Number.isNaN(p) || p < 0 || p > 255)) return null;
  return (((parts[0] << 24) | (parts[1] << 16) | (parts[2] << 8) | parts[3]) >>> 0);
}

function recordSecurityEvent(clientIp: string, path: string, eventType: string, statusCode: number, ruleTriggered: string) {
  state.events.unshift({
    eventId: state.nextEventId++,
    clientIp,
    httpMethod: 'GET',
    requestPath: path,
    eventType,
    statusCode,
    ruleTriggered,
    detectedAt: new Date().toISOString(),
  });
  if (state.events.length > 50) state.events.length = 50;
}

function recordRequestLog(clientIp: string, statusCode: number, decision: string) {
  state.logs.unshift({
    logId: state.nextLogId++,
    clientIp,
    httpMethod: 'GET',
    statusCode,
    latencyMs: Math.floor(Math.random() * 12) + 3,
    rateDecision: decision,
    loggedAt: new Date().toISOString(),
  });
  if (state.logs.length > 100) state.logs.length = 100;
}

function evaluateRateLimit(scope: string, policy: RateLimitPolicy): { allowed: boolean; remaining: number } {
  const now = Date.now();
  if (policy.algorithm === 'SLIDING_WINDOW') {
    const cutoff = now - policy.windowSeconds * 1000;
    const arr = (state.windows[scope] ?? []).filter((ts) => ts > cutoff);
    if (arr.length < policy.maxRequests) {
      arr.push(now);
      state.windows[scope] = arr;
      return { allowed: true, remaining: Math.max(0, policy.maxRequests - arr.length) };
    }
    state.windows[scope] = arr;
    return { allowed: false, remaining: 0 };
  }
  const b = state.buckets[scope] ?? { tokens: policy.burstCapacity, lastMs: now };
  const elapsedSec = Math.max(0, (now - b.lastMs) / 1000);
  let tokens = Math.min(policy.burstCapacity, b.tokens + elapsedSec * policy.refillRate);
  if (tokens >= 1) {
    tokens -= 1;
    state.buckets[scope] = { tokens, lastMs: now };
    return { allowed: true, remaining: Math.floor(tokens) };
  }
  state.buckets[scope] = { tokens, lastMs: now };
  return { allowed: false, remaining: 0 };
}

export const demoSimulator = {
  getOverview(): OverviewResponse {
    const allowed = state.logs.filter((l) => l.rateDecision === 'ALLOW').length;
    const blocked = state.events.length;
    const activeApiKeys = state.keys.filter((k) => k.status === 'ACTIVE').length;
    return {
      totalRequests: state.logs.length + blocked,
      allowedRequests: allowed,
      blockedRequests: blocked,
      activeApiKeys,
      activePolicies: state.policies.length,
      recentEvents: [...state.events],
      recentLogs: [...state.logs],
    };
  },
  listPolicies(): RateLimitPolicy[] {
    return [...state.policies];
  },
  createPolicy(payload: {
    policyName: string;
    algorithm: AlgorithmType;
    maxRequests: number;
    windowSeconds: number;
    burstCapacity: number;
    refillRate: number;
  }): RateLimitPolicy {
    const p: RateLimitPolicy = {
      policyId: uuid(),
      ...payload,
      active: true,
      createdAt: new Date().toISOString(),
    };
    state.policies.push(p);
    return p;
  },
  listKeys(): ApiKeySummary[] {
    return state.keys.map(({ policyId: _pid, rawKey: _raw, ...rest }) => rest);
  },
  issueKey(payload: { clientName: string; policyId: string }): IssuedKeyResponse {
    const policy = state.policies.find((p) => p.policyId === payload.policyId) ?? state.policies[0];
    const rawApiKey = 'asp_live_' + Math.random().toString(36).slice(2, 14) + Date.now().toString(36);
    const keyPrefix = rawApiKey.slice(0, 14);
    const item: InternalKey = {
      keyId: uuid(),
      keyPrefix,
      clientName: payload.clientName,
      policyName: policy.policyName,
      policyId: policy.policyId,
      status: 'ACTIVE',
      createdAt: new Date().toISOString(),
      rawKey: rawApiKey,
    };
    state.keys.push(item);
    return {
      keyId: item.keyId,
      keyPrefix,
      rawApiKey,
      clientName: item.clientName,
      policyName: item.policyName,
    };
  },
  revokeKey(keyId: string): void {
    state.keys = state.keys.map((k) => (k.keyId === keyId ? { ...k, status: 'REVOKED' } : k));
  },
  listIpRules(): IpRule[] {
    return [...state.ipRules];
  },
  addIpRule(payload: { cidrOrIp: string; ruleType: 'ALLOW' | 'BLOCK'; reason: string }): IpRule {
    const rule: IpRule = {
      ruleId: uuid(),
      ...payload,
      createdAt: new Date().toISOString(),
    };
    state.ipRules.push(rule);
    return rule;
  },
  deleteIpRule(ruleId: string): void {
    state.ipRules = state.ipRules.filter((r) => r.ruleId !== ruleId);
  },
  listEvents(): SecurityEvent[] {
    return [...state.events];
  },
  resetDemo(): { reset: boolean; clearedKeys: number } {
    const cleared = Object.keys(state.buckets).length + Object.keys(state.windows).length + Object.keys(state.tempBans).length;
    state.buckets = {};
    state.windows = {};
    state.authFailures = {};
    state.tempBans = {};
    return { reset: true, clearedKeys: cleared };
  },
  sendTraffic(path: string, rawApiKey: string, clientIp = '192.0.2.50'): { status: number; rem: string | null; body: string } {
    const now = Date.now();
    const banUntil = state.tempBans[clientIp];
    if ((banUntil && banUntil > now) || ipBlockedByRules(clientIp)) {
      recordSecurityEvent(clientIp, path, 'IP_BLOCKED', 403, 'ip-restriction');
      return { status: 403, rem: null, body: JSON.stringify({ status: 403, error: 'Access denied by IP restriction policy.' }) };
    }
    const matched = state.keys.find((k) => k.status === 'ACTIVE' && k.rawKey === rawApiKey.trim());
    if (!matched) {
      const fails = (state.authFailures[clientIp] ?? 0) + 1;
      state.authFailures[clientIp] = fails;
      if (fails >= 10) {
        state.tempBans[clientIp] = now + 15 * 60 * 1000;
      }
      recordSecurityEvent(clientIp, path, 'INVALID_API_KEY', 401, 'api-key-auth');
      return { status: 401, rem: null, body: JSON.stringify({ status: 401, error: 'Missing, expired, or invalid API key.' }) };
    }
    const policy = state.policies.find((p) => p.policyId === matched.policyId) ?? state.policies[0];
    const rl = evaluateRateLimit(`${matched.keyPrefix}:${path}`, policy);
    if (!rl.allowed) {
      recordSecurityEvent(clientIp, path, 'RATE_LIMIT_EXCEEDED', 429, policy.algorithm);
      recordRequestLog(clientIp, 429, 'BLOCK');
      return {
        status: 429,
        rem: '0',
        body: JSON.stringify({ status: 429, error: 'Rate limit exceeded. Retry after 1s.' }),
      };
    }
    recordRequestLog(clientIp, 200, 'ALLOW');
    const mockBody = path.includes('orders')
      ? { service: 'orders', orderId: 'ORD-2026-8841', status: 'CONFIRMED', mode: 'browser-sandbox' }
      : path.includes('payments')
      ? { service: 'payments', transactionId: 'TXN-99301', state: 'AUTHORIZED', mode: 'browser-sandbox' }
      : { service: 'catalog', items: [{ id: 'SKU-101', name: 'Mechanical Keyboard', price: 79.99 }], mode: 'browser-sandbox' };
    return { status: 200, rem: String(rl.remaining), body: JSON.stringify(mockBody) };
  },
};
