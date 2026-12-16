package dev.cloudeko.artifacts.archive.impl;

import java.io.IOException;
import java.io.InputStream;
import org.tukaani.xz.XZInputStream;

/**
 * Xz, read with XZ for Java.
 */
public record XzCompression() implements Compression {

  @Override
  public InputStream decompress(InputStream compressed) throws IOException {
    return new XZInputStream(compressed);
  }
}
