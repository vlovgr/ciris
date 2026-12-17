/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.internal

import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object InternalSuite extends SimpleIOSuite with Checkers {
  test("uncapitalize") {
    forall(Gen.alphaStr) { (s: String) =>
      val expected =
        if (s.headOption.exists(_.isUpper) && !s.lift(1).exists(_.isUpper))
          s"${s.charAt(0).toLower}" ++ s.tail
        else
          s

      expect.eql(expected, uncapitalize(s))
    }
  }

  pureTest("uncapitalize.acronym") {
    expect.eql("AWS parameter", uncapitalize("AWS parameter")) and
      expect.eql("parameter", uncapitalize("Parameter"))
  }
}
