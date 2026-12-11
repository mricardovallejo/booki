import api from './client';
import { ENDPOINTS } from '../config/endpoints';
import type { Skill } from '../types';

export const listSkills = () => api.get<Skill[]>(ENDPOINTS.skills.list).then((r) => r.data);
