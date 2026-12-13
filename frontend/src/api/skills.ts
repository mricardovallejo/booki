import api from './client';
import { ENDPOINTS } from '../config/endpoints';
import type { Skill, SkillTemplate, UserSkill } from '../types';

/** Core skills first, then the user's own. */
export const listSkills = () => api.get<Skill[]>(ENDPOINTS.skills.list).then((r) => r.data);

/** The starting Markdown for a new skill, plus the size limit. */
export const getSkillTemplate = () => api.get<SkillTemplate>(ENDPOINTS.skills.template).then((r) => r.data);

export const getUserSkill = (id: number) => api.get<UserSkill>(ENDPOINTS.skills.byId(id)).then((r) => r.data);

/** Without `content`, the backend starts from the template; without `key`, it derives one from the name. */
export const createUserSkill = (payload: { key?: string; content?: string } = {}) =>
  api.post<UserSkill>(ENDPOINTS.skills.create, payload).then((r) => r.data);

/** The key never changes after creation — agents refer to it. */
export const updateUserSkill = (id: number, payload: { content: string }) =>
  api.patch<UserSkill>(ENDPOINTS.skills.byId(id), payload).then((r) => r.data);

export const deleteUserSkill = (id: number) => api.delete(ENDPOINTS.skills.byId(id));
