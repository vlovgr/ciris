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
import weaver.SimpleIOSuite

object RefinedSuite extends SimpleIOSuite {
  test("refTypeConfigDecoder.success") {
    default("1")
      .as[PosInt]
      .attempt[IO]
      .map(_.map(_.value))
      .map(expect.same(Right(1), _))
  }

  test("refTypeConfigDecoder.error") {
    default("0")
      .as[PosInt]
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Refined"))))
      .map(expect.same(Left(true), _))
  }

  test("refTypeConfigDecoder.error.reason") {
    default("0")
      .as[PosInt]
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Predicate failed"))))
      .map(expect.same(Left(true), _))
  }

  test("refTypeConfigDecoder.error.reason.redacted") {
    default("0")
      .as[PosInt]
      .redacted
      .attempt[IO]
      .map(_.leftMap(_.messages.exists(_.contains("Predicate failed"))))
      .map(expect.same(Left(false), _))
  }

  pureTest("refTypeConfigDecoder.codec") {
    val codec = ConfigDecoder[String, PosInt].asInstanceOf[ConfigCodec[String, PosInt]]
    val posInt = PosInt.unsafeFrom(5)
    expect.eql("5", codec.encode(posInt)) and
      expect.same(Right(posInt), codec.decode(None, codec.encode(posInt)))
  }

  pureTest("refTypeConfigDecoder.decoder") {
    implicit val decoder: ConfigDecoder[String, Int] = ConfigDecoder[String].map(_.length)
    val refined = ConfigDecoder[String, PosInt]
    expect.same(Right(PosInt.unsafeFrom(3)), refined.decode(None, "abc")) and
      expect(!refined.isInstanceOf[ConfigCodec[_, _]])
  }

  pureTest("refTypeConfigDecoder.typeName") {
    val fields = env("A").as[PosInt].fields
    val typeNames = fields.toList.map(_.typeName)
    expect(
      typeNames.forall(_.exists(_.startsWith("eu.timepit.refined.api.Refined"))),
      typeNames.toString
    ) and
      expect(fields.renderMarkdown.contains("| `Refined[Int,"), fields.renderMarkdown)
  }
}
