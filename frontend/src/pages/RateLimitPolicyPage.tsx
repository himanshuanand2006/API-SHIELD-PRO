import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api/client';
import type { AlgorithmType, RateLimitPolicy } from '../types/api';

export const RateLimitPolicyPage: React.FC = () => {
  const [policies, setPolicies] = useState<RateLimitPolicy[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [loadError, setLoadError] = useState<string>('');
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [successMsg, setSuccessMsg] = useState<string>('');

  const [policyName, setPolicyName] = useState('');
  const [algorithm, setAlgorithm] = useState<AlgorithmType>('TOKEN_BUCKET');
  const [maxRequests, setMaxRequests] = useState(30);
  const [windowSeconds, setWindowSeconds] = useState(60);
  const [burstCapacity, setBurstCapacity] = useState(15);
  const [refillRate, setRefillRate] = useState(5);

  const loadPolicies = useCallback(async () => {
    try {
      const list = await api.listPolicies();
      setPolicies(list);
      setLoadError('');
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : 'Failed to load rate-limit policies.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadPolicies();
  }, [loadPolicies]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting) return;
    setErrorMsg('');
    setSuccessMsg('');

    const trimmedName = policyName.trim();
    if (!trimmedName) {
      setErrorMsg('Policy name is required.');
      return;
    }
    if (burstCapacity < 1 || refillRate < 0.1 || maxRequests < 1 || windowSeconds < 1) {
      setErrorMsg('All limits must be positive (refill rate >= 0.1).');
      return;
    }

    setSubmitting(true);
    try {
      const created = await api.createPolicy({
        policyName: trimmedName,
        algorithm,
        maxRequests,
        windowSeconds,
        burstCapacity,
        refillRate,
      });
      setPolicyName('');
      setSuccessMsg(`Policy "${created.policyName}" created and active.`);
      await loadPolicies();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Failed to save policy.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h2 className="text-2xl font-bold text-slate-900">Rate-Limit Policies</h2>
        <button
          type="button"
          disabled={loading}
          onClick={loadPolicies}
          className="px-3 py-1.5 rounded bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50"
        >
          {loading ? 'Loading...' : 'Refresh'}
        </button>
      </div>

      {loadError && (
        <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm">
          {loadError}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <form onSubmit={handleSubmit} className="bg-white p-5 rounded-lg border border-slate-200 space-y-4">
          <h3 className="text-base font-bold text-slate-800">Create New Policy</h3>
          <div>
            <label className="block text-xs font-semibold text-slate-600 mb-1">Policy Name</label>
            <input
              type="text"
              value={policyName}
              onChange={(e) => setPolicyName(e.target.value)}
              placeholder="e.g., partner-api-burst"
              className="w-full border rounded px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-600 mb-1">Algorithm Strategy</label>
            <select
              value={algorithm}
              onChange={(e) => setAlgorithm(e.target.value as AlgorithmType)}
              className="w-full border rounded px-3 py-2 text-sm"
            >
              <option value="TOKEN_BUCKET">Token Bucket (Burst + Refill)</option>
              <option value="SLIDING_WINDOW">Sliding Window (Strict Rolling Quota)</option>
            </select>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Burst Capacity</label>
              <input
                type="number"
                min={1}
                value={burstCapacity}
                onChange={(e) => setBurstCapacity(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Refill Rate (req/sec)</label>
              <input
                type="number"
                min={0.1}
                step="0.1"
                value={refillRate}
                onChange={(e) => setRefillRate(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Max Requests / Window</label>
              <input
                type="number"
                min={1}
                value={maxRequests}
                onChange={(e) => setMaxRequests(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Window (seconds)</label>
              <input
                type="number"
                min={1}
                value={windowSeconds}
                onChange={(e) => setWindowSeconds(Number(e.target.value))}
                className="w-full border rounded px-3 py-2 text-sm"
              />
            </div>
          </div>

          {errorMsg && (
            <div className="p-2.5 rounded bg-red-50 border border-red-200 text-red-800 text-xs">
              {errorMsg}
            </div>
          )}
          {successMsg && (
            <div className="p-2.5 rounded bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs">
              {successMsg}
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="bg-blue-900 hover:bg-blue-950 text-white px-4 py-2 rounded text-sm font-semibold disabled:opacity-50"
          >
            {submitting ? 'Saving...' : 'Save Policy'}
          </button>
        </form>

        <div className="bg-white p-5 rounded-lg border border-slate-200">
          <h3 className="text-base font-bold text-slate-800 mb-3">Configured Policies</h3>
          {loading ? (
            <p className="text-sm text-slate-500">Loading policies...</p>
          ) : !policies.length ? (
            <p className="text-sm text-slate-500">No rate-limit policies configured yet.</p>
          ) : (
            <table className="w-full text-left border-collapse text-sm">
              <thead>
                <tr className="bg-slate-100 border-b">
                  <th className="py-2 px-3">Name</th>
                  <th className="py-2 px-3">Algorithm</th>
                  <th className="py-2 px-3">Limits</th>
                  <th className="py-2 px-3">Status</th>
                </tr>
              </thead>
              <tbody>
                {policies.map((p) => (
                  <tr key={p.policyId} className="border-b border-slate-100">
                    <td className="py-2 px-3 font-semibold">{p.policyName}</td>
                    <td className="py-2 px-3 text-xs">{p.algorithm}</td>
                    <td className="py-2 px-3 text-xs text-slate-600">
                      {p.algorithm === 'TOKEN_BUCKET'
                        ? `burst=${p.burstCapacity}, ${p.refillRate}/s`
                        : `${p.maxRequests} / ${p.windowSeconds}s`}
                    </td>
                    <td className="py-2 px-3 text-xs font-semibold text-emerald-700">
                      {p.active ? 'ACTIVE' : 'INACTIVE'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  );
};
