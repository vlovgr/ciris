/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package enumeratum

import cats.Show
import cats.effect.IO
import cats.syntax.all._
import ciris._
import enumeratum.EnumEntry.Lowercase
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirisEnumSuite extends SimpleIOSuite with Checkers {
  test("enum.success") {
    val gen = Gen.oneOf(Suit.values)
    forall(gen) { entry =>
      default(entry.entryName)
        .as[Suit]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("enum.error") {
    val names = Suit.values.map(_.entryName)
    val gen = arbitrary[String].retryUntil(!names.contains(_))
    forall(gen) { string =>
      default(string)
        .as[Suit]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Suit"))))
        .map(expect.same(Left(true), _))
    }
  }

  pureTest("enum.codec") {
    val codec = Ciris.enumConfigCodec(Suit)
    forEach(Suit.values.toList) { entry =>
      val encoded =
        env("A").as[Suit].default(entry).fields.toList.flatMap(_.defaults.flatMap(_.value))
      expect.eql(entry.entryName, codec.encode(entry)) and
        expect.same(Right(entry), codec.decode(None, codec.encode(entry))) and
        expect.eql(List(entry.entryName), encoded)
    }
  }

  pureTest("enum.typeName") {
    val fields = env("A").as[Suit].fields
    expect.eql(List(Some("enumeratum.CirisEnumSuite.Suit")), fields.toList.map(_.typeName)) and
      expect.eql(
        """|| Key                      | Type   | Required |
           || ------------------------ | ------ | -------- |
           || Environment variable `A` | `Suit` | Yes      |""".stripMargin,
        fields.renderMarkdown
      )
  }

  sealed trait Suit extends EnumEntry with Lowercase

  object Suit extends Enum[Suit] with CirisEnum[Suit] {
    case object Clubs extends Suit
    case object Diamonds extends Suit
    case object Hearts extends Suit
    case object Spades extends Suit

    val values = findValues
  }

  implicit val suitShow: Show[Suit] = Show.fromToString
}
