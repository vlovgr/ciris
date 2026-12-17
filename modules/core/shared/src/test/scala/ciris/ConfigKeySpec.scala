/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.kernel.laws.discipline.EqTests
import cats.syntax.all._
import org.scalacheck.Prop.forAll

final class ConfigKeySpec extends DisciplineSuite with Generators {
  property("ConfigKey.description") {
    forAll { (description: String) =>
      ConfigKey(description).description === description
    }
  }

  property("ConfigKey.env") {
    forAll { (name: String) =>
      val description = ConfigKey.env(name).description
      description === s"environment variable $name"
    }
  }

  property("ConfigKey.Env") {
    forAll { (name: String) =>
      ConfigKey.env(name) match {
        case ConfigKey.Env(`name`) => true
        case _                     => false
      }
    }
  }

  test("ConfigKey.Env.other") {
    assertEquals(ConfigKey.Env.unapply(ConfigKey.prop("A")), None)
    assertEquals(ConfigKey.Env.unapply(ConfigKey.named("environment variable", "A")), None)
    assertEquals(ConfigKey.Env.unapply(ConfigKey("environment variable A")), None)
  }

  checkAll("ConfigKey", EqTests[ConfigKey].eqv)

  property("ConfigKey.equals.key") {
    forAll { (first: ConfigKey, second: ConfigKey) =>
      val expected = first.description == second.description
      val actual = first == second
      expected === actual
    }
  }

  property("ConfigKey.equals.named") {
    forAll { (name: String) =>
      val named = ConfigKey.prop(name)
      val key = ConfigKey(named.description)
      named == key && key == named && named.hashCode === key.hashCode &&
      named.toString === key.toString
    }
  }

  property("ConfigKey.equals.non key") {
    forAll { (key: ConfigKey) =>
      (key: Any) != key.description
    }
  }

  property("ConfigKey.hashCode") {
    forAll { (key: ConfigKey) =>
      key.hashCode === key.description.hashCode
    }
  }

  test("ConfigKey.named") {
    assertEquals(ConfigKey.named("hocon at path", "api.port").description, "hocon at path api.port")
    assertEquals(
      ConfigKey.named("file at", "/a", "with charset UTF-8").description,
      "file at /a with charset UTF-8"
    )
    assertEquals(ConfigKey.named("", "a", "").description, "a")
    assertEquals(ConfigKey.named("prefix", "a"), ConfigKey.named("prefix", "a", ""))
  }

  property("ConfigKey.prop") {
    forAll { (name: String) =>
      val description = ConfigKey.prop(name).description
      description === s"system property $name"
    }
  }

  property("ConfigKey.Prop") {
    forAll { (name: String) =>
      ConfigKey.prop(name) match {
        case ConfigKey.Prop(`name`) => true
        case _                      => false
      }
    }
  }

  test("ConfigKey.Prop.other") {
    assertEquals(ConfigKey.Prop.unapply(ConfigKey.env("a")), None)
    assertEquals(ConfigKey.Prop.unapply(ConfigKey.named("system property", "a")), None)
    assertEquals(ConfigKey.Prop.unapply(ConfigKey("system property a")), None)
  }

  property("ConfigKey.show") {
    forAll { (key: ConfigKey) =>
      key.show === key.toString
    }
  }

  property("ConfigKey.toString") {
    forAll { (key: ConfigKey) =>
      key.toString === s"ConfigKey(${key.description})"
    }
  }

  property("ConfigKey.unapply") {
    forAll { (key: ConfigKey) =>
      key match {
        case ConfigKey(description) =>
          description === key.description
      }
    }
  }
}
