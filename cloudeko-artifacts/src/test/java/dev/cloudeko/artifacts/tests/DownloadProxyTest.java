package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.download.impl.DownloadProxy;
import io.vertx.core.net.ProxyOptions;
import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DownloadProxyTest {

  private static final URI HTTPS_URL = URI.create("https://github.com/acme/weather/releases/weather-1.4.0.jar");
  private static final URI HTTP_URL = URI.create("http://mirror.example.com/weather-1.4.0.jar");

  @Test
  void takesTheProxyOfTheSchemeOfTheUrl() {
    DownloadProxy proxy = new DownloadProxy(Map.of("HTTP_PROXY", "http://proxy.example.com:3128", "HTTPS_PROXY",
        "http://secure-proxy.example.com:8443"));

    assertThat(proxy.find(HTTP_URL)).get().extracting(ProxyOptions::getHost).isEqualTo("proxy.example.com");
    assertThat(proxy.find(HTTPS_URL)).get().extracting(ProxyOptions::getHost, ProxyOptions::getPort)
        .containsExactly("secure-proxy.example.com", 8443);
  }

  @Test
  void readsTheVariablesInLowerCase() {
    DownloadProxy proxy = new DownloadProxy(Map.of("https_proxy", "proxy.example.com:3128"));

    assertThat(proxy.find(HTTPS_URL)).get().extracting(ProxyOptions::getHost, ProxyOptions::getPort)
        .containsExactly("proxy.example.com", 3128);
  }

  @Test
  void logsInWithTheUserOfItsUrl() {
    DownloadProxy proxy = new DownloadProxy(Map.of("HTTPS_PROXY", "http://acme:s3cr3t@proxy.example.com:3128"));

    assertThat(proxy.find(HTTPS_URL)).get().extracting(ProxyOptions::getUsername, ProxyOptions::getPassword)
        .containsExactly("acme", "s3cr3t");
  }

  @Test
  void hasNoProxyWithoutTheVariables() {
    assertThat(new DownloadProxy(Map.of()).find(HTTPS_URL)).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "github.com", ".github.com", "example.com, github.com", "*" })
  void goesStraightToAHostOfNoProxy(String noProxy) {
    DownloadProxy proxy = new DownloadProxy(Map.of("HTTPS_PROXY", "http://proxy.example.com:3128", "NO_PROXY",
        noProxy));

    assertThat(proxy.find(HTTPS_URL)).isEmpty();
  }

  @Test
  void goesStraightToAHostBelowAHostOfNoProxy() {
    DownloadProxy proxy = new DownloadProxy(Map.of("HTTP_PROXY", "http://proxy.example.com:3128", "NO_PROXY",
        "example.com"));

    assertThat(proxy.find(HTTP_URL)).isEmpty();
  }

  @Test
  void goesThroughTheProxyForAHostThatOnlyEndsLikeAHostOfNoProxy() {
    DownloadProxy proxy = new DownloadProxy(Map.of("HTTPS_PROXY", "http://proxy.example.com:3128", "NO_PROXY",
        "hub.com"));

    assertThat(proxy.find(HTTPS_URL)).isPresent();
  }

  @Test
  void refusesAProxyThatIsNotHttpWithoutItsPassword() {
    assertThatThrownBy(() -> new DownloadProxy(Map.of("HTTPS_PROXY", "socks5://acme:s3cr3t@proxy.example.com:1080")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Variable 'HTTPS_PROXY' is not the URL of an HTTP proxy.");
  }
}
