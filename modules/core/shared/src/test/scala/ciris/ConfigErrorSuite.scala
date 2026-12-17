/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.data.Chain
import cats.kernel.laws.discipline.EqTests
import cats.syntax.all._
import ciris.internal.uncapitalize
import org.scalacheck.Arbitrary.arbitrary
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigErrorSuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  test("ConfigError.and.messages") {
    forall { (errors: Chain[ConfigError]) =>
      val messages = ConfigError.And(errors).messages
      expect.all(
        messages.size == errors.foldMap(_.messages.size),
        errors.forall(_.messages.forall { m => messages.exists(_.contains(m)) })
      )
    }
  }

  test("ConfigError.and.redacted") {
    forall { (errors: Chain[ConfigError]) =>
      val messages = ConfigError.And(errors).redacted.messages
      expect.all(
        messages.size == errors.foldMap(_.messages.size),
        errors.map(_.redacted).forall(_.messages.forall { m => messages.exists(_.contains(m)) })
      )
    }
  }

  test("ConfigError.and.toString") {
    forall { (errors: Chain[ConfigError]) =>
      val error = ConfigError.And(errors)
      expect.eql(s"And(${errors.toList.mkString(", ")})", error.toString)
    }
  }

  test("ConfigError.apply.messages") {
    forall { (message: String) =>
      expect.eql(Chain.one(message), ConfigError(message).messages)
    }
  }

  test("ConfigError.apply.redacted") {
    forall { (message: String) =>
      expect.eql(Chain.one(message), ConfigError(message).redacted.messages)
    }
  }

  test("ConfigError.apply.hashCode") {
    val gen =
      for {
        message <- arbitrary[String]
        message2 <- arbitrary[String].retryUntil(_ =!= message)
      } yield (message, message2)

    forall(gen) { case (message, message2) =>
      val error = ConfigError(message)
      val error2 = ConfigError(message2)
      val error3 = ConfigError(message)

      expect.all(
        error.hashCode =!= error2.hashCode,
        error2.hashCode =!= error3.hashCode,
        error.hashCode === error3.hashCode
      )
    }
  }

  test("ConfigError.apply.equals") {
    val gen =
      for {
        message <- arbitrary[String]
        message2 <- arbitrary[String].retryUntil(_ =!= message)
      } yield (message, message2)

    forall(gen) { case (message, message2) =>
      val error = ConfigError(message)
      val error2 = ConfigError(message2)
      val error3 = ConfigError(message)

      expect.all(
        error != error2,
        error2 != error3,
        error == error3
      )
    }
  }

  test("ConfigError.apply.toString") {
    forall { (message: String) =>
      val error = ConfigError(message)
      expect.eql(s"ConfigError($message)", error.toString)
    }
  }

  test("ConfigError.decode.key") {
    forall { (typeName: String, key: ConfigKey, value: String) =>
      val error = ConfigError.decode(typeName, Some(key), value)
      expect.eql(
        Chain.one(
          s"${key.description.capitalize} with value $value cannot be converted to $typeName"
        ),
        error.messages
      )
    }
  }

  test("ConfigError.decode.key redacted") {
    forall { (typeName: String, key: ConfigKey, value: String) =>
      val error = ConfigError.decode(typeName, Some(key), value)
      expect.eql(
        Chain.one(s"${key.description.capitalize} cannot be converted to $typeName"),
        error.redacted.messages
      )
    }
  }

  test("ConfigError.decode.no key") {
    forall { (typeName: String, value: String) =>
      val error = ConfigError.decode(typeName, None, value)
      expect.eql(Chain.one(s"Unable to convert value $value to $typeName"), error.messages)
    }
  }

  test("ConfigError.decode.no key redacted") {
    forall { (typeName: String, value: String) =>
      val error = ConfigError.decode(typeName, None, value)
      expect.eql(Chain.one(s"Unable to convert value to $typeName"), error.redacted.messages)
    }
  }

  pureTest("ConfigError.empty.messages") {
    expect(ConfigError.Empty.messages.isEmpty)
  }

  pureTest("ConfigError.empty.redacted") {
    expect.eql(ConfigError.Empty, ConfigError.Empty.redacted)
  }

  pureTest("ConfigError.empty.toString") {
    expect.eql("Empty", ConfigError.Empty.toString)
  }

  checkAll("ConfigError", EqTests[ConfigError].eqv)

  pureTest("ConfigError.loaded.messages") {
    expect(ConfigError.Loaded.messages.isEmpty)
  }

  pureTest("ConfigError.loaded.redacted") {
    expect.eql(ConfigError.Loaded, ConfigError.Loaded.redacted)
  }

  pureTest("ConfigError.loaded.toString") {
    expect.eql("Loaded", ConfigError.Loaded.toString)
  }

  test("ConfigError.missing.messages") {
    forall { (key: ConfigKey) =>
      val error = ConfigError.Missing(key)
      expect.eql(Chain.one(s"Missing ${uncapitalize(key.description)}"), error.messages)
    }
  }

  test("ConfigError.missing.redacted") {
    forall { (key: ConfigKey) =>
      val error = ConfigError.Missing(key)
      expect.eql(error, error.redacted)
    }
  }

  test("ConfigError.missing.toString") {
    forall { (key: ConfigKey) =>
      val error = ConfigError.Missing(key)
      expect.eql(s"Missing($key)", error.toString)
    }
  }

  test("ConfigError.normalize") {
    forall { (errors: Chain[ConfigError]) =>
      val actual =
        ConfigError.normalize(errors, ConfigError.And(_))

      val expected =
        if (errors.isEmpty)
          ConfigError.And(errors)
        else if (errors.forall(_ === ConfigError.Loaded))
          ConfigError.Loaded
        else if (errors.contains(ConfigError.Loaded))
          ConfigError.And(errors.filterNot(_ === ConfigError.Loaded).prepend(ConfigError.Loaded))
        else
          ConfigError.And(errors)

      expect.eql(expected, actual)
    }
  }

  test("ConfigError.or.messages") {
    forall { (errors: Chain[ConfigError]) =>
      val messages = ConfigError.Or(errors).messages
      expect.eql(1L, messages.size)
    }
  }

  test("ConfigError.or.redacted") {
    forall { (errors: Chain[ConfigError]) =>
      val messages = ConfigError.Or(errors).redacted.messages
      matches(messages.toList) { case List(redacted) =>
        val message = redacted.toLowerCase
        expect(
          errors
            .map(_.redacted)
            .forall(_.messages.forall { m => message.contains(m.toLowerCase) })
        )
      }
    }
  }

  test("ConfigError.or.toString") {
    forall { (errors: Chain[ConfigError]) =>
      val error = ConfigError.Or(errors)
      expect.eql(s"Or(${errors.toList.mkString(", ")})", error.toString)
    }
  }

  test("ConfigError.sensitive.messages") {
    forall { (message: String, redactedMessage: String) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      expect.eql(Chain.one(message), error.messages)
    }
  }

  test("ConfigError.sensitive.redacted") {
    forall { (message: String, redactedMessage: String) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      expect.eql(Chain.one(redactedMessage), error.redacted.messages)
    }
  }

  test("ConfigError.sensitive.hashCode") {
    val gen =
      for {
        message <- arbitrary[String]
        redactedMessage <- arbitrary[String].retryUntil(_ =!= message)
      } yield (message, redactedMessage)

    forall(gen) { case (message, redactedMessage) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      val error2 = ConfigError.sensitive(message, message)
      val error3 = ConfigError.sensitive(redactedMessage, redactedMessage)

      expect.all(
        error.hashCode =!= error2.hashCode,
        error2.hashCode =!= error3.hashCode,
        error.hashCode =!= error3.hashCode
      )
    }
  }

  test("ConfigError.sensitive.equals.sensitive") {
    val gen =
      for {
        message <- arbitrary[String]
        redactedMessage <- arbitrary[String].retryUntil(_ =!= message)
      } yield (message, redactedMessage)

    forall(gen) { case (message, redactedMessage) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      val error2 = ConfigError.sensitive(message, message)
      val error3 = ConfigError.sensitive(redactedMessage, redactedMessage)
      val error4 = ConfigError.sensitive(message, redactedMessage)

      expect.all(
        error != error2,
        error2 != error3,
        error != error3,
        error == error4
      )
    }
  }

  test("ConfigError.sensitive.equals.non sensitive") {
    forall { (message: String, redactedMessage: String) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      expect.all((error: Any) != message, (error: Any) != redactedMessage)
    }
  }

  test("ConfigError.sensitive.toString") {
    forall { (message: String, redactedMessage: String) =>
      val error = ConfigError.sensitive(message, redactedMessage)
      expect.eql(s"Sensitive($message, $redactedMessage)", error.toString)
    }
  }

  test("ConfigError#throwable") {
    forall { (error: ConfigError) =>
      matches(error.throwable) { case ConfigException(e) =>
        expect.eql(error, e)
      }
    }
  }

  pureTest("ConfigError.missing.messages.acronym") {
    expect.eql(
      Chain.one("Missing AWS SSM parameter"),
      ConfigError.Missing(ConfigKey("AWS SSM parameter")).messages
    )
  }

  pureTest("ConfigError.or.messages.acronym") {
    expect.eql(
      Chain.one("Error and AWS error"),
      ConfigError("Error").or(ConfigError("AWS error")).messages
    )
  }

  test("ConfigError.show") {
    forall { (error: ConfigError) =>
      expect.eql(error.toString, error.show)
    }
  }
}
