package dev.cloudeko.artifacts.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.cloudeko.artifacts.file.LocalPath;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalPathTest {

  @TempDir
  Path folder;

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', textBlock = """
      bin/java           | bin/java
      ./bin/java         | bin/java
      jdk-25/            | jdk-25
      bin/../lib/app.jar | lib/app.jar
      ..app.jar          | ..app.jar
      """)
  void resolvesBelowItsFolder(String path, String file) {
    assertThat(new LocalPath(path).toPath(folder)).isEqualTo(folder.resolve(file));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { ".", "./", "bin/.." })
  void resolvesADotToItsFolder(String path) {
    assertThat(new LocalPath(path).toPath(folder)).isEqualTo(folder);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "..", "../weather.jar", "bin/../../weather.jar", "./.." })
  void refusesAPathThatLeavesItsFolder(String path) {
    assertThatThrownBy(() -> new LocalPath(path)).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Path '" + path + "' leaves its folder.");
  }

  @Test
  void refusesAnAbsolutePath() {
    String path = folder.resolve("weather.jar").toString();

    assertThatThrownBy(() -> new LocalPath(path)).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Path '" + path + "' starts at a root, but it must be below its folder.");
  }

  @Test
  void refusesAPathFromTheRootOfTheDrive() {
    assertThatThrownBy(() -> new LocalPath("/etc/passwd")).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Path '/etc/passwd' starts at a root, but it must be below its folder.");
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "C:weather.jar", "\\weather.jar" })
  @EnabledOnOs(OS.WINDOWS)
  void refusesARootOfWindows(String path) {
    assertThatThrownBy(() -> new LocalPath(path)).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Path '" + path + "' starts at a root, but it must be below its folder.");
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void refusesWhatIsNotAPathOnWindows() {
    assertThatThrownBy(() -> new LocalPath("weather:jar")).isInstanceOf(IllegalArgumentException.class)
        .hasMessageStartingWith("Path 'weather:jar' is not a path on this platform: ");
  }

  @Test
  void refusesAnEmptyPath() {
    assertThatThrownBy(() -> new LocalPath("")).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Path '' is empty.");
  }

  @Test
  void refusesNull() {
    assertThatThrownBy(() -> new LocalPath(null)).isInstanceOf(NullPointerException.class).hasMessage("text");
  }

  @Test
  void keepsItsText() {
    assertThat(new LocalPath("./bin/java")).hasToString("./bin/java").isEqualTo(new LocalPath("./bin/java"));
  }
}
