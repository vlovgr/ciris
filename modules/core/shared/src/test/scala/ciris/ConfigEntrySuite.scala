/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.kernel.laws.discipline.EqTests
import cats.laws.discipline.TraverseTests
import cats.syntax.all._
import org.scalacheck.Arbitrary.arbitrary
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigEntrySuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  test("ConfigEntry.default.hashCode") {
    val gen =
      for {
        e <- arbitrary[ConfigError]
        e2 <- arbitrary[ConfigError].retryUntil(_ =!= e)
        default <- arbitrary[String]
        default2 <- arbitrary[String].retryUntil(_ =!= default)
      } yield (e, e2, default, default2)

    forall(gen) { case (e, e2, default, default2) =>
      val entry1 = ConfigEntry.Default(e, default)
      val entry2 = ConfigEntry.Default(e, default2)
      val entry3 = ConfigEntry.Default(e2, default)
      val entry4 = ConfigEntry.Default(e, default)

      expect.all(
        entry1.hashCode =!= entry2.hashCode,
        entry2.hashCode =!= entry3.hashCode,
        entry1.hashCode =!= entry3.hashCode,
        entry1.hashCode === entry4.hashCode
      )
    }
  }

  test("ConfigEntry.default.equals.default") {
    val gen =
      for {
        e <- arbitrary[ConfigError]
        e2 <- arbitrary[ConfigError].retryUntil(_ =!= e)
        default <- arbitrary[String]
        default2 <- arbitrary[String].retryUntil(_ =!= default)
      } yield (e, e2, default, default2)

    forall(gen) { case (e, e2, default, default2) =>
      val entry1 = ConfigEntry.Default(e, default)
      val entry2 = ConfigEntry.Default(e, default2)
      val entry3 = ConfigEntry.Default(e2, default)
      val entry4 = ConfigEntry.Default(e, default)

      expect.all(
        entry1 != entry2,
        entry2 != entry3,
        entry1 != entry3,
        entry1 == entry4
      )
    }
  }

  test("ConfigEntry.default.equals.non default") {
    forall { (e: ConfigError, default: String) =>
      val entry = ConfigEntry.Default(e, default)
      expect.all((entry: Any) != e, (entry: Any) != default)
    }
  }

  checkAll("ConfigEntry", EqTests[ConfigEntry[String]].eqv)

  test("ConfigEntry.mapError.default") {
    forall { (error: ConfigError, value: String) =>
      val entry = ConfigEntry.Default(error, value)
      expect.eql(error.redacted, entry.mapError(_.redacted).error)
    }
  }

  test("ConfigEntry.mapError.failed") {
    forall { (error: ConfigError) =>
      val entry = ConfigEntry.Failed(error)
      expect.eql(error.redacted, entry.mapError(_.redacted).error)
    }
  }

  test("ConfigEntry.mapError.loaded") {
    forall { (error: ConfigError, key: Option[ConfigKey], value: String) =>
      val entry = ConfigEntry.Loaded(error, key, value)
      expect.eql(error.redacted, entry.mapError(_.redacted).error)
    }
  }

  test("ConfigEntry.show") {
    forall { (entry: ConfigEntry[String]) =>
      expect.eql(entry.toString, entry.show)
    }
  }

  checkAll(
    "ConfigEntry",
    TraverseTests[ConfigEntry].traverse[Int, Int, Int, Int, Option, Option]
  )
}
