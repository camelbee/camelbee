import { test, expect } from '@playwright/test';
import { CAMELBEE_API, openDebugger } from '../fixtures';

/** The main instance has agents and the code of routes switched off, as an application has by default. */
test.describe('with AI agents switched off', () => {
  test('the UI asks once and shows nothing about agents or code', async ({ page }) => {
    let calls = 0;
    page.on('request', (r) => {
      if (r.url().includes('/camelbee/ui/')) calls += 1;
    });
    await openDebugger(page);
    // longer than two rounds of the regular call, which would come every three seconds
    await page.waitForTimeout(7000);

    expect(calls).toBe(1);
    await expect(page.getByTestId('agent-status')).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Show code of/ })).toHaveCount(0);
  });

  test('the endpoints give nothing away', async ({ request }) => {
    const list = { data: { jsonrpc: '2.0', id: 1, method: 'tools/list' } };
    expect((await request.post(`${CAMELBEE_API}/mcp`, list)).status()).toBe(404);
    expect((await request.post(`${CAMELBEE_API}/ui/code`, { data: { routeId: 'timerRoute' } })).status()).toBe(404);
    expect(await (await request.post(`${CAMELBEE_API}/ui/link`, { data: {} })).json())
      .toEqual({ enabled: false, codeEnabled: false });
  });
});
