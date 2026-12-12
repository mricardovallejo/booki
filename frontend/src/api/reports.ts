import api from './client';
import { ENDPOINTS } from '../config/endpoints';
import type { SentReport } from '../types';

export const downloadReportFile = (reportId: number) =>
  api.get(ENDPOINTS.reports.file(reportId), { responseType: 'blob' }).then((r) => r.data as Blob);

/** Saves a summary already in the chat as a PDF report — no new summary is generated. */
export const saveSummaryAsPdf = (sessionId: number, messageId: number) =>
  api.post<SentReport>(ENDPOINTS.sessions.messagePdf(sessionId, messageId), {}).then((r) => r.data);
