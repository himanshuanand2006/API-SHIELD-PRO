import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api/client';
import type { ApiKeySummary, IssuedKeyResponse, RateLimitPolicy } from '../types/api';

export const ApiKeysPage: React.FC = () => {
  const [keys, setKeys] = useState<ApiKeySummary[]>([]);
  const [policies, setPolicies] = useState<RateLimitPolicy[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [revokingId, setRevokingId] = useState<string>('');

  const [clientName, setClientName] = useState('');
  const [policyId, setPolicyId] = useState('');
  const [newlyIssued, setNewlyIssued] = useState<IssuedKeyResponse | null>(null);
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [successMsg, setSuccessMsg] = useState<string>('');

  const load = useCallback(async () => {
    try {
      const [kList, pList] = await Promise.all([api.listKeys(), api.listPolicies()]);
      setKeys(kList);
      setPolicies(pList);
      setPolicyId((prev) => (prev || (pList.length > 0 ? pList[0].policyId : '')));
      setErrorMsg('');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to load API keys.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const handleIssue = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting) return;
    setErrorMsg('');
    setSuccessMsg('');

    if (!clientName.trim()) {
      setErrorMsg('Please enter a client application name.');
      return;
    }
    if (!policyId) {
      setErrorMsg('Please select a rate-limit policy.');
      return;
    }

    setSubmitting(true);
    try {
      const issued = await api.issueKey({ clientName: clientName.trim(), policyId });
      setNewlyIssued(issued);
      setClientName('');
      setSuccessMsg(`Issued active API key for "${issued.clientName}".`);
      await load();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to issue API key.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleRevoke = async (id: string, name: string) => {
    if (revokingId) return;
    setErrorMsg('');
    setSuccessMsg('');
    setRevokingId(id);
    try {
      await api.revokeKey(id);
      setSuccessMsg(`Revoked API key for "${name}".`);
      await load();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to revoke API key.');
    } finally {
      setRevokingId('');
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h2 className="text-2xl font-bold text-slate-900">API Keys &amp; Client Credentials</h2>
        <button
          type="button"
          disabled={loading}
          onClick={load}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
        >
          {loading ? 'Loading...' : 'Refresh'}
        </button>
      </div>

      <form onSubmit={handleIssue} className="bg-white p-5 rounded-lg border border-slate-200 flex flex-wrap gap-3 items-end">
        <div className="flex-1 min-w-[200px]">
          <label className="block text-xs font-semibold text-slate-600 mb-1">Client Application Name</label>
          <input
            type="text"
            value={clientName}
            onChange={(e) => setClientName(e.target.value)}
            placeholder="e.g., Mobile Storefront iOS"
            className="w-full border rounded px-3 py-2 text-sm"
          />
        </div>
        <div className="min-w-[220px]">
          <label className="block text-xs font-semibold text-slate-600 mb-1">Rate-Limit Policy</label>
          <select
            value={policyId}
            onChange={(e) => setPolicyId(e.target.value)}
            disabled={!policies.length}
            className="w-full border rounded px-3 py-2 text-sm"
          >
            {!policies.length ? (
              <option value="">No policies available</option>
            ) : (
              policies.map((p) => (
                <option key={p.policyId} value={p.policyId}>
                  {p.policyName} ({p.algorithm})
                </option>
              ))
            )}
          </select>
        </div>
        <button
          type="submit"
          disabled={submitting || !policies.length}
          className="bg-blue-900 hover:bg-blue-950 text-white px-4 py-2 rounded text-sm font-semibold disabled:opacity-50"
        >
          {submitting ? 'Issuing...' : '+ Issue API Key'}
        </button>
      </form>

      {errorMsg && (
        <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-xs">
          {errorMsg}
        </div>
      )}

      {successMsg && (
        <div className="p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-medium">
          {successMsg}
        </div>
      )}

      {newlyIssued && (
        <div className="bg-amber-50 border border-amber-300 rounded-lg p-4 text-sm">
          <div className="flex items-center justify-between gap-2">
            <div className="font-bold text-amber-900">
              Save this API key now — only its SHA-256 hash is stored and it cannot be viewed again:
            </div>
            <button
              type="button"
              onClick={() => setNewlyIssued(null)}
              className="text-xs text-amber-900 underline shrink-0"
            >
              Dismiss
            </button>
          </div>
          <div className="font-mono bg-white border border-amber-200 px-3 py-2 rounded mt-2 select-all">
            {newlyIssued.rawApiKey}
          </div>
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-5">
        {loading ? (
          <p className="text-sm text-slate-500">Loading API keys...</p>
        ) : !keys.length ? (
          <p className="text-sm text-slate-500">No API keys issued yet. Create one above to test protected gateway routes.</p>
        ) : (
          <table className="w-full text-left border-collapse text-sm">
            <thead>
              <tr className="bg-slate-100 border-b">
                <th className="py-2 px-3">Client</th>
                <th className="py-2 px-3">Key Prefix</th>
                <th className="py-2 px-3">Policy</th>
                <th className="py-2 px-3">Status</th>
                <th className="py-2 px-3">Action</th>
              </tr>
            </thead>
            <tbody>
              {keys.map((k) => (
                <tr key={k.keyId} className="border-b border-slate-100">
                  <td className="py-2 px-3 font-semibold">{k.clientName}</td>
                  <td className="py-2 px-3 font-mono text-xs">{k.keyPrefix}...</td>
                  <td className="py-2 px-3 text-xs">{k.policyName}</td>
                  <td className="py-2 px-3 text-xs font-bold">
                    <span className={k.status === 'ACTIVE' ? 'text-emerald-700' : 'text-red-700'}>{k.status}</span>
                  </td>
                  <td className="py-2 px-3">
                    {k.status === 'ACTIVE' ? (
                      <button
                        type="button"
                        disabled={revokingId === k.keyId}
                        onClick={() => handleRevoke(k.keyId, k.clientName)}
                        className="text-xs font-semibold text-red-700 hover:underline disabled:opacity-50"
                      >
                        {revokingId === k.keyId ? 'Revoking...' : 'Revoke'}
                      </button>
                    ) : (
                      <span className="text-xs text-slate-400">Revoked</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
};
