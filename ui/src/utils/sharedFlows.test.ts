import { describe, expect, it } from 'vitest';
import messagesJson from '../../../core/shared-core/src/test/resources/flows/messages.json?raw';
import expectedJson from '../../../core/shared-core/src/test/resources/flows/expected.json?raw';
import { buildFlows, failedEndings } from './waterfall';
import type { Message } from '@/types';

/**
 * The server puts flows together for AI agents (`Flows.java`), and the UI does it for the waterfall.
 * `FlowsTest.java` reads the same two files, so the agent and the user keep seeing the same.
 */
describe('flows as the server sees them', () => {
  it('are the same in the waterfall', () => {
    const messages = JSON.parse(messagesJson) as Message[];
    const hops = messages.filter((m) => m.exchangeEventType === 'SENDING' || m.exchangeEventType === 'SENT');
    const flows = buildFlows(hops, failedEndings(messages)).map((flow) => ({
      exchangeId: flow.rootExchangeId,
      failed: flow.hasError,
      // in the order they happened
      steps: flow.spans.map((s) => `${s.exchangeId} ${s.endpoint} ${s.durationMs} ${s.isError ? 'failed' : 'ok'}`),
    }));
    const byId = (a: { exchangeId: string }, b: { exchangeId: string }) => a.exchangeId.localeCompare(b.exchangeId);
    expect(flows.sort(byId)).toEqual((JSON.parse(expectedJson) as typeof flows).sort(byId));
  });
});
