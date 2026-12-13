import React, { useEffect, useState } from 'react';
import { api } from '../api/client';
import type { ApiKeySummary, IssuedKeyResponse, RateLimitPolicy } from '../types/api';

export const ApiKeysPage: React.FC = () => {
  const [keys, setKeys] = useState<ApiKeySummary[]>([]);
  const [policies, setPolicies] = useState<RateLimitPolicy[]>([]);
  const [clientName, setClientName] = useState('');
  const [policyId, setPolicyId] = useState('');
  const [newlyIssued, setNewlyIssued] = useState<IssuedKeyResponse | null>(null);

  const load = async () => {
    const [kList, pList] = await Promise.all([api.listKeys(), api.listPolicies()]);
    setKeys(kList);
    setPolicies(pList);
    if (!policyId && pList.length > 0) setPolicyId(pList[0].policyId);
  };

  useEffect(() => {
    load().catch(() => undefined);
  }, []);

  const handleIssue = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!clientName.trim() || !policyId) return;
    const issued = await api.issueKey({ clientName: clientName.trim(), policyId });
    setNewlyIssued(issued);
    setClientName('');
    await load();
  };

  const handleRevoke = async (id: string) => {
    await api.revokeKey(id);
    await load();
  };

  return (
    <div className="space-y-6">
      <h2 className="text-2xl font-bold text-slate-900">API Keys &amp; Client Credentials</h2>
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
            className="w-full border rounded px-3 py-2 text-sm"
          >
            {policies.map((p) => (
              <option key={p.policyId} value={p.policyId}>
                {p.policyName} ({p.algorithm})
              </option>
            ))}
          </select>
        </div>
        <button type="submit" className="bg-blue-900 text-white px-4 py-2 rounded text-sm font-semibold">
          + Issue API Key
        </button>
      </form>

      {newlyIssued && (
        <div className="bg-amber-50 border border-amber-300 rounded-lg p-4 text-sm">
          <div className="font-bold text-amber-900">Save this API key now — it is hashed and never shown again:</div>
          <div className="font-mono bg-white border border-amber-200 px-3 py-2 rounded mt-2 select-all">
            {newlyIssued.rawApiKey}
          </div>
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-5">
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
                  {k.status === 'ACTIVE' && (
                    <button
                      onClick={() => handleRevoke(k.keyId)}
                      className="text-xs font-semibold text-red-700 hover:underline"
                    >
                      Revoke
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
};
