package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.cloudeko.artifacts.archive.internal.Archive;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

abstract class ArchiveTest {

  static final int FILE_MODE = 0100644;
  static final int EXECUTABLE_MODE = 0100755;

  @TempDir
  Path path;

  Path folder;

  record Entry(String name, String content, int mode, String target) {

    static Entry folder(String name) {
      return new Entry(name, null, 0, null);
    }

    static Entry file(String name, String content, int mode) {
      return new Entry(name, content, mode, null);
    }

    static Entry symbolicLink(String name, String target) {
      return new Entry(name, null, 0, target);
    }

    boolean isFolder() {
      return content == null && target == null;
    }

    boolean isSymbolicLink() {
      return target != null;
    }
  }

  @BeforeEach
  void createFolder() throws IOException {
    folder = Files.createDirectory(path.resolve("unpacked"));
  }

  abstract String getFileName();

  abstract void write(Path file, List<Entry> entries) throws IOException;

  @Test
  void unpacksItsFilesAndFolders() throws IOException {
    Archive archive = createArchive(List.of(Entry.folder("jdk-25/"), Entry.file("jdk-25/bin/java", "java", EXECUTABLE_MODE),
        Entry.file("jdk-25/release", "JAVA_VERSION=\"25\"", FILE_MODE)));

    archive.unpack(folder);

    assertThat(folder.resolve("jdk-25/bin/java")).hasContent("java");
    assertThat(folder.resolve("jdk-25/release")).hasContent("JAVA_VERSION=\"25\"");
  }

  @Test
  void unpacksAnArchiveOfItsCurrentFolder() throws IOException {
    Archive archive = createArchive(List.of(Entry.folder("./"), Entry.file("./bin/java", "java", EXECUTABLE_MODE)));

    archive.unpack(folder);

    assertThat(folder.resolve("bin/java")).hasContent("java");
  }

  @Test
  void keepsTheExecutableBit() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Archive archive = createArchive(List.of(Entry.file("node/bin/node", "node", EXECUTABLE_MODE),
        Entry.file("node/README.md", "Node.js", FILE_MODE)));

    archive.unpack(folder);

    assertThat(Files.isExecutable(folder.resolve("node/bin/node"))).isTrue();
    assertThat(Files.isExecutable(folder.resolve("node/README.md"))).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "../evil", "/evil", "node/../../evil" })
  void refusesAnEntryOutside(String name) throws IOException {
    Archive archive = createArchive(List.of(Entry.file(name, "evil", FILE_MODE)));

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry '" + name + "' of archive '" + path.resolve(getFileName()) + "' leaves its folder.");
    assertThat(path.resolve("evil")).doesNotExist();
  }

  @Test
  @EnabledOnOs({ OS.LINUX, OS.MAC })
  void createsASymbolicLinkInItsFolder() throws IOException {
    Archive archive = createArchive(List.of(Entry.symbolicLink("node/bin/npm", "../lib/npm/npm-cli.js"),
        Entry.file("node/lib/npm/npm-cli.js", "npm", EXECUTABLE_MODE)));

    archive.unpack(folder);

    assertThat(Files.readSymbolicLink(folder.resolve("node/bin/npm"))).isEqualTo(Path.of("../lib/npm/npm-cli.js"));
    assertThat(folder.resolve("node/bin/npm")).hasContent("npm");
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "../../../evil", "/etc/passwd" })
  void refusesASymbolicLinkOutside(String target) throws IOException {
    Archive archive = createArchive(List.of(Entry.symbolicLink("node/bin/npm", target)));

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry 'node/bin/npm' of archive '" + path.resolve(getFileName()) + "' links to '" + target
            + "', which leaves its folder.");
    assertThat(folder.resolve("node/bin/npm")).doesNotExist();
  }

  @Test
  void refusesASymbolicLinkThatGoesUpAfterAName() throws IOException {
    Archive archive = createArchive(List.of(Entry.symbolicLink("node/bin/npm", "../lib/../npm-cli.js")));

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry 'node/bin/npm' of archive '" + path.resolve(getFileName())
            + "' links to '../lib/../npm-cli.js', which has '..' after a name.");
  }

  @Test
  @EnabledOnOs({ OS.LINUX, OS.MAC })
  void refusesAnEntryBelowASymbolicLink() throws IOException {
    Archive archive = createArchive(List.of(Entry.symbolicLink("node/lib", "."),
        Entry.file("node/lib/evil", "evil", FILE_MODE)));

    assertThatThrownBy(() -> archive.unpack(folder)).isInstanceOf(IOException.class)
        .hasMessage("Entry 'node/lib/evil' of archive '" + path.resolve(getFileName())
            + "' is below the symbolic link 'node/lib'.");
    assertThat(folder.resolve("node/evil")).doesNotExist();
  }

  private Archive createArchive(List<Entry> entries) throws IOException {
    Path file = path.resolve(getFileName());
    write(file, entries);
    return Archive.create(file).orElseThrow();
  }
}
