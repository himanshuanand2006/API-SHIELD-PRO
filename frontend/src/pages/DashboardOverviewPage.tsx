import React, { useEffect, useState } from 'react';
import { api } from '../api/client';
import type { OverviewResponse } from '../types/api';

export const DashboardOverviewPage: React.FC = () => {
  const [data, setData] = useState<OverviewResponse | null>(null);
  const [error, setError] = useState<string>('');
  const [simKey, setSimKey] = useState<string>('asp_live_demo_ecommerce_key_2026');
  const [simPath, setSimPath] = useState<string>('/api/products');
  const [simOutput, setSimOutput] = useState<string>('Use the controls above to send live traffic through Nginx -> Spring Cloud Gateway -> Redis Lua -> Mock Upstream.');
  const [simRunning, setSimRunning] = useState<boolean>(false);

  const refresh = async () => {
    try {
      const res = await api.getOverview();
      setData(res);
      setError('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load telemetry');
    }
  };

  useEffect(() => {
    refresh();
    const id = setInterval(refresh, 4000);
    return () => clearInterval(id);
  }, []);

  const hitGateway = async (apiKey: string) => {
    return api.sendGatewayTraffic(simPath, apiKey);
  };

  const runNormal = async () => {
    setSimRunning(true);
    setSimOutput('Sending 1 valid request...');
    try {
      const r = await hitGateway(simKey.trim());
      setSimOutput(`GET ${simPath} -> HTTP ${r.status}${r.rem !== null ? ` | Remaining: ${r.rem}` : ''}\n${r.body}`);
      await refresh();
    } catch (e) {
      setSimOutput(`Request failed: ${e instanceof Error ? e.message : String(e)}`);
    } finally {
      setSimRunning(false);
    }
  };

  const runBurst = async () => {
    setSimRunning(true);
    setSimOutput('Sending 25 rapid requests to test Token Bucket / Sliding Window throttling...');
    try {
      const counts: Record<number, number> = {};
      for (let i = 0; i < 25; i++) {
        const r = await hitGateway(simKey.trim());
        counts[r.status] = (counts[r.status] || 0) + 1;
      }
      setSimOutput(`Burst 25x ${simPath} results: ${Object.entries(counts).map(([k, v]) => `HTTP ${k}: ${v}`).join(' | ')}`);
      await refresh();
    } catch (e) {
      setSimOutput(`Burst failed: ${e instanceof Error ? e.message : String(e)}`);
    } finally {
      setSimRunning(false);
    }
  };

  const runBruteForce = async () => {
    setSimRunning(true);
    setSimOutput('Sending 12 unauthorized attempts with invalid API key...');
    try {
      const counts: Record<number, number> = {};
      for (let i = 0; i < 12; i++) {
        const r = await hitGateway('asp_invalid_probe_' + i);
        counts[r.status] = (counts[r.status] || 0) + 1;
      }
      setSimOutput(`Brute-Force 12x results: ${Object.entries(counts).map(([k, v]) => `HTTP ${k}: ${v}`).join(' | ')} (auto-ban triggers 403)`);
      await refresh();
    } catch (e) {
      setSimOutput(`Simulation failed: ${e instanceof Error ? e.message : String(e)}`);
    } finally {
      setSimRunning(false);
    }
  };

  const handleResetDemo = async () => {
    setSimRunning(true);
    try {
      const res = await api.resetDemo();
      setSimOutput(`Reset Redis rate buckets & temp IP bans (cleared ${res.clearedKeys} keys).`);
      await refresh();
    } catch (e) {
      setSimOutput(`Reset failed: ${e instanceof Error ? e.message : String(e)}`);
    } finally {
      setSimRunning(false);
    }
  };

  if (error && !data) {
    return (
      <div className="p-4 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm">
        Unable to reach Gateway Control Plane: {error}
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-2xl font-bold text-slate-900">Traffic &amp; Security Overview</h2>
          <p className="text-sm text-slate-500">Real-time API gateway telemetry &amp; protection metrics</p>
        </div>
        <button
          onClick={refresh}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800"
        >
          Refresh Telemetry
        </button>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label="Total Requests" value={data?.totalRequests ?? 0} tone="navy" />
        <StatCard label="Allowed Proxied" value={data?.allowedRequests ?? 0} tone="green" />
        <StatCard label="Blocked (401/403/429)" value={data?.blockedRequests ?? 0} tone="red" />
        <StatCard label="Active API Keys" value={data?.activeApiKeys ?? 0} tone="slate" />
      </div>

      <div className="bg-white rounded-lg border border-slate-200 p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-base font-bold text-slate-900">Live Gateway Traffic Tester</h3>
            <p className="text-xs text-slate-500">Test X-API-Key authentication, Redis rate limiting, and brute-force IP bans live</p>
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
            </select>
            <input
              type="text"
              value={simKey}
              onChange={(e) => setSimKey(e.target.value)}
              placeholder="X-API-Key header"
              className="border rounded px-2.5 py-1.5 text-xs font-mono w-64"
            />
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            disabled={simRunning}
            onClick={runNormal}
            className="px-3 py-1.5 rounded bg-emerald-700 text-white text-xs font-semibold hover:bg-emerald-800 disabled:opacity-50"
          >
            Send Normal Request
          </button>
          <button
            disabled={simRunning}
            onClick={runBurst}
            className="px-3 py-1.5 rounded bg-amber-600 text-white text-xs font-semibold hover:bg-amber-700 disabled:opacity-50"
          >
            Simulate Burst (25x)
          </button>
          <button
            disabled={simRunning}
            onClick={runBruteForce}
            className="px-3 py-1.5 rounded bg-red-700 text-white text-xs font-semibold hover:bg-red-800 disabled:opacity-50"
          >
            Simulate Brute-Force (12x)
          </button>
          <button
            disabled={simRunning}
            onClick={handleResetDemo}
            className="px-3 py-1.5 rounded bg-slate-700 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
          >
            Reset Demo State
          </button>
        </div>
        <pre className="bg-slate-900 text-emerald-300 text-xs font-mono p-3 rounded overflow-x-auto whitespace-pre-wrap">
          {simOutput}
        </pre>
      </div>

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
                  <th className="py-2 px-3">Method &amp; Path</th>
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
