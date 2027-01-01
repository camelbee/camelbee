package org.camelbee.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class DataSizeTest {

  @ParameterizedTest
  @CsvSource({"50MB,52428800", "50mb,52428800", "' 2 KB ',2048", "1GB,1073741824", "7B,7", "1000,1000", "0,0"})
  void readsSize(String size, long bytes) {
    assertThat(DataSize.parse("some.key", size)).isEqualTo(bytes);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "abc", "-1", "5TB", "1.5MB", "MB"})
  void refusesAnythingElseAndNamesTheSetting(String size) {
    assertThatThrownBy(() -> DataSize.parse("some.key", size))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("some.key")
        .hasMessageContaining("50MB");
  }

  @Test
  void refusesMoreThanFits() {
    assertThatThrownBy(() -> DataSize.parse("some.key", "8589934592GB"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("some.key is too large");
  }

  @Test
  void unitsAreMultiplesOf1024() {
    assertThat(DataSize.parse("k", "1024KB")).isEqualTo(DataSize.parse("k", "1MB"));
  }
}
