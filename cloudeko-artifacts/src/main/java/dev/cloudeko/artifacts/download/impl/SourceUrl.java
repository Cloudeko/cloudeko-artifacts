package dev.cloudeko.artifacts.download.impl;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * A URL of an {@code http} source: {@code http} or {@code https}, with a host, without a login, and ending with the
 * name of a file. The constructor fails with an {@link IllegalArgumentException} when the text is not one. A message
 * about a text that is not a URL, or that has a login, leaves the text out, as it may have a password in it.
 */
final class SourceUrl {

  private static final Set<String> SCHEMES = Set.of("http", "https");

  private final URI uri;
  private final String fileName;

  SourceUrl(String text) {
    try {
      uri = new URI(text);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("A URL of the source is not a URL: " + e.getReason() + " at index "
          + e.getIndex() + ".");
    }
    if (uri.getRawUserInfo() != null) {
      throw new IllegalArgumentException("A URL of the source has a login in it, which belongs in 'login'.");
    }
    if (uri.getScheme() == null || !SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT)) || uri
        .getHost() == null) {
      throw new IllegalArgumentException("URL '" + text + "' is not an http or https URL with a host.");
    }
    String path = uri.getPath() == null ? "" : uri.getPath();
    fileName = path.substring(path.lastIndexOf('/') + 1);
    String problem = "URL '" + text + "' does not end with the name of a file.";
    Path name;
    try {
      name = Path.of(fileName);
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException(problem, e);
    }
    if (fileName.isEmpty() || fileName.equals(".") || fileName.equals("..") || fileName.contains("\\") || !name
        .equals(name.getFileName())) {
      throw new IllegalArgumentException(problem);
    }
  }

  /**
   * @return the URL
   */
  URI uri() {
    return uri;
  }

  /**
   * @return the name of the file at the end of its path, decoded
   */
  String fileName() {
    return fileName;
  }

  @Override
  public String toString() {
    return uri.toString();
  }
}
