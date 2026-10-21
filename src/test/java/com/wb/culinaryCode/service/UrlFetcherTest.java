package com.wb.culinaryCode.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only the SSRF guard is tested; every host here is an IP literal or localhost, so nothing touches the network. */
class UrlFetcherTest {

    private final UrlFetcher fetcher = new UrlFetcher();

    @ParameterizedTest
    @DisplayName("rejects internal addresses, other schemes, odd ports and credentials with a 400")
    @ValueSource(strings = {
            "http://127.0.0.1/", "http://localhost/", "http://10.0.0.5/", "http://172.16.0.1/",
            "http://192.168.1.1/", "http://169.254.169.254/latest/meta-data/", "http://0.0.0.0/",
            "http://224.0.0.1/", "http://[::1]/", "http://[fc00::1]/", "http://[fe80::1]/",
            "http://[::ffff:127.0.0.1]/", "file:///etc/passwd", "ftp://93.184.215.14/",
            "http://93.184.215.14:8090/", "http://user:pw@93.184.215.14/", "not a url", "93.184.215.14/recipe",
    })
    void rejects(String url) {
        assertThatThrownBy(() -> fetcher.fetchHtml(url))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    @Test
    @DisplayName("allows a public address on a default port")
    void allowsPublic() throws Exception {
        var uri = new URI("https://93.184.215.14:443/recipe");

        assertThat(fetcher.checkAllowed(uri)).isEqualTo(uri);
    }

    @Test
    @DisplayName("a redirect is checked like the original URL, so it can't bounce into the network")
    void checksRedirects() throws Exception {
        var from = new URI("https://93.184.215.14/a");

        assertThat(fetcher.redirectTarget(from, "/b")).isEqualTo(new URI("https://93.184.215.14/b"));
        assertThatThrownBy(() -> fetcher.redirectTarget(from, "http://169.254.169.254/latest"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }
}
