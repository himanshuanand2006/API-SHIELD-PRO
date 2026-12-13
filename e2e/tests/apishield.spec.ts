import { test, expect } from '@playwright/test';

const ADMIN_TOKEN =
  process.env.E2E_ADMIN_TOKEN ||
  process.env.APISHIELD_ADMIN_TOKEN ||
  'change-me-admin-token';

test('complete API Shield Pro E2E workflow against Docker Compose stack', async ({ page }) => {
  const pageErrors: string[] = [];
  const serverErrors: string[] = [];

  page.on('pageerror', (err) => pageErrors.push(err.message));
  page.on('response', (res) => {
    if (res.status() >= 500) {
      serverErrors.push(`${res.status()} ${res.url()}`);
    }
  });

  const suffix = Date.now().toString().slice(-6);
  const policyName = `e2e-burst-${suffix}`;
  const clientName = `E2E Client ${suffix}`;
  const testCidr = '198.51.100.241';

  // 1. Open app & verify backend connected indicator
  await page.goto('/');
  await expect(page.getByText('Administrator Sign In')).toBeVisible();
  await expect(page.getByText('Connected')).toBeVisible();

  // Reject invalid admin token
  await page.locator('#admin-token-input').fill('invalid-e2e-token');
  await page.getByRole('button', { name: 'Sign In to Control Plane' }).click();
  await expect(page.getByText(/Missing or invalid admin token|Authentication failed/i)).toBeVisible();

  // Valid admin login
  await page.locator('#admin-token-input').fill(ADMIN_TOKEN);
  await page.getByRole('button', { name: 'Sign In to Control Plane' }).click();
  await expect(page.getByRole('heading', { name: /Traffic & Security Overview/i })).toBeVisible();

  // 2. Dashboard telemetry loads
  await expect(page.getByText('Total Requests')).toBeVisible();
  await expect(page.getByText('Allowed Proxied')).toBeVisible();
  await expect(page.getByText('Blocked (401/403/429)')).toBeVisible();

  // 3. Create strict rate-limit policy for deterministic burst test
  await page.getByRole('button', { name: 'Rate-Limit Policies' }).click();
  await expect(page.getByRole('heading', { name: 'Rate-Limit Policies' })).toBeVisible();

  const policyForm = page.locator('form');
  await policyForm.getByPlaceholder('e.g., partner-api-burst').fill(policyName);
  const numericInputs = policyForm.locator('input[type="number"]');
  await numericInputs.nth(0).fill('5');   // Burst Capacity
  await numericInputs.nth(1).fill('0.1'); // Refill Rate
  await numericInputs.nth(2).fill('5');   // Max Requests / Window
  await numericInputs.nth(3).fill('60');  // Window (seconds)
  await policyForm.getByRole('button', { name: 'Save Policy' }).click();

  await expect(page.getByText(`Policy "${policyName}" created and active.`)).toBeVisible();
  await expect(page.getByRole('cell', { name: policyName })).toBeVisible();

  // 4. Issue API Key attached to the newly created policy
  await page.getByRole('button', { name: 'API Keys' }).click();
  await expect(page.getByRole('heading', { name: /API Keys/i })).toBeVisible();

  await page.getByPlaceholder('e.g., Mobile Storefront iOS').fill(clientName);
  const policySelect = page.locator('form select');
  const matchingOption = await policySelect.locator('option', { hasText: policyName }).first().getAttribute('value');
  expect(matchingOption).toBeTruthy();
  await policySelect.selectOption(matchingOption!);
  await page.getByRole('button', { name: '+ Issue API Key' }).click();

  await expect(page.getByText(`Issued active API key for "${clientName}".`)).toBeVisible();
  const rawKey = (await page.locator('.font-mono.select-all').innerText()).trim();
  expect(rawKey.startsWith('asp_live_')).toBe(true);

  // 5. IP Rules add and delete
  await page.getByRole('button', { name: 'IP Rules' }).click();
  await expect(page.getByRole('heading', { name: /IP Allow \/ Block Rules/i })).toBeVisible();
  await page.getByPlaceholder('e.g., 203.0.113.0/24').fill(testCidr);
  await page.getByPlaceholder(/Reason/i).fill('Playwright E2E IP rule');
  await page.getByRole('button', { name: 'Add Rule' }).click();
  await expect(page.getByText(`Added BLOCK rule for ${testCidr}.`)).toBeVisible();

  const ipRow = page.locator('tbody tr', { hasText: testCidr });
  await expect(ipRow).toBeVisible();
  await ipRow.getByRole('button', { name: 'Delete' }).click();
  await expect(page.getByText(`Removed IP rule for ${testCidr}.`)).toBeVisible();

  // 6, 7, 8, 9. Valid request, Invalid key, Burst 429, Brute-force 403 + Reset Demo
  await page.getByRole('button', { name: 'Traffic Overview' }).click();
  const keyInput = page.getByPlaceholder('Paste X-API-Key (optional)');
  await keyInput.fill(rawKey);

  // Valid API request -> HTTP 200
  await page.getByRole('button', { name: 'Send Request' }).click();
  await expect(page.getByText(/HTTP 200 \| X-RateLimit-Remaining:/)).toBeVisible();

  // Invalid API key -> HTTP 401
  await page.getByRole('button', { name: 'Test Invalid Key (401)' }).click();
  await expect(page.getByText(/HTTP 401/)).toBeVisible();

  // Burst 25x -> HTTP 429
  await page.getByRole('button', { name: 'Send Burst (25x)' }).click();
  await expect(page.getByText(/Burst summary -> .*HTTP 429:/)).toBeVisible();

  // Brute-force 12x -> HTTP 403
  await page.getByRole('button', { name: 'Send Brute-Force (12x)' }).click();
  await expect(page.getByText(/Brute-Force summary -> .*HTTP 403:/)).toBeVisible();

  // Reset Demo clears temporary brute-force IP ban & rate-limit bucket
  await page.getByRole('button', { name: 'Reset Demo State' }).click();
  await page.getByRole('button', { name: 'Confirm Reset' }).click();
  await expect(page.getByText(/keys removed/i)).toBeVisible();

  // Verify gateway allows valid key again (200)
  await page.getByRole('button', { name: 'Send Request' }).click();
  await expect(page.getByText(/HTTP 200 \| X-RateLimit-Remaining:/)).toBeVisible();

  // 10. Security Audit Logs show real blocked/throttled events
  await page.getByRole('button', { name: 'Security Logs' }).click();
  await expect(page.getByRole('heading', { name: 'Security Audit Events' })).toBeVisible();
  await expect(page.locator('tbody tr').first()).toBeVisible();

  // 11. Revoke the E2E API key & Sign Out
  await page.getByRole('button', { name: 'API Keys' }).click();
  const keyRow = page.locator('tbody tr', { hasText: clientName });
  await expect(keyRow).toBeVisible();
  await keyRow.getByRole('button', { name: 'Revoke' }).click();
  await expect(page.getByText(`Revoked API key for "${clientName}".`)).toBeVisible();
  await expect(keyRow.getByText('REVOKED', { exact: true })).toBeVisible();

  await page.getByRole('button', { name: 'Sign Out' }).click();
  await expect(page.getByText('Administrator Sign In')).toBeVisible();

  expect(pageErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});
