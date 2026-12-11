import api from './client';
import { ENDPOINTS } from '../config/endpoints';
import type { Agent, AgentSummary, AgentTemplate } from '../types';

export const listAgents = () => api.get<AgentSummary[]>(ENDPOINTS.agents.list).then((r) => r.data);

export const getAgent = (id: number) => api.get<Agent>(ENDPOINTS.agents.byId(id)).then((r) => r.data);

/** The starting Markdown for a new agent, plus the size limit. */
export const getAgentTemplate = () => api.get<AgentTemplate>(ENDPOINTS.agents.template).then((r) => r.data);

/** Without `content`, the backend starts from the template. */
export const createAgent = (payload: { name?: string; content?: string } = {}) =>
  api.post<Agent>(ENDPOINTS.agents.create, payload).then((r) => r.data);

/** Only the user's own agents — the system agent (BooKI) can't be duplicated. */
export const duplicateAgent = (id: number) =>
  api.post<Agent>(ENDPOINTS.agents.duplicate(id), {}).then((r) => r.data);

export const updateAgent = (id: number, payload: { name?: string; content?: string }) =>
  api.patch<Agent>(ENDPOINTS.agents.byId(id), payload).then((r) => r.data);

export const deleteAgent = (id: number) => api.delete(ENDPOINTS.agents.byId(id));

/** Pick the agent new sessions start with. Returns the refreshed list. */
export const setDefaultAgent = (agentId: number) =>
  api.put<AgentSummary[]>(ENDPOINTS.agents.setDefault, { agentId }).then((r) => r.data);
