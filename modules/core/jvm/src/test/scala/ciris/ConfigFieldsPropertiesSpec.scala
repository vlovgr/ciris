/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.syntax.all._
import java.io.StringReader
import java.util.Properties
import munit.ScalaCheckSuite
import org.scalacheck.Prop.forAll

final class ConfigFieldsPropertiesSpec extends ScalaCheckSuite {
  property("renderProperties") {
    forAll { (name: String, value: String) =>
      val properties = new Properties()
      properties.load(new StringReader(prop(name).default(value).fields.renderProperties))
      properties.getProperty(name) === value
    }
  }
}
