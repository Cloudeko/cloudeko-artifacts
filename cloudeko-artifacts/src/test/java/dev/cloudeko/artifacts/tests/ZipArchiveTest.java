package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.Test;

class ZipArchiveTest extends ArchiveTest {

  @Override
  String getFileName() {
    return "node-v22.12.0-win-x64.zip";
  }

  @Override
  void write(Path file, List<Entry> entries) throws IOException {
    try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(file)) {
      for (Entry entry : entries) {
        ZipArchiveEntry zipEntry = new ZipArchiveEntry(entry.name());
        if (entry.isFolder()) {
          zip.putArchiveEntry(zipEntry);
        } else if (entry.isSymbolicLink()) {
          zipEntry.setUnixMode(UnixStat.LINK_FLAG | 0777);
          zip.putArchiveEntry(zipEntry);
          zip.write(entry.target().getBytes(StandardCharsets.UTF_8));
        } else {
          zipEntry.setUnixMode(entry.mode());
          zip.putArchiveEntry(zipEntry);
          zip.write(entry.content().getBytes(StandardCharsets.UTF_8));
        }
        zip.closeArchiveEntry();
      }
    }
  }

  @Test
  void takesAJarForAFileThatIsNoArchive() {
    assertThat(Archive.create(Path.of("weather-1.4.0.jar"))).isEmpty();
  }
}
