import { useCallback, useEffect, useState } from 'react';
import { createAgent, deleteAgent, duplicateAgent, listAgents, setDefaultAgent, updateAgent } from '../api/agents';
import { getErrorMessage } from '../lib/errors';
import type { Agent, AgentSummary } from '../types';

/** The agents the user can pick: BooKI (system) + their own. */
export function useAgents() {
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(() => {
    setLoading(true);
    return listAgents()
      .then((result) => {
        setAgents(result);
        setError(null);
      })
      .catch((err) => setError(getErrorMessage(err, 'Could not load agents.')))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    refresh();
  }, [refresh]);

  const create = useCallback(async (): Promise<Agent> => {
    const created = await createAgent();
    await refresh();
    return created;
  }, [refresh]);

  const duplicate = useCallback(
    async (id: number): Promise<Agent> => {
      const created = await duplicateAgent(id);
      await refresh();
      return created;
    },
    [refresh]
  );

  const update = useCallback(
    async (id: number, payload: { name?: string; content?: string }): Promise<Agent> => {
      const updated = await updateAgent(id, payload);
      await refresh();
      return updated;
    },
    [refresh]
  );

  const remove = useCallback(
    async (id: number) => {
      await deleteAgent(id);
      await refresh();
    },
    [refresh]
  );

  const makeDefault = useCallback(async (id: number) => {
    setAgents(await setDefaultAgent(id));
  }, []);

  return { agents, loading, error, refresh, create, duplicate, update, remove, makeDefault };
}
