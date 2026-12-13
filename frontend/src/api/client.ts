import type {
  ApiKeySummary,
  AlgorithmType,
  AuthVerifyResponse,
  GatewayTrafficResult,
  IpRule,
  IssuedKeyResponse,
  OverviewResponse,
  RateLimitPolicy,
  SecurityEvent,
} from '../types/api';

const API_ROOT = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/+$/, '') ?? '';
const ADMIN_BASE = `${API_ROOT}/api/v1/admin`;

export class ApiError extends Error {
  readonly status: number;
  readonly details?: string[];

  constructor(status: number, message: string, details?: string[]) {
    super(message);
    this.status = status;
    this.details = details;
  }
}

let inMemoryAdminToken: string | null = null;
const unauthorizedListeners = new Set<() => void>();

function notifyUnauthorized() {
  inMemoryAdminToken = null;
  unauthorizedListeners.forEach((fn) => fn());
}

async function parseErrorResponse(res: Response): Promise<ApiError> {
  const contentType = res.headers.get('content-type') ?? '';
  if (contentType.includes('application/json')) {
    try {
      const payload = (await res.json()) as { error?: string; message?: string; details?: string[] };
      const detailText = payload.details?.length ? ` (${payload.details.join(', ')})` : '';
      const msg = (payload.error || payload.message || `Request failed with HTTP ${res.status}`) + detailText;
      return new ApiError(res.status, msg, payload.details);
    } catch {
      return new ApiError(res.status, `Request failed with HTTP ${res.status}`);
    }
  }
  return new ApiError(
    res.status,
    res.status === 404
      ? 'Backend API endpoint not found (HTTP 404). Verify VITE_API_BASE_URL or server routing.'
      : `Backend returned HTTP ${res.status}.`,
  );
}

async function requestAdminJson<T>(path: string, init?: RequestInit, overrideToken?: string): Promise<T> {
  const token = overrideToken ?? inMemoryAdminToken;
  if (!token) {
    throw new ApiError(401, 'Admin authentication required.');
  }

  let res: Response;
  try {
    res = await fetch(`${ADMIN_BASE}${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        'X-Admin-Token': token,
        ...(init?.headers ?? {}),
      },
    });
  } catch {
    throw new ApiError(0, 'Unable to reach Java backend. Check that the server is running and CORS/VITE_API_BASE_URL are configured.');
  }

  if (res.status === 401) {
    if (!overrideToken) {
      notifyUnauthorized();
    }
    throw await parseErrorResponse(res);
  }

  if (!res.ok) {
    throw await parseErrorResponse(res);
  }

  if (res.status === 204) {
    return undefined as T;
  }

  const contentType = res.headers.get('content-type') ?? '';
  if (!contentType.includes('application/json')) {
    throw new ApiError(
      502,
      'Received non-JSON response instead of backend API data. Verify VITE_API_BASE_URL points to the Java gateway.',
    );
  }

  return res.json() as Promise<T>;
}

export const api = {
  getApiBaseDisplay: (): string => API_ROOT || 'Same-origin proxy (/api)',

  hasAdminToken: (): boolean => Boolean(inMemoryAdminToken),

  clearAdminToken: (): void => {
    inMemoryAdminToken = null;
  },

  subscribeUnauthorized: (fn: () => void): (() => void) => {
    unauthorizedListeners.add(fn);
    return () => {
      unauthorizedListeners.delete(fn);
    };
  },

  checkHealth: async (): Promise<{ connected: boolean; detail?: string }> => {
    const controller = new AbortController();
    const timer = window.setTimeout(() => controller.abort(), 12000);
    try {
      const res = await fetch(`${API_ROOT}/actuator/health`, {
        method: 'GET',
        cache: 'no-store',
        signal: controller.signal,
      });
      if (!res.ok) {
        return { connected: false, detail: `Health check returned HTTP ${res.status}` };
      }
      const contentType = res.headers.get('content-type') ?? '';
      if (!contentType.includes('json')) {
        return { connected: false, detail: 'Health endpoint returned HTML instead of JSON' };
      }
      const data = (await res.json()) as { status?: string };
      if (data.status === 'UP') {
        return { connected: true };
      }
      return { connected: false, detail: `Backend status: ${data.status ?? 'UNKNOWN'}` };
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        return { connected: false, detail: 'Backend health check timed out' };
      }
      return { connected: false, detail: 'Backend unreachable' };
    } finally {
      window.clearTimeout(timer);
    }
  },

  verifyAndLoginAdmin: async (token: string): Promise<AuthVerifyResponse> => {
    const trimmed = token.trim();
    if (!trimmed) {
      throw new ApiError(400, 'Please enter an Admin Token.');
    }
    const res = await requestAdminJson<AuthVerifyResponse>('/auth/verify', { method: 'GET' }, trimmed);
    if (!res.authenticated) {
      throw new ApiError(401, 'Admin authentication failed.');
    }
    inMemoryAdminToken = trimmed;
    return res;
  },

  getOverview: () => requestAdminJson<OverviewResponse>('/overview'),

  listPolicies: () => requestAdminJson<RateLimitPolicy[]>('/policies'),

  createPolicy: (payload: {
    policyName: string;
    algorithm: AlgorithmType;
    maxRequests: number;
    windowSeconds: number;
    burstCapacity: number;
    refillRate: number;
  }) =>
    requestAdminJson<RateLimitPolicy>('/policies', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  listKeys: () => requestAdminJson<ApiKeySummary[]>('/keys'),

  issueKey: (payload: { clientName: string; policyId: string }) =>
    requestAdminJson<IssuedKeyResponse>('/keys', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  revokeKey: (keyId: string) =>
    requestAdminJson<void>(`/keys/${encodeURIComponent(keyId)}`, { method: 'DELETE' }),

  listIpRules: () => requestAdminJson<IpRule[]>('/ip-rules'),

  addIpRule: (payload: { cidrOrIp: string; ruleType: 'ALLOW' | 'BLOCK'; reason: string }) =>
    requestAdminJson<IpRule>('/ip-rules', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  deleteIpRule: (ruleId: string) =>
    requestAdminJson<void>(`/ip-rules/${encodeURIComponent(ruleId)}`, { method: 'DELETE' }),

  listEvents: () => requestAdminJson<SecurityEvent[]>('/events'),

  resetDemo: () =>
    requestAdminJson<{ reset: boolean; clearedKeys: number }>('/reset-demo', {
      method: 'POST',
    }),

  sendGatewayTraffic: async (path: string, apiKey: string): Promise<GatewayTrafficResult> => {
    let res: Response;
    try {
      const headers: Record<string, string> = {};
      if (apiKey.trim()) {
        headers['X-API-Key'] = apiKey.trim();
      }
      res = await fetch(`${API_ROOT}${path}`, {
        method: 'GET',
        cache: 'no-store',
        headers,
      });
    } catch {
      throw new ApiError(0, 'Failed to reach gateway endpoint. Check backend availability and CORS configuration.');
    }

    const contentType = res.headers.get('content-type');
    const body = await res.text();
    if (contentType && contentType.includes('text/html') && body.includes('<div id="root">')) {
      throw new ApiError(
        502,
        'Request hit frontend static HTML instead of the Java gateway. Check VITE_API_BASE_URL or Nginx proxy configuration.',
      );
    }

    return {
      status: res.status,
      remainingTokens: res.headers.get('X-RateLimit-Remaining'),
      retryAfter: res.headers.get('Retry-After'),
      contentType,
      body,
    };
  },
};
