package dev.cloudeko.artifacts.download.impl;

import io.vertx.core.net.ProxyOptions;
import io.vertx.core.net.ProxyType;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The proxy of each download, read once from the environment of the service when it starts:
 * <ul>
 * <li>{@code HTTP_PROXY}: the proxy of a URL with {@code http}</li>
 * <li>{@code HTTPS_PROXY}: the proxy of a URL with {@code https}, which the proxy tunnels with {@code CONNECT}</li>
 * <li>{@code NO_PROXY}: host names separated by commas, without a port. Each matches the host and every host below
 * it, a leading {@code .} changes nothing, and {@code *} matches every host</li>
 * </ul>
 * Each variable is read in upper case, then in lower case when the upper case one is missing or blank. A proxy is an
 * {@code http} URL, or a host with a port and no scheme, with port 80 when it has none. A user and password in the URL
 * log in to the proxy. A host is compared without regard to case.
 * <p>
 * The constructor fails with an {@link IllegalArgumentException} naming the variable when a proxy is not a URL, or is
 * not the URL of an HTTP proxy. The message never has the value, which can hold a password.
 */
public final class DownloadProxy {

  private final ProxyOptions httpProxy;
  private final ProxyOptions httpsProxy;
  private final List<String> noProxyHosts;

  public DownloadProxy(Map<String, String> environment) {
    httpProxy = readProxy(environment, "HTTP_PROXY");
    httpsProxy = readProxy(environment, "HTTPS_PROXY");
    noProxyHosts = Arrays.stream(Objects.requireNonNullElse(readVariable(environment, "NO_PROXY"), "").split(","))
        .map(host -> host.trim().toLowerCase(Locale.ROOT))
        .map(host -> host.startsWith(".") ? host.substring(1) : host)
        .filter(host -> !host.isEmpty())
        .toList();
  }

  /**
   * Finds the proxy of a request of a download. A redirect asks again for the URL it goes to.
   *
   * @param url the URL of the request
   * @return the proxy, or empty when {@code NO_PROXY} matches the host or no proxy is set for the scheme
   */
  public Optional<ProxyOptions> find(URI url) {
    String host = url.getHost().toLowerCase(Locale.ROOT);
    if (noProxyHosts.stream().anyMatch(noProxyHost -> noProxyHost.equals("*") || host.equals(noProxyHost) || host
        .endsWith("." + noProxyHost))) {
      return Optional.empty();
    }
    return Optional.ofNullable("https".equalsIgnoreCase(url.getScheme()) ? httpsProxy : httpProxy);
  }

  private ProxyOptions readProxy(Map<String, String> environment, String name) {
    String text = readVariable(environment, name);
    if (text == null) {
      return null;
    }
    URI url;
    try {
      url = URI.create(text.contains("://") ? text : "http://" + text);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Variable '" + name + "' is not the URL of a proxy.");
    }
    if (url.getHost() == null || !"http".equalsIgnoreCase(url.getScheme())) {
      throw new IllegalArgumentException("Variable '" + name + "' is not the URL of an HTTP proxy.");
    }
    ProxyOptions proxy = new ProxyOptions().setType(ProxyType.HTTP).setHost(url.getHost())
        .setPort(url.getPort() == -1 ? 80 : url.getPort());
    if (url.getRawUserInfo() != null) {
      String[] login = url.getUserInfo().split(":", 2);
      proxy.setUsername(login[0]).setPassword(login.length == 2 ? login[1] : "");
    }
    return proxy;
  }

  private String readVariable(Map<String, String> environment, String name) {
    String value = environment.get(name);
    if (value == null || value.isBlank()) {
      value = environment.get(name.toLowerCase(Locale.ROOT));
    }
    return value == null || value.isBlank() ? null : value.trim();
  }
}
