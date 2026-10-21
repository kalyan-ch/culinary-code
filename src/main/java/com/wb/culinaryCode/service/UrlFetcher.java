package com.wb.culinaryCode.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Fetches a page the user named without letting the server be steered at anything internal
 * (SSRF): http(s) on default ports only, every resolved address must be public, redirects are
 * followed by hand so each hop is checked, and the whole read is capped in time and size.
 *
 * <p>ponytail: the host is resolved here and again by the HTTP client when it connects, so DNS
 * rebinding can slip between the two. Fine for a personal app; connect to the checked IP
 * before the app is public.
 */
@Slf4j
@Component
public class UrlFetcher {

    private static final int MAX_REDIRECTS = 3;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final long MAX_BYTES = 3 * 1024 * 1024;
    private static final String USER_AGENT = "CulinaryCode/0.1 (recipe import)";

    /** Reads the body only for a 2xx HTML response; anything else comes back with a null body. */
    private static final HttpResponse.BodyHandler<String> HTML_ONLY = HttpResponse.BodyHandlers.limiting(
            info -> isSuccessfulHtml(info)
                    ? HttpResponse.BodyHandlers.ofString().apply(info)
                    : HttpResponse.BodySubscribers.replacing(null),
            MAX_BYTES);

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT)
            .build();

    /** The page's HTML, or a 400 (bad or blocked URL) / 502 (the site wouldn't give us a page). */
    public String fetchHtml(String url) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        URI uri;
        try {
            uri = checkAllowed(new URI(url.trim()));
        } catch (URISyntaxException e) {
            throw invalid();
        }

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            var response = send(uri, deadline);
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                var location = response.headers().firstValue("Location").orElseThrow(UrlFetcher::unreadable);
                uri = redirectTarget(uri, location);
                continue;
            }
            if (status == 403 || status == 429) {
                throw new ResponseStatusException(BAD_GATEWAY, "That site blocked the import");
            }
            if (response.body() == null) {
                throw unreadable();
            }
            return response.body();
        }
        throw unreadable();
    }

    URI checkAllowed(URI uri) {
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null
                || uri.getRawUserInfo() != null || !(port == -1 || port == 80 || port == 443)) {
            throw invalid();
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(uri.getHost());
        } catch (UnknownHostException e) {
            throw new ResponseStatusException(BAD_REQUEST, "Couldn't find that website");
        }
        // Every address, not just the first: the client may connect to any of them.
        if (Arrays.stream(addresses).anyMatch(UrlFetcher::isInternal)) {
            throw new ResponseStatusException(BAD_REQUEST, "That address isn't allowed");
        }
        return uri;
    }

    URI redirectTarget(URI from, String location) {
        try {
            return checkAllowed(from.resolve(new URI(location.trim())));
        } catch (URISyntaxException e) {
            throw unreadable();
        }
    }

    private HttpResponse<String> send(URI uri, long deadline) {
        var request = HttpRequest.newBuilder(uri)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml")
                .GET()
                .build();
        // get() with the remaining budget rather than HttpRequest.timeout(), which stops counting
        // once headers arrive; this bounds the body download too.
        var future = client.sendAsync(request, HTML_ONLY);
        try {
            return future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw unreadable();
        } catch (ExecutionException | TimeoutException e) {
            future.cancel(true);
            log.warn("Recipe import couldn't read {}: {}", uri, e.toString());
            throw unreadable();
        }
    }

    private static boolean isSuccessfulHtml(HttpResponse.ResponseInfo info) {
        var type = info.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
        return info.statusCode() / 100 == 2
                && (type.startsWith("text/html") || type.startsWith("application/xhtml+xml"));
    }

    static boolean isInternal(InetAddress address) {
        var bytes = address.getAddress();
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || address.isMulticastAddress() || address.isAnyLocalAddress()
                || (address instanceof Inet4Address && bytes[0] == 0)                // 0.0.0.0/8
                || (address instanceof Inet6Address && (bytes[0] & 0xfe) == 0xfc);   // fc00::/7 unique-local
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(BAD_REQUEST, "Enter a web address starting with http:// or https://");
    }

    private static ResponseStatusException unreadable() {
        return new ResponseStatusException(BAD_GATEWAY, "Couldn't read that page");
    }
}
