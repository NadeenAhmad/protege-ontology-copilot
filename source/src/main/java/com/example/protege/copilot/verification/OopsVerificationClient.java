package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.model.OWLOntology;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Optional online OOPS! scan. No network call may occur without explicit caller consent.
 * This is a diagnostic tool, not a substitute for formal or logical verification.
 * Consumers MUST run this off the Swing event dispatch thread and reject stale results.
 */
public final class OopsVerificationClient {
    public static final String SERVICE_URL = "https://oops.linkeddata.es/rest";
    public static final int MAX_ONTOLOGY_BYTES = 3_000_000;
    private static final int MAX_RESPONSE_BYTES = 2_000_000;

    @FunctionalInterface
    public interface Transport {
        String postXml(String url, byte[] body) throws Exception;
    }

    private OopsVerificationClient() { }

    public static List<VerificationFinding> scan(OWLOntology detachedSnapshot,
                                                   boolean confirmedByUser) throws Exception {
        if (!confirmedByUser) throw new IllegalStateException("Explicit permission is required for OOPS! uploads.");
        if (detachedSnapshot == null) throw new IllegalArgumentException("Detached snapshot is required.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        detachedSnapshot.getOWLOntologyManager().saveOntology(detachedSnapshot, bytes);
        return scanSerialized(bytes.toString(StandardCharsets.UTF_8.name()), true, new HttpsTransport());
    }

    /** Injectable transport permits entirely offline tests; production always uses HTTPS endpoint. */
    public static List<VerificationFinding> scanSerialized(String serializedOntology,
            boolean confirmedByUser, Transport transport) throws Exception {
        if (!confirmedByUser) throw new IllegalStateException("Explicit permission is required for OOPS! uploads.");
        if (serializedOntology == null || serializedOntology.trim().isEmpty())
            throw new IllegalArgumentException("No ontology content to verify.");
        if (transport == null) throw new IllegalArgumentException("OOPS! transport is required.");
        byte[] source = serializedOntology.getBytes(StandardCharsets.UTF_8);
        if (source.length > MAX_ONTOLOGY_BYTES)
            throw new IllegalArgumentException("Ontology exceeds the 3 MB OOPS! upload limit.");
        String safeCdata = serializedOntology.replace("]]>", "]]]]><![CDATA[>");
        String request = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<OOPSRequest><OntologyUrl></OntologyUrl><OntologyContent><![CDATA["
                + safeCdata + "]]></OntologyContent><Pitfalls></Pitfalls>"
                + "<OutputFormat>XML</OutputFormat></OOPSRequest>";
        String response = transport.postXml(SERVICE_URL, request.getBytes(StandardCharsets.UTF_8));
        if (response == null || response.getBytes(StandardCharsets.UTF_8).length > MAX_RESPONSE_BYTES)
            throw new IllegalStateException("OOPS! response was missing or exceeded the 2 MB limit.");
        return OopsXmlParser.parse(response);
    }

    /** The XML request OOPS!'s REST service expects: the ontology inline, every pitfall, an XML answer. */
    static String requestBody(String serializedOntology) {
        String safeCdata = serializedOntology.replace("]]>", "]]]]><![CDATA[>");
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<OOPSRequest><OntologyUrl></OntologyUrl><OntologyContent><![CDATA["
                + safeCdata + "]]></OntologyContent><Pitfalls></Pitfalls>"
                + "<OutputFormat>XML</OutputFormat></OOPSRequest>";
    }

    /**
     * Since 0.9.28: sends {@code rdfXml} (built by {@link OopsDraftScan}, which the user agreed to send) and reads
     * the pitfalls with their importance. Throws when the service gives no usable answer. Blocking: call it off
     * the Swing thread.
     */
    public static List<OopsPitfall> scanPitfalls(String rdfXml, Transport transport) throws Exception {
        if (rdfXml == null || rdfXml.trim().isEmpty()) throw new IllegalArgumentException("No ontology content to check.");
        if (transport == null) throw new IllegalArgumentException("OOPS! transport is required.");
        if (rdfXml.getBytes(StandardCharsets.UTF_8).length > MAX_ONTOLOGY_BYTES)
            throw new IllegalArgumentException("The ontology is larger than the 3 MB OOPS! accepts.");
        String response = transport.postXml(SERVICE_URL, requestBody(rdfXml).getBytes(StandardCharsets.UTF_8));
        if (response == null || response.getBytes(StandardCharsets.UTF_8).length > MAX_RESPONSE_BYTES)
            throw new IllegalStateException("OOPS! gave no answer, or one larger than 2 MB.");
        return OopsXmlParser.parsePitfalls(response);
    }

    /**
     * Since 0.9.28: whether the OOPS! service answers at all (a HEAD request for its home page; nothing about the
     * ontology is sent). Used before a NeOn-GPT run to say up front that the check will be skipped.
     */
    public static boolean reachable(int timeoutMillis) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("https://oops.linkeddata.es/").openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout(timeoutMillis);
            connection.setReadTimeout(timeoutMillis);
            connection.setRequestProperty("User-Agent", "Ontology-Copilot-Protege-plugin");
            int status = connection.getResponseCode();
            return status > 0 && status < 500;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Since 0.9.28: one HTTPS request that can be stopped from another thread ({@link #cancel()}, for Skip),
     * with its own answer time limit. A stopped request throws {@link java.util.concurrent.CancellationException}.
     */
    public static final class Call implements Transport {
        private final int readTimeoutMillis;
        private volatile HttpURLConnection connection;
        private volatile boolean cancelled;

        public Call(int readTimeoutMillis) {
            this.readTimeoutMillis = readTimeoutMillis;
        }

        public void cancel() {
            cancelled = true;
            HttpURLConnection c = connection;
            if (c != null) c.disconnect();
        }

        public boolean cancelled() { return cancelled; }

        @Override public String postXml(String url, byte[] body) throws Exception {
            if (cancelled) throw new java.util.concurrent.CancellationException("Skipped.");
            try {
                return new HttpsTransport(readTimeoutMillis, c -> connection = c).postXml(url, body);
            } catch (Exception e) {
                if (cancelled) throw new java.util.concurrent.CancellationException("Skipped.");
                throw e;
            } finally {
                connection = null;
            }
        }
    }

    private static final class HttpsTransport implements Transport {
        private final int readTimeoutMillis;
        private final java.util.function.Consumer<HttpURLConnection> opened;

        HttpsTransport() {
            this(45_000, c -> { });
        }

        HttpsTransport(int readTimeoutMillis, java.util.function.Consumer<HttpURLConnection> opened) {
            this.readTimeoutMillis = readTimeoutMillis;
            this.opened = opened;
        }

        @Override public String postXml(String url, byte[] body) throws Exception {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            opened.accept(connection);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(12_000);
            connection.setReadTimeout(readTimeoutMillis);
            connection.setRequestProperty("User-Agent", "Ontology-Copilot-Protege-plugin");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/xml; charset=UTF-8");
            connection.setRequestProperty("Accept", "application/xml");
            try {
                try (OutputStream os = connection.getOutputStream()) { os.write(body); }
                int status = connection.getResponseCode();
                if (status != 200) {
                    String diagnostic = "";
                    try (InputStream errorBody = connection.getErrorStream()) {
                        if (errorBody != null) {
                            ByteArrayOutputStream excerpt = new ByteArrayOutputStream();
                            byte[] part = new byte[256];
                            int count;
                            while ((count = errorBody.read(part)) != -1 && excerpt.size() < 512)
                                excerpt.write(part, 0, Math.min(count, 512 - excerpt.size()));
                            // Do not print full remote HTML documents or any ontology content.
                            diagnostic = excerpt.toString(StandardCharsets.UTF_8.name())
                                    .replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
                            if (diagnostic.length() > 160) diagnostic = diagnostic.substring(0, 160);
                        }
                    } catch (IOException ignored) { /* HTTP status is enough to diagnose */ }
                    throw new IllegalStateException("OOPS! HTTP " + status
                            + (diagnostic.isEmpty() ? "" : " — " + diagnostic)
                            + ". Service scan NOT completed.");
                }
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                try (InputStream stream = connection.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = stream.read(buf)) != -1) {
                        if (response.size() + n > MAX_RESPONSE_BYTES)
                            throw new IllegalStateException("OOPS! response exceeded 2 MB.");
                        response.write(buf, 0, n);
                    }
                }
                return response.toString(StandardCharsets.UTF_8.name());
            } finally { connection.disconnect(); }
        }
    }
}
