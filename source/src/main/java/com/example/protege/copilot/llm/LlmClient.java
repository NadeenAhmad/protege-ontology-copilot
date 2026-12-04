package com.example.protege.copilot.llm;

/** A single-turn chat completion against some provider. */
public interface LlmClient {

    /**
     * Sends one system + user prompt pair and returns the model's text.
     *
     * Implementations must never include the API key in a thrown message and must
     * never write it anywhere but the Authorization header.
     */
    String complete(String systemPrompt, String userPrompt) throws LlmException;

    /** The exact request body that would be sent, for the pre-send preview. */
    String previewRequestBody(String systemPrompt, String userPrompt);

    /** Human-readable description of where this request goes. */
    String describeDestination();

    /**
     * The same client with twice the output limit (at most 32,000 tokens; 16,384 from the default 8,192), for one
     * retry after an output-limit cut-off (0.9.19). A client without an adjustable limit returns itself.
     */
    default LlmClient withLargerOutputBudget() {
        return this;
    }
}
