/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.internal

import cats.syntax.all._
import munit.ScalaCheckSuite
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll

final class InternalSpec extends ScalaCheckSuite {
  property("uncapitalize") {
    forAll(Gen.alphaStr) { (s: String) =>
      val expected =
        if (s.headOption.exists(_.isUpper) && !s.lift(1).exists(_.isUpper))
          s"${s.charAt(0).toLower}" ++ s.tail
        else
          s

      uncapitalize(s) === expected
    }
  }

  test("uncapitalize.acronym") {
    assertEquals(uncapitalize("AWS parameter"), "AWS parameter")
    assertEquals(uncapitalize("Parameter"), "parameter")
  }
}
