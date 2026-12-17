/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.kernel.laws.discipline.EqTests
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigExceptionSuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  checkAll("ConfigException", EqTests[ConfigException].eqv)

  test("ConfigException.error") {
    forall { (error: ConfigError) =>
      expect.eql(error, ConfigException(error).error)
    }
  }

  test("ConfigException.message.contains") {
    forall { (exception: ConfigException) =>
      val exceptionMessage =
        exception.getMessage

      val messages =
        exception.error.messages.map(ConfigException.formatMessage)

      val withEntryTrailing =
        messages
          .filter(_.endsWith(ConfigException.entryTrailing))
          .forall { (message) =>
            exceptionMessage.contains {
              s"${ConfigException.entryLeading}$message"
            }
          }

      val withoutEntryTrailing =
        messages
          .filterNot(_.endsWith(ConfigException.entryTrailing))
          .forall { (message) =>
            exceptionMessage.contains {
              s"${ConfigException.entryLeading}$message${ConfigException.entryTrailing}"
            }
          }

      expect.all(withEntryTrailing, withoutEntryTrailing)
    }
  }

  test("ConfigException.message.leading") {
    forall { (exception: ConfigException) =>
      expect(exception.getMessage.startsWith(ConfigException.messageLeading))
    }
  }

  test("ConfigException.message.trailing") {
    forall { (exception: ConfigException) =>
      expect(exception.getMessage.endsWith(ConfigException.messageTrailing))
    }
  }

  test("ConfigException.messageLength") {
    forall { (exception: ConfigException) =>
      val messages = exception.error.messages.map(ConfigException.formatMessage)
      val expected = ConfigException.messageLength(messages)
      val actual = exception.getMessage.length
      expect.eql(expected, actual)
    }
  }

  test("ConfigException.toString") {
    forall { (exception: ConfigException) =>
      expect.eql(s"ciris.ConfigException: ${exception.getMessage}", exception.toString)
    }
  }

  test("ConfigException.unapply") {
    forall { (exception: ConfigException) =>
      exception match {
        case ConfigException(error) =>
          expect.eql(exception.error, error)
      }
    }
  }
}
