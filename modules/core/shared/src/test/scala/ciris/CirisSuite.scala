/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.effect.IO
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirisSuite extends SimpleIOSuite with Checkers with Generators {
  test("default") {
    forall { (value: String) =>
      default(value)
        .to[IO]
        .use {
          case ConfigEntry.Default(ConfigError.Empty, default) =>
            IO.pure(expect.eql(value, default))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }

  test("prop") {
    val propGen: Gen[String] =
      Gen.oneOf(
        Gen.oneOf(sys.props.keys.toList),
        arbitrary[String]
      )

    forall(propGen) { name =>
      val description = ConfigKey.prop(name).description
      prop(name)
        .to[IO]
        .use {
          case ConfigEntry.Loaded(ConfigError.Loaded, Some(ConfigKey(`description`)), value) =>
            IO(expect(sys.props.get(name).contains(value)))

          case ConfigEntry.Failed(ConfigError.Missing(ConfigKey(`description`))) =>
            IO(expect(name.isEmpty || !sys.props.contains(name)))

          case entry =>
            IO.pure(failure(s"unexpected entry $entry"))
        }
    }
  }
}
