import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ApiKeysPage } from '../pages/ApiKeysPage';
import { api, ApiError } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      listKeys: vi.fn(),
      listPolicies: vi.fn(),
      issueKey: vi.fn(),
      revokeKey: vi.fn(),
    },
  };
});

describe('ApiKeysPage', () => {
  const mockedApi = vi.mocked(api);

  const samplePolicy = {
    policyId: 'pol-1',
    policyName: 'standard-catalog',
    algorithm: 'TOKEN_BUCKET' as const,
    maxRequests: 60,
    windowSeconds: 60,
    burstCapacity: 20,
    refillRate: 5,
    active: true,
    createdAt: '2026-12-13T10:00:00Z',
  };

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('shows empty state then issues a new key and revokes an active key', async () => {
    mockedApi.listPolicies.mockResolvedValue([samplePolicy]);
    mockedApi.listKeys
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([
        {
          keyId: 'key-1',
          keyPrefix: 'asp_live_new',
          clientName: 'Mobile Storefront',
          policyName: 'standard-catalog',
          status: 'ACTIVE',
          createdAt: '2026-12-13T10:05:00Z',
        },
      ])
      .mockResolvedValueOnce([
        {
          keyId: 'key-1',
          keyPrefix: 'asp_live_new',
          clientName: 'Mobile Storefront',
          policyName: 'standard-catalog',
          status: 'REVOKED',
          createdAt: '2026-12-13T10:05:00Z',
        },
      ]);

    mockedApi.issueKey.mockResolvedValue({
      keyId: 'key-1',
      keyPrefix: 'asp_live_new',
      rawApiKey: 'asp_live_new_generated_secret_value',
      clientName: 'Mobile Storefront',
      policyName: 'standard-catalog',
    });
    mockedApi.revokeKey.mockResolvedValue(undefined);

    render(<ApiKeysPage />);

    await waitFor(() => {
      expect(screen.getByText(/No API keys issued yet/i)).toBeInTheDocument();
    });

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /\+ Issue API Key/i }));
    expect(screen.getByText('Please enter a client application name.')).toBeInTheDocument();

    await user.type(screen.getByPlaceholderText(/Mobile Storefront iOS/i), 'Mobile Storefront');
    await user.click(screen.getByRole('button', { name: /\+ Issue API Key/i }));

    await waitFor(() => {
      expect(screen.getByText('asp_live_new_generated_secret_value')).toBeInTheDocument();
      expect(screen.getByText(/Issued active API key for "Mobile Storefront"/i)).toBeInTheDocument();
      expect(screen.getByText('ACTIVE')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: 'Revoke' }));

    await waitFor(() => {
      expect(mockedApi.revokeKey).toHaveBeenCalledWith('key-1');
      expect(screen.getByText('REVOKED')).toBeInTheDocument();
    });
  });

  it('shows error banner when listing keys fails', async () => {
    mockedApi.listKeys.mockRejectedValue(new ApiError(500, 'Database unavailable'));
    mockedApi.listPolicies.mockResolvedValue([]);

    render(<ApiKeysPage />);

    await waitFor(() => {
      expect(screen.getByText('Database unavailable')).toBeInTheDocument();
    });
  });
});
