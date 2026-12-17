/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.effect.IO
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import scala.scalajs.js
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirisRuntimePlatformSuite extends SimpleIOSuite with Checkers {
  test("env") {
    val processEnv: js.Dictionary[Any] =
      js.Dynamic.global.process.env.asInstanceOf[js.Dictionary[Any]]

    def getenv(name: String): Option[String] =
      processEnv.get(name).collect { case value: String => value }

    val envGen: Gen[String] =
      Gen.oneOf(
        Gen.oneOf(processEnv.keySet),
        arbitrary[String]
      )

    forall(envGen) { name =>
      val description = ConfigKey.env(name).description
      env(name)
        .to[IO]
        .use {
          case ConfigEntry.Loaded(ConfigError.Loaded, Some(ConfigKey(`description`)), value) =>
            IO(expect(getenv(name).contains(value)))

          case ConfigEntry.Failed(ConfigError.Missing(ConfigKey(`description`))) =>
            IO(expect(getenv(name).isEmpty))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }
}
