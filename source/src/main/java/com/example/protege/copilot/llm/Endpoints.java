package com.example.protege.copilot.llm;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Transport-safety rules for provider endpoints.
 *
 * The rule we enforce: a bearer token may only ever be written onto a TLS
 * connection, or onto a loopback connection where there is no network to sniff.
 * Anything else is refused before a single byte of the key is serialised.
 */
public final class Endpoints {

    private Endpoints() {
    }

    /** True if the URL's host resolves to this machine. */
    public static boolean isLoopback(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null) {
                return false;
            }
            String lower = host.toLowerCase(Locale.ROOT);
            if (lower.equals("localhost") || lower.equals("127.0.0.1") || lower.equals("::1")
                    || lower.equals("[::1]")) {
                return true;
            }
            InetAddress address = InetAddress.getByName(host);
            return address.isLoopbackAddress() || address.isAnyLocalAddress();
        } catch (UnknownHostException | IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Validates an endpoint before any credential is attached.
     *
     * @param url          the endpoint to check
     * @param carriesSecret whether an API key will be sent to it
     * @return null if acceptable, otherwise the reason to refuse
     */
    public static String validate(String url, boolean carriesSecret) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return "That endpoint is not a valid URL.";
        }
        String scheme = uri.getScheme();
        if (scheme == null || uri.getHost() == null) {
            return "The endpoint needs a scheme and a host, e.g. https://api.openai.com/v1/chat/completions";
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return "Only http and https endpoints are supported.";
        }
        if (scheme.equals("http") && !isLoopback(url)) {
            return carriesSecret
                    ? "Refusing to send an API key over plain http to a remote host. Use https."
                    : "Refusing to send your project material over plain http to a remote host. Use https.";
        }
        return null;
    }
}
