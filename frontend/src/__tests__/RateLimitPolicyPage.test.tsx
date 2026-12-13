import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { RateLimitPolicyPage } from '../pages/RateLimitPolicyPage';
import { api, ApiError } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      listPolicies: vi.fn(),
      createPolicy: vi.fn(),
    },
  };
});

describe('RateLimitPolicyPage', () => {
  const mockedApi = vi.mocked(api);

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('validates form inputs, creates a new policy, and handles duplicate errors', async () => {
    mockedApi.listPolicies
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([
        {
          policyId: 'pol-99',
          policyName: 'partner-api-burst',
          algorithm: 'TOKEN_BUCKET',
          maxRequests: 30,
          windowSeconds: 60,
          burstCapacity: 15,
          refillRate: 5,
          active: true,
          createdAt: '2026-12-13T10:10:00Z',
        },
      ]);

    mockedApi.createPolicy
      .mockResolvedValueOnce({
        policyId: 'pol-99',
        policyName: 'partner-api-burst',
        algorithm: 'TOKEN_BUCKET',
        maxRequests: 30,
        windowSeconds: 60,
        burstCapacity: 15,
        refillRate: 5,
        active: true,
        createdAt: '2026-12-13T10:10:00Z',
      })
      .mockRejectedValueOnce(new ApiError(409, "Rate-limit policy 'partner-api-burst' already exists."));

    render(<RateLimitPolicyPage />);
    expect(screen.getByText('Loading policies...')).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByText('No rate-limit policies configured yet.')).toBeInTheDocument();
    });

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Save Policy' }));
    expect(screen.getByText('Policy name is required.')).toBeInTheDocument();

    const nameInput = screen.getByPlaceholderText(/partner-api-burst/i);
    await user.type(nameInput, 'partner-api-burst');
    await user.click(screen.getByRole('button', { name: 'Save Policy' }));

    await waitFor(() => {
      expect(screen.getByText(/Policy "partner-api-burst" created and active/i)).toBeInTheDocument();
      expect(screen.getByText('partner-api-burst')).toBeInTheDocument();
    });

    // Duplicate error surfaced clearly
    await user.type(nameInput, 'partner-api-burst');
    await user.click(screen.getByRole('button', { name: 'Save Policy' }));
    await waitFor(() => {
      expect(screen.getByText("Rate-limit policy 'partner-api-burst' already exists.")).toBeInTheDocument();
    });
  });
});
