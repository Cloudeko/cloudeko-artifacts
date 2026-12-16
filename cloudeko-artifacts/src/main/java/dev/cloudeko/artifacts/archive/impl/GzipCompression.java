package dev.cloudeko.artifacts.archive.impl;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * Gzip, read with the JDK.
 */
public record GzipCompression() implements Compression {

  @Override
  public InputStream decompress(InputStream compressed) throws IOException {
    return new GZIPInputStream(compressed);
  }
}
