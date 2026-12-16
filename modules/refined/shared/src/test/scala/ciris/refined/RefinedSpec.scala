/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.refined

import cats.effect.IO
import cats.syntax.all._
import ciris._
import eu.timepit.refined.types.numeric.PosInt
import munit.CatsEffectSuite

final class RefinedSpec extends CatsEffectSuite {
  test("refTypeConfigDecoder.success") {
    default("1")
      .as[PosInt]
      .attempt[IO]
      .map(_.map(_.value))
      .assertEquals(Right(1))
  }

  test("refTypeConfigDecoder.error") {
    default("0")
      .as[PosInt]
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Refined"))))
      .assertEquals(Left(true))
  }

  test("refTypeConfigDecoder.error.reason") {
    default("0")
      .as[PosInt]
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Predicate failed"))))
      .assertEquals(Left(true))
  }

  test("refTypeConfigDecoder.error.reason.redacted") {
    default("0")
      .as[PosInt]
      .redacted
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Predicate failed"))))
      .assertEquals(Left(false))
  }

  test("refTypeConfigDecoder.typeName") {
    val fields = env("A").as[PosInt].fields
    val typeNames = fields.toList.map(_.typeName)
    assert(typeNames.forall(_.exists(_.startsWith("eu.timepit.refined.api.Refined"))), typeNames)
    assert(fields.renderMarkdown.contains("| `Refined[Int,"), fields.renderMarkdown)
  }
}
