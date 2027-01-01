import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import type { MessageListWithInfo, TraceStatus } from '../types';
import { mayExtendSession } from '@/utils/activity';
import { apiFetch } from './client';

/** GET /camelbee/messages — poll for traced messages */
export function fetchMessages(
  index: number,
  addVersion: number,
  resetVersion: number,
  keepsSession: boolean,
): Promise<MessageListWithInfo> {
  const params = new URLSearchParams({
    index: String(index),
    addVersion: String(addVersion),
    resetVersion: String(resetVersion),
  });
  return apiFetch<MessageListWithInfo>(`/camelbee/messages?${params}`, undefined, keepsSession ? undefined : mayExtendSession);
}

/**
 * Hook for polling messages. Caller manages version/index state and
 * passes them in. Polling is enabled via `enabled`. `keepsSession`: the user started the tracing, so
 * it keeps the login alive; without it an unattended tab signs out as usual.
 */
export function useMessages(
  index: number,
  addVersion: number,
  resetVersion: number,
  enabled: boolean,
  keepsSession = true,
) {
  return useQuery({
    queryKey: ['messages', index, addVersion, resetVersion],
    queryFn: () => fetchMessages(index, addVersion, resetVersion, keepsSession),
    enabled,
    refetchInterval: enabled ? 2000 : false,
  });
}

/** POST /camelbee/tracer/status — enable or disable tracing */
function updateTraceStatus(status: TraceStatus): Promise<string> {
  return apiFetch<string>('/camelbee/tracer/status', {
    method: 'POST',
    body: JSON.stringify(status),
  });
}

export function useTraceStatus() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: updateTraceStatus,
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['messages'] });
    },
  });
}

/**
 * POST /camelbee/tracer/filter — the substring a message must contain to be RECORDED.
 *
 * Distinct from the toolbar's `filterText`, which hides already-recorded messages in the browser.
 * This one decides what the server keeps at all, which is what makes tracing a busy production app
 * practical: only the transaction under investigation is stored, and nothing else is ever exposed.
 *
 * Sent as raw text, not JSON — the value is an arbitrary payload fragment.
 */
function updateCaptureFilter(filter: string): Promise<string> {
  return apiFetch<string>('/camelbee/tracer/filter', {
    method: 'POST',
    headers: { 'Content-Type': 'text/plain' },
    body: filter,
  });
}

export function useCaptureFilter() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: updateCaptureFilter,
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['messages'] });
    },
  });
}

/** DELETE /camelbee/messages — clear all traced messages */
function deleteMessages(): Promise<string> {
  return apiFetch<string>('/camelbee/messages', { method: 'DELETE' });
}

export function useDeleteMessages() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: deleteMessages,
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['messages'] });
    },
  });
}
