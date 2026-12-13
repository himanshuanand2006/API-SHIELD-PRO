import React, { useCallback, useEffect, useState } from 'react';
import { api } from './api/client';
import type { BackendConnectionState } from './types/api';
import { DashboardOverviewPage } from './pages/DashboardOverviewPage';
import { RateLimitPolicyPage } from './pages/RateLimitPolicyPage';
import { ApiKeysPage } from './pages/ApiKeysPage';
import { IpRulesPage } from './pages/IpRulesPage';
import { SecurityLogsPage } from './pages/SecurityLogsPage';

type Tab = 'overview' | 'policies' | 'keys' | 'ip' | 'logs';

export const App: React.FC = () => {
  const [tab, setTab] = useState<Tab>('overview');
  const [connectionState, setConnectionState] = useState<BackendConnectionState>('checking');
  const [connectionDetail, setConnectionDetail] = useState<string>('');
  const [authenticated, setAuthenticated] = useState<boolean>(api.hasAdminToken());

  const [tokenInput, setTokenInput] = useState<string>('');
  const [authLoading, setAuthLoading] = useState<boolean>(false);
  const [authError, setAuthError] = useState<string>('');

  const verifyBackendHealth = useCallback(async () => {
    setConnectionState((prev) => (prev === 'connected' ? prev : 'checking'));
    const result = await api.checkHealth();
    if (result.connected) {
      setConnectionState('connected');
      setConnectionDetail('');
    } else {
      setConnectionState('disconnected');
      setConnectionDetail(result.detail || 'Backend unreachable');
    }
  }, []);

  useEffect(() => {
    verifyBackendHealth();
    const id = setInterval(verifyBackendHealth, 15000);
    return () => clearInterval(id);
  }, [verifyBackendHealth]);

  useEffect(() => {
    return api.subscribeUnauthorized(() => {
      setAuthenticated(false);
      setAuthError('Admin authentication required or token was rejected (HTTP 401).');
    });
  }, []);

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    if (authLoading) return;
    setAuthError('');
    setAuthLoading(true);
    try {
      await api.verifyAndLoginAdmin(tokenInput);
      setTokenInput('');
      setAuthenticated(true);
      setConnectionState('connected');
      setConnectionDetail('');
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : 'Admin authentication failed.');
    } finally {
      setAuthLoading(false);
    }
  };

  const handleLogout = () => {
    api.clearAdminToken();
    setAuthenticated(false);
    setTokenInput('');
    setAuthError('');
    setTab('overview');
  };

  const navItems: { id: Tab; label: string }[] = [
    { id: 'overview', label: 'Traffic Overview' },
    { id: 'policies', label: 'Rate-Limit Policies' },
    { id: 'keys', label: 'API Keys' },
    { id: 'ip', label: 'IP Rules' },
    { id: 'logs', label: 'Security Logs' },
  ];

  const statusMeta = {
    checking: { dot: 'bg-amber-400 animate-pulse', text: 'Checking connection' },
    connected: { dot: 'bg-emerald-400', text: 'Connected' },
    disconnected: { dot: 'bg-red-500', text: 'Disconnected' },
  }[connectionState];

  return (
    <div className="min-h-screen flex bg-slate-50">
      <aside className="w-64 bg-slate-900 text-slate-100 p-5 flex flex-col">
        <div className="mb-8">
          <h1 className="text-lg font-bold tracking-tight">API Shield Pro</h1>
          <p className="text-xs text-slate-400">Intelligent Gateway Console</p>
        </div>

        <nav className="space-y-1.5 flex-1">
          {navItems.map((item) => (
            <button
              key={item.id}
              disabled={!authenticated}
              onClick={() => setTab(item.id)}
              className={`w-full text-left px-3 py-2 rounded text-sm font-medium transition ${
                !authenticated
                  ? 'text-slate-500 cursor-not-allowed'
                  : tab === item.id
                  ? 'bg-blue-900 text-white'
                  : 'text-slate-300 hover:bg-slate-800'
              }`}
            >
              {item.label}
            </button>
          ))}
        </nav>

        <div className="pt-4 border-t border-slate-800 space-y-2.5">
          <div className="flex items-center justify-between gap-2 text-xs">
            <div className="flex items-center gap-2">
              <span className={`inline-block w-2 h-2 rounded-full ${statusMeta.dot}`} />
              <span className="text-slate-200 font-medium">{statusMeta.text}</span>
            </div>
            <button
              type="button"
              onClick={verifyBackendHealth}
              className="text-[11px] text-sky-300 hover:underline"
            >
              Check
            </button>
          </div>
          {connectionState === 'disconnected' && connectionDetail && (
            <div className="text-[11px] text-red-300 break-words">{connectionDetail}</div>
          )}
          <div className="text-[11px] text-slate-400 break-all">
            API: {api.getApiBaseDisplay()}
          </div>
          {authenticated && (
            <button
              type="button"
              onClick={handleLogout}
              className="w-full text-left px-2.5 py-1.5 rounded bg-slate-800 hover:bg-slate-700 text-xs font-semibold text-slate-200 transition"
            >
              Sign Out
            </button>
          )}
          <div className="text-[11px] text-slate-400">
            Spring Cloud Gateway + Redis + PostgreSQL
          </div>
        </div>
      </aside>

      <main className="flex-1 p-6 max-w-6xl">
        {connectionState === 'disconnected' && (
          <div className="mb-5 p-3.5 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm flex items-center justify-between gap-3">
            <div>
              <strong>Backend Disconnected:</strong> {connectionDetail || 'Cannot reach /actuator/health.'}
            </div>
            <button
              type="button"
              onClick={verifyBackendHealth}
              className="px-3 py-1 rounded bg-red-800 text-white text-xs font-semibold hover:bg-red-900 shrink-0"
            >
              Retry Connection
            </button>
          </div>
        )}

        {!authenticated ? (
          <div className="max-w-md mx-auto mt-12 bg-white rounded-lg border border-slate-200 p-6 shadow-sm space-y-4">
            <div>
              <h2 className="text-xl font-bold text-slate-900">Administrator Sign In</h2>
              <p className="text-sm text-slate-500 mt-1">
                Enter your configured <code className="font-mono text-xs bg-slate-100 px-1 py-0.5 rounded">APISHIELD_ADMIN_TOKEN</code> to access the gateway control plane.
              </p>
            </div>

            <form onSubmit={handleLogin} className="space-y-4">
              <div>
                <label htmlFor="admin-token-input" className="block text-xs font-semibold text-slate-600 mb-1">
                  Admin Token (X-Admin-Token)
                </label>
                <input
                  id="admin-token-input"
                  type="password"
                  autoComplete="current-password"
                  value={tokenInput}
                  onChange={(e) => setTokenInput(e.target.value)}
                  placeholder="Enter APISHIELD_ADMIN_TOKEN"
                  className="w-full border border-slate-300 rounded px-3 py-2 text-sm font-mono focus:outline-none focus:ring-2 focus:ring-blue-900"
                />
              </div>

              {authError && (
                <div className="p-3 rounded bg-red-50 border border-red-200 text-red-800 text-xs">
                  {authError}
                </div>
              )}

              <button
                type="submit"
                disabled={authLoading}
                className="w-full bg-blue-900 hover:bg-blue-950 text-white px-4 py-2 rounded text-sm font-semibold disabled:opacity-50"
              >
                {authLoading ? 'Verifying Token...' : 'Sign In to Control Plane'}
              </button>
            </form>

            <p className="text-xs text-slate-400">
              Token is kept strictly in browser memory and verified against <code className="font-mono">/api/v1/admin/auth/verify</code>.
            </p>
          </div>
        ) : (
          <>
            {tab === 'overview' && <DashboardOverviewPage onHealthChange={verifyBackendHealth} />}
            {tab === 'policies' && <RateLimitPolicyPage />}
            {tab === 'keys' && <ApiKeysPage />}
            {tab === 'ip' && <IpRulesPage />}
            {tab === 'logs' && <SecurityLogsPage />}
          </>
        )}
      </main>
    </div>
  );
};

export default App;
