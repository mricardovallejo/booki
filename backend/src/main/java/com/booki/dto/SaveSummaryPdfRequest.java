package com.booki.dto;

import lombok.Data;

/** Options for saving a summary already in the chat as a PDF. Both optional. */
@Data
public class SaveSummaryPdfRequest {

    /** Add a cover page in the document's color. */
    private Boolean includeCover;

    /** Also email the PDF (one address or several separated by ";"). Blank = just save it. */
    private String email;
}
