/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package enumeratum.values

import cats.Show
import cats.effect.IO
import cats.syntax.all._
import ciris._
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import scala.util.Try
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirisValueEnumSuite extends SimpleIOSuite with Checkers {
  def checkCodec[A <: ValueEnumEntry[_]](codec: ConfigCodec[String, A], values: Seq[A])(
    implicit decoder: ConfigDecoder[String, A]
  ): Expectations =
    forEach(values.toList) { entry =>
      val encoded = env("A").as[A].default(entry).fields.toList.flatMap(_.defaults.flatMap(_.value))
      expect.eql(entry.value.toString, codec.encode(entry)) and
        expect.same(Right(entry), codec.decode(None, codec.encode(entry))) and
        expect.eql(List(entry.value.toString), encoded)
    }

  pureTest("valueEnum.codec") {
    checkCodec(Ciris.enumConfigCodec(CustomByteEnum), CustomByteEnum.values) and
      checkCodec(Ciris.enumConfigCodec(CustomCharEnum), CustomCharEnum.values) and
      checkCodec(Ciris.enumConfigCodec(CustomIntEnum), CustomIntEnum.values) and
      checkCodec(Ciris.enumConfigCodec(CustomLongEnum), CustomLongEnum.values) and
      checkCodec(Ciris.enumConfigCodec(CustomShortEnum), CustomShortEnum.values) and
      checkCodec(Ciris.enumConfigCodec(CustomStringEnum), CustomStringEnum.values)
  }

  test("byteEnum.success") {
    val gen = Gen.oneOf(CustomByteEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomByteEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("byteEnum.error") {
    val values = CustomByteEnum.values.map(_.value)
    val gen = arbitrary[Byte].retryUntil(!values.contains(_))
    forall(gen) { byte =>
      default(byte.show)
        .as[CustomByteEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomByteEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("byteEnum.error.non") {
    val gen = arbitrary[String].retryUntil(s => Try(s.toByte).isFailure)
    forall(gen) { string =>
      default(string)
        .as[CustomByteEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Byte"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("charEnum.success") {
    val gen = Gen.oneOf(CustomCharEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomCharEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("charEnum.error") {
    val values = CustomCharEnum.values.map(_.value)
    val gen = arbitrary[Char].retryUntil(!values.contains(_))
    forall(gen) { char =>
      default(char.show)
        .as[CustomCharEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomCharEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("charEnum.error.non") {
    val gen = arbitrary[String].retryUntil(_.length != 1)
    forall(gen) { string =>
      default(string)
        .as[CustomCharEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Char"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("intEnum.success") {
    val gen = Gen.oneOf(CustomIntEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomIntEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("intEnum.error") {
    val values = CustomIntEnum.values.map(_.value)
    val gen = arbitrary[Int].retryUntil(!values.contains(_))
    forall(gen) { int =>
      default(int.show)
        .as[CustomIntEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomIntEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("intEnum.error.non") {
    val gen = arbitrary[String].retryUntil(s => Try(s.toInt).isFailure)
    forall(gen) { string =>
      default(string)
        .as[CustomIntEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Int"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("longEnum.success") {
    val gen = Gen.oneOf(CustomLongEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomLongEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("longEnum.error") {
    val values = CustomLongEnum.values.map(_.value)
    val gen = arbitrary[Long].retryUntil(!values.contains(_))
    forall(gen) { long =>
      default(long.show)
        .as[CustomLongEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomLongEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("longEnum.error.non") {
    val gen = arbitrary[String].retryUntil(s => Try(s.toLong).isFailure)
    forall(gen) { string =>
      default(string)
        .as[CustomLongEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Long"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("shortEnum.success") {
    val gen = Gen.oneOf(CustomShortEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomShortEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("shortEnum.error") {
    val values = CustomShortEnum.values.map(_.value)
    val gen = arbitrary[Short].retryUntil(!values.contains(_))
    forall(gen) { short =>
      default(short.show)
        .as[CustomShortEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomShortEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("shortEnum.error.non") {
    val gen = arbitrary[String].retryUntil(s => Try(s.toShort).isFailure)
    forall(gen) { string =>
      default(string)
        .as[CustomShortEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("Short"))))
        .map(expect.same(Left(true), _))
    }
  }

  test("stringEnum.success") {
    val gen = Gen.oneOf(CustomStringEnum.values)
    forall(gen) { entry =>
      default(entry.value.show)
        .as[CustomStringEnum]
        .attempt[IO]
        .map(expect.same(Right(entry), _))
    }
  }

  test("stringEnum.error") {
    val values = CustomStringEnum.values.map(_.value)
    val gen = arbitrary[String].retryUntil(!values.contains(_))
    forall(gen) { string =>
      default(string)
        .as[CustomStringEnum]
        .attempt[IO]
        .map(_.leftMap(_.messages.exists(_.contains("CustomStringEnum"))))
        .map(expect.same(Left(true), _))
    }
  }

  sealed abstract class CustomByteEnum(val value: Byte) extends ByteEnumEntry

  object CustomByteEnum extends ByteEnum[CustomByteEnum] with ByteCirisEnum[CustomByteEnum] {
    case object First extends CustomByteEnum(1)
    case object Second extends CustomByteEnum(2)
    case object Third extends CustomByteEnum(3)

    val values = findValues
  }

  sealed abstract class CustomCharEnum(val value: Char) extends CharEnumEntry

  object CustomCharEnum extends CharEnum[CustomCharEnum] with CharCirisEnum[CustomCharEnum] {
    case object First extends CustomCharEnum('1')
    case object Second extends CustomCharEnum('2')
    case object Third extends CustomCharEnum('3')

    val values = findValues
  }

  sealed abstract class CustomIntEnum(val value: Int) extends IntEnumEntry

  object CustomIntEnum extends IntEnum[CustomIntEnum] with IntCirisEnum[CustomIntEnum] {
    case object First extends CustomIntEnum(1)
    case object Second extends CustomIntEnum(2)
    case object Third extends CustomIntEnum(3)

    val values = findValues
  }

  sealed abstract class CustomLongEnum(val value: Long) extends LongEnumEntry

  object CustomLongEnum extends LongEnum[CustomLongEnum] with LongCirisEnum[CustomLongEnum] {
    case object First extends CustomLongEnum(1L)
    case object Second extends CustomLongEnum(2L)
    case object Third extends CustomLongEnum(3L)

    val values = findValues
  }

  sealed abstract class CustomShortEnum(val value: Short) extends ShortEnumEntry

  object CustomShortEnum extends ShortEnum[CustomShortEnum] with ShortCirisEnum[CustomShortEnum] {
    case object First extends CustomShortEnum(1)
    case object Second extends CustomShortEnum(2)
    case object Third extends CustomShortEnum(3)

    val values = findValues
  }

  sealed abstract class CustomStringEnum(val value: String) extends StringEnumEntry

  object CustomStringEnum
      extends StringEnum[CustomStringEnum]
      with StringCirisEnum[CustomStringEnum] {

    case object First extends CustomStringEnum("first")
    case object Second extends CustomStringEnum("second")
    case object Third extends CustomStringEnum("third")

    val values = findValues
  }

  implicit def valueEnumEntryShow[A <: ValueEnumEntry[_]]: Show[A] = Show.fromToString
}
