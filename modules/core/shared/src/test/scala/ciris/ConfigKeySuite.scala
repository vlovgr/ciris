/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.kernel.laws.discipline.EqTests
import cats.syntax.all._
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigKeySuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  test("ConfigKey.description") {
    forall { (description: String) =>
      expect.eql(description, ConfigKey(description).description)
    }
  }

  test("ConfigKey.env") {
    forall { (name: String) =>
      val description = ConfigKey.env(name).description
      expect.eql(s"environment variable $name", description)
    }
  }

  test("ConfigKey.Env") {
    forall { (name: String) =>
      matches(ConfigKey.env(name)) { case ConfigKey.Env(`name`) =>
        success
      }
    }
  }

  pureTest("ConfigKey.Env.other") {
    expect.eql(None, ConfigKey.Env.unapply(ConfigKey.prop("A"))) and
      expect.eql(None, ConfigKey.Env.unapply(ConfigKey.named("environment variable", "A"))) and
      expect.eql(None, ConfigKey.Env.unapply(ConfigKey("environment variable A")))
  }

  checkAll("ConfigKey", EqTests[ConfigKey].eqv)

  test("ConfigKey.equals.key") {
    forall { (first: ConfigKey, second: ConfigKey) =>
      val expected = first.description == second.description
      val actual = first == second
      expect.eql(expected, actual)
    }
  }

  test("ConfigKey.equals.named") {
    forall { (name: String) =>
      val named = ConfigKey.prop(name)
      val key = ConfigKey(named.description)
      expect.all(
        named == key,
        key == named,
        named.hashCode === key.hashCode,
        named.toString === key.toString
      )
    }
  }

  test("ConfigKey.equals.non key") {
    forall { (key: ConfigKey) =>
      expect((key: Any) != key.description)
    }
  }

  test("ConfigKey.hashCode") {
    forall { (key: ConfigKey) =>
      expect.eql(key.description.hashCode, key.hashCode)
    }
  }

  pureTest("ConfigKey.named") {
    expect.eql(
      "hocon at path api.port",
      ConfigKey.named("hocon at path", "api.port").description
    ) and
      expect.eql(
        "file at /a with charset UTF-8",
        ConfigKey.named("file at", "/a", "with charset UTF-8").description
      ) and
      expect.eql("a", ConfigKey.named("", "a", "").description) and
      expect.eql(ConfigKey.named("prefix", "a", ""), ConfigKey.named("prefix", "a"))
  }

  test("ConfigKey.Named") {
    forall { (prefix: String, name: String, suffix: String) =>
      val key = ConfigKey.named(prefix, name, suffix)
      expect.eql(Option((prefix, name, suffix)), ConfigKey.Named.unapply(key))
    }
  }

  pureTest("ConfigKey.Named.other") {
    val variable = ConfigKey.Named.unapply(ConfigKey.env("A"))
    val property = ConfigKey.Named.unapply(ConfigKey.prop("a"))
    expect.eql(Option(("environment variable", "A", "")), variable) and
      expect.eql(Option(("system property", "a", "")), property) and
      expect.eql(None, ConfigKey.Named.unapply(ConfigKey("environment variable A")))
  }

  test("ConfigKey.prop") {
    forall { (name: String) =>
      val description = ConfigKey.prop(name).description
      expect.eql(s"system property $name", description)
    }
  }

  test("ConfigKey.Prop") {
    forall { (name: String) =>
      matches(ConfigKey.prop(name)) { case ConfigKey.Prop(`name`) =>
        success
      }
    }
  }

  pureTest("ConfigKey.Prop.other") {
    expect.eql(None, ConfigKey.Prop.unapply(ConfigKey.env("a"))) and
      expect.eql(None, ConfigKey.Prop.unapply(ConfigKey.named("system property", "a"))) and
      expect.eql(None, ConfigKey.Prop.unapply(ConfigKey("system property a")))
  }

  test("ConfigKey.show") {
    forall { (key: ConfigKey) =>
      expect.eql(key.toString, key.show)
    }
  }

  test("ConfigKey.toString") {
    forall { (key: ConfigKey) =>
      expect.eql(s"ConfigKey(${key.description})", key.toString)
    }
  }

  test("ConfigKey.unapply") {
    forall { (key: ConfigKey) =>
      key match {
        case ConfigKey(description) =>
          expect.eql(key.description, description)
      }
    }
  }
}
