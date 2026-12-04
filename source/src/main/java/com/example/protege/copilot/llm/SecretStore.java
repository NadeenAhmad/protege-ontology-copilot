package com.example.protege.copilot.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Resolves the API key for a remote provider, in a deliberate order of preference.
 *
 * <ol>
 *   <li><b>Environment variable</b> (e.g. {@code OPENAI_API_KEY}) - we only ever read
 *       it, never write it. Best for CI or for users who already manage secrets
 *       outside the app.</li>
 *   <li><b>macOS Keychain</b> - encrypted at rest and access-controlled by the OS.
 *       Both read and write go through {@code /usr/bin/security} with the secret on
 *       <em>stdin</em>, never in {@code argv}, so it never appears in {@code ps}
 *       output or shell history.</li>
 *   <li><b>Session only</b> - held in a {@code char[]} for this Protege session and
 *       zeroed on dispose. Nothing touches disk.</li>
 * </ol>
 *
 * What this class deliberately does <em>not</em> do: write the key into Protege's
 * {@code Preferences}. That backing store is a plaintext plist/prefs file, which is
 * the wrong place for a credential no matter how convenient it would be.
 */
public final class SecretStore {

    /** Keychain service name under which we file our secrets. */
    public static final String KEYCHAIN_SERVICE = "protege-ontology-copilot";

    private static final long PROCESS_TIMEOUT_SECONDS = 10L;

    /** Where a resolved key came from - shown in the UI so the user is never guessing. */
    public enum Origin {
        ENVIRONMENT("environment variable"),
        KEYCHAIN("macOS Keychain"),
        SESSION("this session only (not persisted)"),
        ABSENT("not configured");

        private final String label;

