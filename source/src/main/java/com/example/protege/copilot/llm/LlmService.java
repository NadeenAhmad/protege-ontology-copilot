package com.example.protege.copilot.llm;

import javax.swing.SwingUtilities;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Front door to the model providers.
 *
 * Owns the settings, the secret store and a single background thread. Every call
 * runs off the Swing event thread and reports back on it, so a slow local model
 * can never freeze Protégé's UI.
 */
public final class LlmService {

    private final LlmSettings settings = new LlmSettings();
    private final SecretStore secrets = new SecretStore();
    private final ExecutorService worker;

    public LlmService() {
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "ontology-copilot-llm");
            thread.setDaemon(true);
            return thread;
        };
        this.worker = Executors.newSingleThreadExecutor(factory);
    }

    public LlmSettings settings() {
        return settings;
    }

    /** Since 0.9.26: after the user saves or removes a key, the status line looks again at once. */
    public synchronized void forgetKeyOrigin() {
        originFor = "";
    }

    public SecretStore secrets() {
        return secrets;
    }

    /** Builds a client for the current provider. */
    public LlmClient client() {
        switch (settings.provider()) {
            case ANTHROPIC: return new AnthropicClient(settings, secrets);
            case GEMINI:    return new GeminiClient(settings, secrets);
            case OLLAMA:    return new OllamaClient(settings);
            default:        return new OpenAiClient(settings, secrets);
        }
    }

    /** True when a request could actually succeed right now. */
    public boolean isConfigured() {
        if (!settings.provider().requiresApiKey()) {
            return true;
        }
        return secrets.originOf(settings.provider().envVarName(),
                settings.provider().keychainAccount()) != SecretStore.Origin.ABSENT;
    }

    /**
     * Since 0.9.26 where the key comes from is remembered for a few seconds: the status line is
     * redrawn on every ontology change, and on macOS each lookup starts a Keychain process, which
     * froze Protégé for 10-16 s while 80 changes were applied.
     */
    private String originFor = "";
    private SecretStore.Origin origin = SecretStore.Origin.ABSENT;
    private long originAt;
    private static final long ORIGIN_MILLIS = 5_000L;

    private synchronized SecretStore.Origin cachedOrigin(LlmProvider provider) {
        String key = provider.name() + "|" + provider.keychainAccount();
        long now = System.currentTimeMillis();
        if (!key.equals(originFor) || now - originAt > ORIGIN_MILLIS) {
            origin = secrets.originOf(provider.envVarName(), provider.keychainAccount());
            originFor = key;
            originAt = now;
        }
        return origin;
    }

    /** One-line status for the UI, safe to display. */
    public String statusLine() {
        LlmProvider provider = settings.provider();
        if (!provider.requiresApiKey()) {
            return provider.label() + " · " + settings.model()
                    + " · local, no API key needed";
        }
        SecretStore.Origin origin = cachedOrigin(provider);
        if (origin == SecretStore.Origin.ABSENT) {
            return provider.label() + " · " + settings.model() + " · no API key configured";
        }
        return provider.label() + " · " + settings.model() + " · key from " + origin.label();
    }

    /**
     * Runs a completion in the background.
     *
     * @param onSuccess invoked on the EDT with the model's text
     * @param onError   invoked on the EDT with a scrubbed, user-facing message
     */
    public java.util.concurrent.Future<?> completeAsync(String systemPrompt, String userPrompt,
                              Consumer<String> onSuccess, Consumer<String> onError) {
        return completeAsync(systemPrompt, userPrompt, onSuccess, onError, null);
    }

    /**
     * As above, but a reply cut off by the output limit goes to {@code onOutputLimit} (when not null)
     * instead of {@code onError}: a cut-off belongs to that one request, unlike connection, key or
     * quota failures, so a caller making a series of calls can go on with the next one.
     */
    public java.util.concurrent.Future<?> completeAsync(String systemPrompt, String userPrompt,
                              Consumer<String> onSuccess, Consumer<String> onError,
                              Consumer<String> onOutputLimit) {
        LlmClient client = client();
        return current = worker.submit(() -> {
            try {
                String result = client.complete(systemPrompt, userPrompt);
                SwingUtilities.invokeLater(() -> onSuccess.accept(result));
            } catch (OutputLimitException e) {
                Consumer<String> target = onOutputLimit != null ? onOutputLimit : onError;
                SwingUtilities.invokeLater(() -> target.accept(e.getMessage()));
            } catch (LlmException e) {
                SwingUtilities.invokeLater(() -> onError.accept(e.getMessage()));
            } catch (RuntimeException e) {
                String message = Redaction.scrub(String.valueOf(e.getMessage()));
                SwingUtilities.invokeLater(() -> onError.accept("Unexpected failure: " + message));
            }
        });
    }

    /**
     * Runs a staged workflow on the same single LLM worker as ordinary chat.
     * The task may make multiple sequential provider calls. Callers must obtain
     * informed consent for the whole sequence before submitting it.
     */
    public <T> java.util.concurrent.Future<?> runWorkflowAsync(Function<LlmClient, T> task,
                                     Consumer<T> onSuccess,
                                     Consumer<String> onError) {
        LlmClient client = client();
        return current = worker.submit(() -> {
            try {
                T result = task.apply(client);
                SwingUtilities.invokeLater(() -> onSuccess.accept(result));
            } catch (RuntimeException e) {
                String message = Redaction.scrub(String.valueOf(e.getMessage()));
                SwingUtilities.invokeLater(() -> onError.accept(message));
            }
        });
    }

    /** The most recently submitted request, so the user can stop it. */
    private volatile java.util.concurrent.Future<?> current;

    /**
     * Stops the request in progress: a queued one never starts, a running one is
     * interrupted, which aborts the wait for the provider's reply. Its callbacks may
     * still fire with an "interrupted" error, so callers ignore late results.
     */
    /**
     * Since 0.9.31: stops this one request (the handle completeAsync or runWorkflowAsync returned). cancelCurrent stops
     * whatever was submitted last, which could be someone else's: a Change Explanation that stopped itself also
     * stopped a Direct NL→OWL draft started after it.
     */
    public void cancel(java.util.concurrent.Future<?> request) {
        if (request != null && !request.isDone()) {
            request.cancel(true);
        }
    }

    public void cancelCurrent() {
        java.util.concurrent.Future<?> running = current;
        if (running != null && !running.isDone()) {
            running.cancel(true);
        }
    }

    /** Zeroes any session-held key and stops the worker. Called on view dispose. */
    public void dispose() {
        secrets.clearSession();
        worker.shutdownNow();
    }
}
