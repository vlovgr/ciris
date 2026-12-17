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

  test("refTypeConfigDecoder.codec") {
    val codec = ConfigDecoder[String, PosInt].asInstanceOf[ConfigCodec[String, PosInt]]
    val posInt = PosInt.unsafeFrom(5)
    assertEquals(codec.encode(posInt), "5")
    assertEquals(codec.decode(None, codec.encode(posInt)), Right(posInt))
  }

  test("refTypeConfigDecoder.decoder") {
    implicit val decoder: ConfigDecoder[String, Int] = ConfigDecoder[String].map(_.length)
    val refined = ConfigDecoder[String, PosInt]
    assertEquals(refined.decode(None, "abc"), Right(PosInt.unsafeFrom(3)))
    assert(!refined.isInstanceOf[ConfigCodec[_, _]])
  }

  test("refTypeConfigDecoder.typeName") {
    val fields = env("A").as[PosInt].fields
    val typeNames = fields.toList.map(_.typeName)
    assert(typeNames.forall(_.exists(_.startsWith("eu.timepit.refined.api.Refined"))), typeNames)
    assert(fields.renderMarkdown.contains("| `Refined[Int,"), fields.renderMarkdown)
  }
}