        Origin(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A resolved secret plus its provenance. Call {@link #close()} when done. */
    public static final class Resolved implements AutoCloseable {
        private final char[] secret;
        private final Origin origin;

        Resolved(char[] secret, Origin origin) {
            this.secret = secret;
            this.origin = origin;
        }

        public boolean isPresent() {
            return secret != null && secret.length > 0;
        }

        public char[] secret() {
            return secret;
        }

        public Origin origin() {
            return origin;
        }

        /** Zeroes the copy held by this handle. */
        @Override
        public void close() {
            if (secret != null) {
                Arrays.fill(secret, '\0');
            }
        }
    }

    /**
     * Session keys, one per provider (by Keychain account). A single shared slot would
     * send a key typed for one provider to another one that has no key of its own.
     */
    private final java.util.Map<String, char[]> sessionSecrets = new java.util.HashMap<>();

    // ------------------------------------------------------------------ lookup

    /**
     * Resolves a key by trying environment, then Keychain, then session memory.
     * The caller owns the returned handle and should close it.
     */
    public Resolved resolve(String envVarName, String keychainAccount) {
        String fromEnv = envVarName == null ? null : System.getenv(envVarName);
        if (fromEnv != null && !fromEnv.trim().isEmpty()) {
            return new Resolved(fromEnv.trim().toCharArray(), Origin.ENVIRONMENT);
        }

        if (isMac() && keychainAccount != null) {
            char[] fromKeychain = readKeychain(keychainAccount);
            if (fromKeychain != null && fromKeychain.length > 0) {
                return new Resolved(fromKeychain, Origin.KEYCHAIN);
            }
        }

        char[] sessionSecret = keychainAccount == null ? null : sessionSecrets.get(keychainAccount);
        if (sessionSecret != null && sessionSecret.length > 0) {
            return new Resolved(Arrays.copyOf(sessionSecret, sessionSecret.length), Origin.SESSION);
        }

        return new Resolved(null, Origin.ABSENT);
    }

    /** Reports where a key would come from, without copying the secret out. */
    public Origin originOf(String envVarName, String keychainAccount) {
        try (Resolved resolved = resolve(envVarName, keychainAccount)) {
            return resolved.origin();
        }
    }

    // ----------------------------------------------------------------- session

    /** Holds one provider's key in memory for this session only. The caller's array is copied. */
    public void setSessionSecret(String keychainAccount, char[] secret) {
        clearSession(keychainAccount);
        if (keychainAccount != null && secret != null && secret.length > 0) {
            sessionSecrets.put(keychainAccount, Arrays.copyOf(secret, secret.length));
        }
    }

    /** Zeroes and drops one provider's in-memory key. */
    public void clearSession(String keychainAccount) {
        char[] old = keychainAccount == null ? null : sessionSecrets.remove(keychainAccount);
        if (old != null) {
            Arrays.fill(old, '\0');
        }
    }

    /** Zeroes and drops every in-memory key. Called on view dispose. */
    public void clearSession() {
        for (char[] secret : sessionSecrets.values()) {
            Arrays.fill(secret, '\0');
        }
        sessionSecrets.clear();
    }

    // ---------------------------------------------------------------- keychain

    public static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    /**
     * Reads a secret from the login Keychain.
     *
     * {@code find-generic-password -w} prints only the password, and takes no secret
     * on the command line, so nothing sensitive is exposed via {@code argv}.
     */
    private char[] readKeychain(String account) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "/usr/bin/security", "find-generic-password",
                    "-s", KEYCHAIN_SERVICE, "-a", account, "-w");
            pb.redirectErrorStream(false);
            Process proc = pb.start();
            String value;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                value = reader.readLine();
            }
            if (!proc.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return null;
            }
            // Exit code 44 = item not found; anything non-zero means "no key here".
            if (proc.exitValue() != 0 || value == null || value.trim().isEmpty()) {
                return null;
            }
            return value.trim().toCharArray();
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return null;
        }
    }

    /**
     * Writes a secret into the login Keychain, replacing any existing item.
     *
     * {@code add-generic-password -U -w} with no inline value prompts for the password
     * and then for a confirmation, so we feed the value twice on stdin. This keeps the
     * secret out of {@code argv} - passing it as {@code -w <value>} would make it
     * readable by any local process running {@code ps}.
     *
     * @return null on success, or a human-readable error
     */
    public String writeKeychain(String account, char[] secret) {
        if (!isMac()) {
            return "The Keychain is only available on macOS.";
        }
        if (secret == null || secret.length == 0) {
            return "Refusing to store an empty key.";
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "/usr/bin/security", "add-generic-password",
                    "-s", KEYCHAIN_SERVICE,
                    "-a", account,
                    "-D", "Ontology Copilot API key",
                    "-U",   // update in place if the item already exists
                    "-w");  // no value here on purpose: prompt, and we answer on stdin
            pb.redirectErrorStream(true);
            Process proc = pb.start();

            try (OutputStream stdin = proc.getOutputStream()) {
                byte[] bytes = toUtf8(secret);
                try {
                    // Once for "password data for new item:", once for "retype".
                    stdin.write(bytes);
                    stdin.write('\n');
                    stdin.write(bytes);
                    stdin.write('\n');
                    stdin.flush();
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            }

            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            if (!proc.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return "Timed out talking to the Keychain.";
            }
            if (proc.exitValue() != 0) {
                return "Keychain refused the write: " + Redaction.scrub(output.toString().trim());
            }
            return null;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return "Could not run /usr/bin/security: " + Redaction.scrub(String.valueOf(e.getMessage()));
        }
    }

    /** Removes our Keychain item for the given account. Returns null on success. */
    public String deleteKeychain(String account) {
        if (!isMac()) {
            return "The Keychain is only available on macOS.";
        }
        try {
            Process proc = new ProcessBuilder(
                    "/usr/bin/security", "delete-generic-password",
                    "-s", KEYCHAIN_SERVICE, "-a", account)
                    .redirectErrorStream(true)
                    .start();
            if (!proc.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return "Timed out talking to the Keychain.";
            }
            return proc.exitValue() == 0 ? null : "No Keychain entry to remove.";
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return "Could not run /usr/bin/security.";
        }
    }

    /** UTF-8 encodes a char[] without ever materialising an interned String. */
    private static byte[] toUtf8(char[] chars) {
        java.nio.ByteBuffer buffer = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(chars));
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        // Wipe the encoder's backing array too.
        if (buffer.hasArray()) {
            Arrays.fill(buffer.array(), (byte) 0);
        }
        return bytes;
    }
}
