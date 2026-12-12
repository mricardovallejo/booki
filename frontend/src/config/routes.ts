export const ROUTES = {
  login: '/login',
  forgotPassword: '/forgot-password',
  resetPassword: '/reset-password',
  home: '/',
  library: '/#library',
  tags: '/#tags',
  agents: '/agents',
  agent: (id: number | string) => `/agents/${id}`,
  skills: '/agents?tab=skills',
  profile: '/profile',
  session: (sessionId: number | string) => `/sessions/${sessionId}`
} as const;
