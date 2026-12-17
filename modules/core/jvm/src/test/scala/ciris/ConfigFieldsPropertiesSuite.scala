/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import java.io.StringReader
import java.util.Properties
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object ConfigFieldsPropertiesSuite extends SimpleIOSuite with Checkers {
  test("renderProperties") {
    forall { (name: String, value: String) =>
      val properties = new Properties()
      properties.load(new StringReader(prop(name).default(value).fields.renderProperties))
      expect.eql(value, properties.getProperty(name))
    }
  }
}
