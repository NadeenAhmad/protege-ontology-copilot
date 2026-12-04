package com.example.protege.copilot.llm;

/** A failure talking to a model provider. Messages are already scrubbed. */
public class LlmException extends Exception {

    private static final long serialVersionUID = 1L;

    public LlmException(String message) {
        super(Redaction.scrub(message));
    }

    public LlmException(String message, Throwable cause) {
        super(Redaction.scrub(message), cause);
    }
}
