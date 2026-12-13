import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { IpRulesPage } from '../pages/IpRulesPage';
import { api } from '../api/client';

vi.mock('../api/client', async () => {
  const actual = await vi.importActual<typeof import('../api/client')>('../api/client');
  return {
    ...actual,
    api: {
      ...actual.api,
      listIpRules: vi.fn(),
      addIpRule: vi.fn(),
      deleteIpRule: vi.fn(),
    },
  };
});

describe('IpRulesPage', () => {
  const mockedApi = vi.mocked(api);

  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('validates CIDR input, creates an IP block rule, and deletes it', async () => {
    mockedApi.listIpRules
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([
        {
          ruleId: 'rule-1',
          cidrOrIp: '203.0.113.0/24',
          ruleType: 'BLOCK',
          reason: 'Scraper range',
          createdAt: '2026-12-13T10:15:00Z',
        },
      ])
      .mockResolvedValueOnce([]);

    mockedApi.addIpRule.mockResolvedValue({
      ruleId: 'rule-1',
      cidrOrIp: '203.0.113.0/24',
      ruleType: 'BLOCK',
      reason: 'Scraper range',
      createdAt: '2026-12-13T10:15:00Z',
    });
    mockedApi.deleteIpRule.mockResolvedValue(undefined);

    render(<IpRulesPage />);
    await waitFor(() => {
      expect(screen.getByText('No IP allow or block rules configured yet.')).toBeInTheDocument();
    });

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Add Rule' }));
    expect(screen.getByText('Please enter an IP address or CIDR range.')).toBeInTheDocument();

    await user.type(screen.getByPlaceholderText(/203.0.113.0\/24/i), '203.0.113.0/24');
    await user.type(screen.getByPlaceholderText(/Known scraper subnet/i), 'Scraper range');
    await user.click(screen.getByRole('button', { name: 'Add Rule' }));

    await waitFor(() => {
      expect(screen.getByText('Added BLOCK rule for 203.0.113.0/24.')).toBeInTheDocument();
      expect(screen.getByText('203.0.113.0/24')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: 'Delete' }));

    await waitFor(() => {
      expect(mockedApi.deleteIpRule).toHaveBeenCalledWith('rule-1');
      expect(screen.getByText('Removed IP rule for 203.0.113.0/24.')).toBeInTheDocument();
      expect(screen.getByText('No IP allow or block rules configured yet.')).toBeInTheDocument();
    });
  });
});
