/**
 * Base URL the API client prepends to every path below.
 *
 * Unset (local dev) → `/api`, a same-origin path the Vite dev server proxies to
 * the backend (see `vite.config.ts`). Set `VITE_API_BASE_URL` (deployed build,
 * where the frontend and backend are separate origins) to the backend's API
 * root, e.g. `https://booki-backend.example.run.app/api` — no trailing slash.
 */
export const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api';

/**
 * False only when a production build points at a plaintext http:// backend — in
 * that case callers must not attach the bearer token (it would travel
 * unencrypted). Always true in dev (same-origin `/api` proxy) and for https.
 */
export const API_BASE_IS_SECURE = !(import.meta.env.PROD && /^http:\/\//i.test(API_BASE));

export const ENDPOINTS = {
  auth: {
    login: '/auth/login',
    register: '/auth/register',
    forgotPassword: '/auth/forgot-password',
    resetPassword: '/auth/reset-password'
  },
  users: {
    me: '/users/me',
    updateMe: '/users/me',
    changePassword: '/users/me/password'
  },
  documents: {
    list: '/documents',
    create: '/documents',
    byId: (id: number) => `/documents/${id}`,
    delete: (id: number) => `/documents/${id}`,
    file: (id: number) => `/documents/${id}/file`,
    detectPagination: (id: number) => `/documents/${id}/pagination/detect`,
    updatePagination: (id: number) => `/documents/${id}/pagination`
  },
  tags: {
    list: '/collections',
    create: '/collections',
    byId: (id: number) => `/collections/${id}`,
    addDocument: (tagId: number, documentId: number) => `/collections/${tagId}/documents/${documentId}`,
    removeDocument: (tagId: number, documentId: number) => `/collections/${tagId}/documents/${documentId}`
  },
  agents: {
    list: '/agents',
    create: '/agents',
    template: '/agents/template',
    setDefault: '/agents/default',
    byId: (id: number) => `/agents/${id}`,
    duplicate: (id: number) => `/agents/${id}/duplicate`
  },
  skills: {
    list: '/skills',
    create: '/skills',
    template: '/skills/template',
    byId: (id: number) => `/skills/${id}`
  },
  sessions: {
    create: '/sessions',
    byId: (id: number) => `/sessions/${id}`,
    currentPage: (id: number) => `/sessions/${id}/current-page`,
    messages: (id: number) => `/sessions/${id}/messages`,
    messagePdf: (id: number, messageId: number) => `/sessions/${id}/messages/${messageId}/pdf`,
    voice: (id: number) => `/sessions/${id}/voice`,
    quiz: (id: number) => `/sessions/${id}/quiz`,
    quizAnswer: (id: number) => `/sessions/${id}/quiz/answer`,
    quizAttempts: (id: number) => `/sessions/${id}/quiz/attempts`,
    progress: (id: number) => `/sessions/${id}/progress`,
    notifications: (id: number) => `/sessions/${id}/notifications`,
    context: (id: number) => `/sessions/${id}/context`,
    reports: (id: number) => `/sessions/${id}/reports`,
    reportProgress: (id: number) => `/sessions/${id}/reports/progress`,
    reportQuiz: (id: number) => `/sessions/${id}/reports/quiz`,
    summaryStream: (id: number) => `/sessions/${id}/summary/stream`,
    figure: (id: number, figureId: string) => `/sessions/${id}/figures/${figureId}`
  },
  reports: {
    file: (id: number) => `/reports/${id}/file`
  },
  voice: {
    capabilities: '/voice/capabilities'
  }
} as const;
