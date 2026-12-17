/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import java.io.IOException
import java.nio.charset.{Charset, StandardCharsets}
import java.nio.file.{Files, NoSuchFileException, Path}

private[ciris] trait CirisRuntimePlatform {

  /**
    * Returns a new [[ConfigValue]] for the specified environment variable.
    */
  final def env(name: String): ConfigValue[Effect, String] = {
    val key = ConfigKey.env(name)
    ConfigValue.source(key, "String") {
      ConfigValue.suspend {
        val value = System.getenv(name)

        if (value != null) {
          ConfigValue.loaded(key, value)
        } else {
          ConfigValue.missing(key)
        }
      }
    }
  }

  /**
    * Returns a new [[ConfigValue]] for the file at the
    * specified path.
    *
    * The file contents are read synchronously using
    * the `UTF-8` charset.
    *
    * If the file does not exist, the value is missing.
    * If the file cannot be read, for example when the
    * path is a directory, loading fails with an error.
    */
  final def file(path: Path): ConfigValue[Effect, String] =
    file(path, StandardCharsets.UTF_8)

  /**
    * Returns a new [[ConfigValue]] for the file at the
    * specified path.
    *
    * The file contents are read synchronously using
    * the specified charset.
    *
    * If the file does not exist, the value is missing.
    * If the file cannot be read, for example when the
    * path is a directory, loading fails with an error.
    */
  final def file(path: Path, charset: Charset): ConfigValue[Effect, String] = {
    val key = ConfigKey.file(path, charset)
    ConfigValue.source(key, "String") {
      ConfigValue.blocking {
        try {
          val bytes = Files.readAllBytes(path)
          val value = new String(bytes, charset)
          ConfigValue.loaded(key, value)
        } catch {
          case _: NoSuchFileException =>
            ConfigValue.missing(key)
          case e: IOException =>
            val details = Option(e.getMessage).fold("")(message => s": $message")
            ConfigValue.failed(ConfigError(s"Unable to read ${key.description}$details"))
        }
      }
    }
  }
}
