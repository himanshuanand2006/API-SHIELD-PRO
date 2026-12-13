import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api/client';
import type { GatewayTrafficResult, OverviewResponse } from '../types/api';

interface DashboardOverviewPageProps {
  onHealthChange?: () => void;
}

export const DashboardOverviewPage: React.FC<DashboardOverviewPageProps> = ({ onHealthChange }) => {
  const [data, setData] = useState<OverviewResponse | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string>('');
  const [actionNotice, setActionNotice] = useState<string>('');

  const [simKey, setSimKey] = useState<string>('');
  const [simPath, setSimPath] = useState<string>('/api/products');
  const [simOutput, setSimOutput] = useState<string>(
    'Enter an active X-API-Key (issued in the API Keys tab) or test an invalid/missing key against the real Java gateway.',
  );
  const [simHeaders, setSimHeaders] = useState<string>('');
  const [simError, setSimError] = useState<string>('');
  const [simRunning, setSimRunning] = useState<boolean>(false);
  const [confirmingReset, setConfirmingReset] = useState<boolean>(false);

  const refresh = useCallback(async () => {
    try {
      const res = await api.getOverview();
      setData(res);
      setError('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load telemetry from backend.');
      onHealthChange?.();
    } finally {
      setLoading(false);
    }
  }, [onHealthChange]);

  useEffect(() => {
    refresh();
    const id = setInterval(refresh, 5000);
    return () => clearInterval(id);
  }, [refresh]);

  const formatHeaders = (r: GatewayTrafficResult): string => {
    const parts = [`HTTP ${r.status}`];
    if (r.remainingTokens !== null) parts.push(`X-RateLimit-Remaining: ${r.remainingTokens}`);
    if (r.retryAfter !== null) parts.push(`Retry-After: ${r.retryAfter}s`);
    if (r.contentType) parts.push(`Content-Type: ${r.contentType}`);
    return parts.join(' | ');
  };

  const runSingleRequest = async (keyToSend: string, label: string) => {
    if (simRunning) return;
    setSimRunning(true);
    setSimError('');
    setActionNotice('');
    setSimHeaders('');
    setSimOutput(`Sending ${label} to ${simPath}...`);
    try {
      const r = await api.sendGatewayTraffic(simPath, keyToSend);
      setSimHeaders(formatHeaders(r));
      setSimOutput(r.body || '(Empty response body)');
      await refresh();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Gateway request failed.';
      setSimError(msg);
      setSimOutput('Request could not reach the gateway.');
      onHealthChange?.();
    } finally {
      setSimRunning(false);
    }
  };

  const runBurst = async () => {
    if (simRunning) return;
    if (!simKey.trim()) {
      setSimError('Enter a valid X-API-Key first before running a rate-limit burst test.');
      return;
    }
    setSimRunning(true);
    setSimError('');
    setActionNotice('');
    setSimHeaders('');
    setSimOutput(`Sending 25 concurrent burst requests to ${simPath} via real gateway...`);
    try {
      const results = await Promise.all(
        Array.from({ length: 25 }, () => api.sendGatewayTraffic(simPath, simKey.trim())),
      );
      const counts: Record<number, number> = {};
      for (const r of results) {
        counts[r.status] = (counts[r.status] || 0) + 1;
      }
      const throttledSample = results.find((r) => r.status === 429) ?? results[results.length - 1];
      const summary = Object.entries(counts)
        .map(([code, count]) => `HTTP ${code}: ${count}`)
        .join(' | ');
      if (throttledSample) {
        setSimHeaders(`Burst summary -> ${summary} | Sample response: ${formatHeaders(throttledSample)}`);
        setSimOutput(throttledSample.body || summary);
      }
      await refresh();
    } catch (err) {
      setSimError(err instanceof Error ? err.message : 'Burst request failed.');
      onHealthChange?.();
    } finally {
      setSimRunning(false);
    }
  };

  const runBruteForce = async () => {
    if (simRunning) return;
    setSimRunning(true);
    setSimError('');
    setActionNotice('');
    setSimHeaders('');
    setSimOutput(`Sending 12 unauthorized requests with invalid keys to ${simPath}...`);
    try {
      const counts: Record<number, number> = {};
      let lastResult: GatewayTrafficResult | null = null;
      for (let i = 0; i < 12; i++) {
        const r = await api.sendGatewayTraffic(simPath, `invalid_probe_${i}`);
        counts[r.status] = (counts[r.status] || 0) + 1;
        lastResult = r;
      }
      const summary = Object.entries(counts)
        .map(([code, count]) => `HTTP ${code}: ${count}`)
        .join(' | ');
      setSimHeaders(`Brute-Force summary -> ${summary}`);
      setSimOutput(lastResult?.body || summary);
      await refresh();
    } catch (err) {
      setSimError(err instanceof Error ? err.message : 'Brute-force probe failed.');
      onHealthChange?.();
    } finally {
      setSimRunning(false);
    }
  };

  const executeResetDemo = async () => {
    if (simRunning) return;
    setSimRunning(true);
    setSimError('');
    setActionNotice('');
    try {
      const res = await api.resetDemo();
      setConfirmingReset(false);
      setActionNotice(`Redis rate-limit buckets and temporary IP bans cleared (${res.clearedKeys} keys removed).`);
      setSimHeaders('POST /api/v1/admin/reset-demo -> HTTP 200');
      setSimOutput(JSON.stringify(res));
      await refresh();
    } catch (err) {
      setSimError(err instanceof Error ? err.message : 'Failed to reset Redis state.');
    } finally {
      setSimRunning(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-2xl font-bold text-slate-900">Traffic &amp; Security Overview</h2>
          <p className="text-sm text-slate-500">Real-time API gateway telemetry &amp; protection metrics from PostgreSQL and Redis</p>
        </div>
        <button
          type="button"
          disabled={loading}
          onClick={refresh}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
        >
          {loading ? 'Loading...' : 'Refresh Telemetry'}
        </button>
      </div>

      {error && (
        <div className="p-4 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm">
          Unable to load gateway telemetry: {error}
        </div>
      )}

      {actionNotice && (
        <div className="p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-medium">
          {actionNotice}
        </div>
      )}

      {loading && !data ? (
        <div className="bg-white rounded-lg border border-slate-200 p-6 text-sm text-slate-500">
          Loading real-time telemetry from Java backend...
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
          <StatCard label="Total Requests" value={data?.totalRequests ?? 0} tone="navy" />
          <StatCard label="Allowed Proxied" value={data?.allowedRequests ?? 0} tone="green" />
          <StatCard label="Blocked (401/403/429)" value={data?.blockedRequests ?? 0} tone="red" />
          <StatCard label="Active API Keys" value={data?.activeApiKeys ?? 0} tone="slate" />
          <StatCard label="Active Policies" value={data?.activePolicies ?? 0} tone="navy" />
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-base font-bold text-slate-900">Live Gateway Traffic Tester</h3>
            <p className="text-xs text-slate-500">
              Sends real HTTP requests through Spring Cloud Gateway, Redis Lua rate limiters, and the upstream mock API
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <select
              value={simPath}
              onChange={(e) => setSimPath(e.target.value)}
              className="border rounded px-2.5 py-1.5 text-xs font-mono bg-slate-50"
            >
              <option value="/api/products">GET /api/products</option>
              <option value="/api/orders">GET /api/orders</option>
              <option value="/api/payments">GET /api/payments</option>
              <option value="/api/auth">GET /api/auth</option>
            </select>
            <input
              type="text"
              value={simKey}
              onChange={(e) => setSimKey(e.target.value)}
              placeholder="Paste X-API-Key (optional)"
              className="border rounded px-2.5 py-1.5 text-xs font-mono w-64"
            />
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            disabled={simRunning}
            onClick={() => runSingleRequest(simKey, 'request')}
            className="px-3 py-1.5 rounded bg-emerald-700 text-white text-xs font-semibold hover:bg-emerald-800 disabled:opacity-50"
          >
            Send Request
          </button>
          <button
            type="button"
            disabled={simRunning}
            onClick={() => runSingleRequest('invalid_test_key', 'invalid-key request')}
            className="px-3 py-1.5 rounded bg-slate-600 text-white text-xs font-semibold hover:bg-slate-700 disabled:opacity-50"
          >
            Test Invalid Key (401)
          </button>
          <button
            type="button"
            disabled={simRunning}
            onClick={runBurst}
            className="px-3 py-1.5 rounded bg-amber-600 text-white text-xs font-semibold hover:bg-amber-700 disabled:opacity-50"
          >
            Send Burst (25x)
          </button>
          <button
            type="button"
            disabled={simRunning}
            onClick={runBruteForce}
            className="px-3 py-1.5 rounded bg-red-700 text-white text-xs font-semibold hover:bg-red-800 disabled:opacity-50"
          >
            Send Brute-Force (12x)
          </button>
          {!confirmingReset ? (
            <button
              type="button"
              disabled={simRunning}
              onClick={() => setConfirmingReset(true)}
              className="px-3 py-1.5 rounded bg-slate-800 text-white text-xs font-semibold hover:bg-slate-900 disabled:opacity-50"
            >
              Reset Demo State
            </button>
          ) : (
            <div className="flex items-center gap-1.5 bg-amber-50 border border-amber-300 rounded px-2 py-1">
              <span className="text-xs text-amber-900 font-medium">Clear Redis limits &amp; bans?</span>
              <button
                type="button"
                disabled={simRunning}
                onClick={executeResetDemo}
                className="px-2 py-0.5 rounded bg-red-700 text-white text-xs font-semibold hover:bg-red-800 disabled:opacity-50"
              >
                Confirm Reset
              </button>
              <button
                type="button"
                disabled={simRunning}
                onClick={() => setConfirmingReset(false)}
                className="px-2 py-0.5 rounded bg-white border border-slate-300 text-slate-700 text-xs font-semibold hover:bg-slate-100"
              >
                Cancel
              </button>
            </div>
          )}
        </div>

        {simError && (
          <div className="p-2.5 rounded bg-red-50 border border-red-200 text-red-800 text-xs">
            {simError}
          </div>
        )}

        {simHeaders && (
          <div className="text-xs font-mono text-slate-700 bg-slate-100 border border-slate-200 rounded px-3 py-1.5">
            {simHeaders}
          </div>
        )}

        <pre className="bg-slate-900 text-emerald-300 text-xs font-mono p-3 rounded overflow-x-auto whitespace-pre-wrap">
          {simOutput}
        </pre>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 p-5">
          <h3 className="text-base font-bold text-slate-900 mb-3">Recent Security Event Stream</h3>
          {!data?.recentEvents.length ? (
            <p className="text-sm text-slate-500">No blocked or anomalous events recorded yet.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse text-sm">
                <thead>
                  <tr className="bg-slate-100 text-slate-700 border-b border-slate-200">
                    <th className="py-2 px-3">Timestamp</th>
                    <th className="py-2 px-3">Client IP</th>
                    <th className="py-2 px-3">Request</th>
                    <th className="py-2 px-3">Event Type</th>
                    <th className="py-2 px-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {data.recentEvents.slice(0, 12).map((ev) => (
                    <tr key={ev.eventId} className="border-b border-slate-100">
                      <td className="py-2 px-3 text-xs text-slate-500">{ev.detectedAt}</td>
                      <td className="py-2 px-3 font-mono text-xs">{ev.clientIp}</td>
                      <td className="py-2 px-3 font-mono text-xs">
                        {ev.httpMethod} {ev.requestPath}
                      </td>
                      <td className="py-2 px-3 font-semibold text-red-700">{ev.eventType}</td>
                      <td className="py-2 px-3 font-semibold">{ev.statusCode}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-5">
          <h3 className="text-base font-bold text-slate-900 mb-3">Recent Proxied Request Logs</h3>
          {!data?.recentLogs.length ? (
            <p className="text-sm text-slate-500">No proxied traffic logs recorded yet.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse text-sm">
                <thead>
                  <tr className="bg-slate-100 text-slate-700 border-b border-slate-200">
                    <th className="py-2 px-3">Timestamp</th>
                    <th className="py-2 px-3">Client IP</th>
                    <th className="py-2 px-3">Method</th>
                    <th className="py-2 px-3">Decision</th>
                    <th className="py-2 px-3">Latency</th>
                    <th className="py-2 px-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {data.recentLogs.slice(0, 12).map((lg) => (
                    <tr key={lg.logId} className="border-b border-slate-100">
                      <td className="py-2 px-3 text-xs text-slate-500">{lg.loggedAt}</td>
                      <td className="py-2 px-3 font-mono text-xs">{lg.clientIp}</td>
                      <td className="py-2 px-3 font-mono text-xs">{lg.httpMethod}</td>
                      <td className={`py-2 px-3 text-xs font-semibold ${lg.rateDecision === 'ALLOW' ? 'text-emerald-700' : 'text-red-700'}`}>
                        {lg.rateDecision}
                      </td>
                      <td className="py-2 px-3 text-xs text-slate-600">{lg.latencyMs}ms</td>
                      <td className="py-2 px-3 font-semibold">{lg.statusCode}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

const StatCard: React.FC<{ label: string; value: number; tone: 'navy' | 'green' | 'red' | 'slate' }> = ({
  label,
  value,
  tone,
}) => {
  const accent = {
    navy: 'text-blue-900',
    green: 'text-emerald-700',
    red: 'text-red-700',
    slate: 'text-slate-900',
  }[tone];
  return (
    <div className="bg-white rounded-lg border border-slate-200 p-4">
      <div className="text-xs font-semibold uppercase tracking-wide text-slate-500">{label}</div>
      <div className={`text-3xl font-bold mt-2 ${accent}`}>{value}</div>
    </div>
  );
};
