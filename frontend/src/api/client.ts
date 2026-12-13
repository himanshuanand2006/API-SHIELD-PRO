import type {
  ApiKeySummary,
  AlgorithmType,
  IpRule,
  IssuedKeyResponse,
  OverviewResponse,
  RateLimitPolicy,
  SecurityEvent,
} from '../types/api';
import { demoSimulator } from './demoSimulator';

const API_ROOT = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/+$/, '') ?? '';
const BASE = `${API_ROOT}/api/v1/admin`;

export type RuntimeMode = 'live' | 'sandbox';

let currentMode: RuntimeMode = 'live';
const listeners = new Set<(mode: RuntimeMode) => void>();

function setRuntimeMode(mode: RuntimeMode) {
  if (currentMode !== mode) {
    currentMode = mode;
    listeners.forEach((fn) => fn(mode));
  }
}

async function withFallback<T>(remoteCall: () => Promise<T>, fallbackCall: () => T): Promise<T> {
  if (currentMode === 'sandbox') {
    return fallbackCall();
  }
  try {
    const res = await remoteCall();
    setRuntimeMode('live');
    return res;
  } catch {
    setRuntimeMode('sandbox');
    return fallbackCall();
  }
}

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(init?.headers ?? {}) },
    ...init,
  });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}: ${await res.text()}`);
  }
  if (res.status === 204) {
    return undefined as T;
  }
  const contentType = res.headers.get('content-type') ?? '';
  if (!contentType.includes('application/json')) {
    throw new Error('Non-JSON response from static host');
  }
  return res.json() as Promise<T>;
}

export const api = {
  getMode: (): RuntimeMode => currentMode,
  subscribeMode: (fn: (mode: RuntimeMode) => void): (() => void) => {
    listeners.add(fn);
    return () => {
      listeners.delete(fn);
    };
  },
  retryLiveBackend: async (): Promise<boolean> => {
    try {
      await requestJson<OverviewResponse>(`${BASE}/overview`);
      setRuntimeMode('live');
      return true;
    } catch {
      setRuntimeMode('sandbox');
      return false;
    }
  },
  getOverview: () =>
    withFallback(
      () => requestJson<OverviewResponse>(`${BASE}/overview`),
      () => demoSimulator.getOverview(),
    ),
  listPolicies: () =>
    withFallback(
      () => requestJson<RateLimitPolicy[]>(`${BASE}/policies`),
      () => demoSimulator.listPolicies(),
    ),
  createPolicy: (payload: {
    policyName: string;
    algorithm: AlgorithmType;
    maxRequests: number;
    windowSeconds: number;
    burstCapacity: number;
    refillRate: number;
  }) =>
    withFallback(
      () =>
        requestJson<RateLimitPolicy>(`${BASE}/policies`, {
          method: 'POST',
          body: JSON.stringify(payload),
        }),
      () => demoSimulator.createPolicy(payload),
    ),
  listKeys: () =>
    withFallback(
      () => requestJson<ApiKeySummary[]>(`${BASE}/keys`),
      () => demoSimulator.listKeys(),
    ),
  issueKey: (payload: { clientName: string; policyId: string }) =>
    withFallback(
      () =>
        requestJson<IssuedKeyResponse>(`${BASE}/keys`, {
          method: 'POST',
          body: JSON.stringify(payload),
        }),
      () => demoSimulator.issueKey(payload),
    ),
  revokeKey: (keyId: string) =>
    withFallback(
      () => requestJson<void>(`${BASE}/keys/${keyId}`, { method: 'DELETE' }),
      () => demoSimulator.revokeKey(keyId),
    ),
  listIpRules: () =>
    withFallback(
      () => requestJson<IpRule[]>(`${BASE}/ip-rules`),
      () => demoSimulator.listIpRules(),
    ),
  addIpRule: (payload: { cidrOrIp: string; ruleType: 'ALLOW' | 'BLOCK'; reason: string }) =>
    withFallback(
      () =>
        requestJson<IpRule>(`${BASE}/ip-rules`, {
          method: 'POST',
          body: JSON.stringify(payload),
        }),
      () => demoSimulator.addIpRule(payload),
    ),
  deleteIpRule: (ruleId: string) =>
    withFallback(
      () => requestJson<void>(`${BASE}/ip-rules/${ruleId}`, { method: 'DELETE' }),
      () => demoSimulator.deleteIpRule(ruleId),
    ),
  listEvents: () =>
    withFallback(
      () => requestJson<SecurityEvent[]>(`${BASE}/events`),
      () => demoSimulator.listEvents(),
    ),
  resetDemo: () =>
    withFallback(
      () => requestJson<{ reset: boolean; clearedKeys: number }>(`${BASE}/reset-demo`, { method: 'POST' }),
      () => demoSimulator.resetDemo(),
    ),
  sendGatewayTraffic: async (path: string, apiKey: string): Promise<{ status: number; rem: string | null; body: string }> => {
    if (currentMode === 'sandbox') {
      return demoSimulator.sendTraffic(path, apiKey);
    }
    try {
      const res = await fetch(`${API_ROOT}${path}`, {
        headers: apiKey ? { 'X-API-Key': apiKey } : {},
      });
      const contentType = res.headers.get('content-type') ?? '';
      if (res.status === 404 && !contentType.includes('application/json')) {
        setRuntimeMode('sandbox');
        return demoSimulator.sendTraffic(path, apiKey);
      }
      return {
        status: res.status,
        rem: res.headers.get('X-RateLimit-Remaining'),
        body: await res.text(),
      };
    } catch {
      setRuntimeMode('sandbox');
      return demoSimulator.sendTraffic(path, apiKey);
    }
  },
};
