package com.booki.service;

import com.booki.ai.ActivityContent;
import com.booki.domain.Session;
import com.booki.dto.GenerateSummaryRequest;
import com.booki.dto.SaveSummaryPdfRequest;
import com.booki.dto.SendReportRequest;
import com.booki.dto.SentReportResponse;
import org.springframework.core.io.Resource;

import java.util.List;

public interface ReportService {
    List<SentReportResponse> listReports(Long userId, Long sessionId);
    SentReportResponse sendProgressReport(Long userId, Long sessionId, SendReportRequest request);
    SentReportResponse sendQuizReport(Long userId, Long sessionId, SendReportRequest request);
    /**
     * A summary, written as it is generated. Invalid input throws
     * before {@link SummaryStreamListener#onStart}; after that, every outcome
     * goes to the listener.
     */
    void streamSummary(Long userId, Long sessionId, GenerateSummaryRequest request, SummaryStreamListener listener);

    /** An image cut from the book for one of this session's summaries. */
    Resource getSummaryFigure(Long userId, Long sessionId, String figureId);

    Resource downloadReportFile(Long userId, Long reportId);

    /**
     * Saves a summary message already in this session's chat as a PDF report —
     * no model call. Only BooKI messages that ran the summary skill qualify.
     */
    SentReportResponse saveSummaryAsPdf(Long userId, Long sessionId, Long messageId, SaveSummaryPdfRequest request);
}
