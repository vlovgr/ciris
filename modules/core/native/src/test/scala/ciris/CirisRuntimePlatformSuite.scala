/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.effect.IO
import cats.syntax.all._
import java.nio.charset.{Charset, StandardCharsets}
import java.nio.file.{Files, Path}
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirisRuntimePlatformSuite extends SimpleIOSuite with Checkers with Generators {
  def existingFile(charset: Charset, content: String): Path = {
    val path = Files.createTempFile("test-", ".tmp")
    path.toFile.deleteOnExit()
    Files.write(path, content.getBytes(charset))
    path
  }

  def nonExistingFile: Path = {
    val path = Files.createTempFile("test-", ".tmp")
    Files.deleteIfExists(path)
    path
  }

  test("env") {
    val envGen: Gen[String] =
      Gen.oneOf(
        Gen.oneOf(sys.env.keys.toList),
        arbitrary[String]
      )

    forall(envGen) { name =>
      val description = ConfigKey.env(name).description
      env(name)
        .to[IO]
        .use {
          case ConfigEntry.Loaded(ConfigError.Loaded, Some(ConfigKey(`description`)), value) =>
            IO(expect(System.getenv(name) == value))

          case ConfigEntry.Failed(ConfigError.Missing(ConfigKey(`description`))) =>
            IO(expect(System.getenv(name) == null))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }

  test("file.path") {
    val pathContentGen: Gen[(Path, String)] =
      for {
        content <- Gen.alphaNumStr.retryUntil(_.nonEmpty)
        path <- Gen.oneOf(
          Gen.const(existingFile(StandardCharsets.UTF_8, content)),
          Gen.const(nonExistingFile)
        )
      } yield (path, content)

    forall(pathContentGen) { case (path, content) =>
      val description = ConfigKey.file(path, StandardCharsets.UTF_8).description

      file(path)
        .to[IO]
        .use {
          case ConfigEntry.Loaded(ConfigError.Loaded, Some(ConfigKey(`description`)), value) =>
            IO.pure(expect.eql(content, value))

          case ConfigEntry.Failed(ConfigError.Missing(ConfigKey(`description`))) =>
            IO(expect(!path.toFile.exists()))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }

  pureTest("file.path.node") {
    val path = nonExistingFile
    val expected = ConfigNode.Key(ConfigKey.file(path, StandardCharsets.UTF_8), Some("String"))
    expect.same(expected, file(path).node)
  }

  pureTest("file.path.markdown") {
    val path = nonExistingFile
    val markdown = file(path).fields.renderMarkdown
    expect(clue(markdown).contains(s"| File at `$path` with charset UTF-8 |"))
  }

  test("file.path.directory") {
    IO {
      val path = Files.createTempDirectory("test-")
      path.toFile.deleteOnExit()
      path
    }.flatMap { path =>
      val expected = s"Unable to read file at $path with charset UTF-8"

      val messages =
        file(path).attempt[IO].map { result =>
          matches(result) { case Left(error) =>
            matches(error.messages.toList) { case List(message) =>
              expect(clue(message).startsWith(expected))
            }
          }
        }

      val default =
        file(path).default("default").attempt[IO].map(result => expect(result.isLeft))

      (messages, default).mapN(_ and _)
    }
  }

  test("file.path.charset") {
    val pathContentCharsetGen: Gen[(Path, String, Charset)] =
      for {
        charset <- charsetGen
        content <- Gen.alphaNumStr.retryUntil(_.nonEmpty)
        path <- Gen.oneOf(
          Gen.const(existingFile(charset, content)),
          Gen.const(nonExistingFile)
        )
      } yield (path, content, charset)

    forall(pathContentCharsetGen) { case (path, content, charset) =>
      val description = ConfigKey.file(path, charset).description
      file(path, charset)
        .to[IO]
        .use {
          case ConfigEntry.Loaded(ConfigError.Loaded, Some(ConfigKey(`description`)), value) =>
            IO.pure(expect.eql(content, value))

          case ConfigEntry.Failed(ConfigError.Missing(ConfigKey(`description`))) =>
            IO(expect(!path.toFile.exists()))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }

  pureTest("file.path.charset.node") {
    val path = nonExistingFile
    val charset = StandardCharsets.UTF_16
    val expected = ConfigNode.Key(ConfigKey.file(path, charset), Some("String"))
    expect.same(expected, file(path, charset).node)
  }
}
