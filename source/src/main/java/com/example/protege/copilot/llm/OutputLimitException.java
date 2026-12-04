package com.example.protege.copilot.llm;

/** Provider confirmed that the generated output was cut off by its token budget. */
public final class OutputLimitException extends LlmException {
    private static final long serialVersionUID = 1L;

    public OutputLimitException(String message) {
        super(message);
    }
}
