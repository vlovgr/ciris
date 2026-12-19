/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.data.Chain
import cats.Eq
import cats.laws.discipline.ContravariantTests
import cats.laws.discipline.MonadErrorTests
import cats.syntax.all._
import org.scalacheck.Arbitrary
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll
import org.scalacheck.Test
import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.util.Try
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigDecoderSuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  implicit def configDecoderEq[A, B](
    implicit arb: Arbitrary[A],
    eq: Eq[B]
  ): Eq[ConfigDecoder[A, B]] =
    Eq.instance { (d1, d2) =>
      Test.check {
        forAll { (a: A) =>
          d1.decode(None, a) === d2.decode(None, a)
        }
      }(_ => Test.Parameters.default.withMinSuccessfulTests(10)).passed
    }

  test("ConfigDecoder.as") {
    forall { (key: Option[ConfigKey], s: String) =>
      val expected = ConfigDecoder[String, Int].decode(key, s)
      val actual = ConfigDecoder[String].as[Int].decode(key, s)
      expect.eql(expected, actual)
    }
  }

  test("ConfigDecoder.bigDecimal.success") {
    forall { (bigDecimal: BigDecimal) =>
      expect.eql(
        bigDecimal.asRight[ConfigError],
        ConfigDecoder[String, BigDecimal].decode(None, bigDecimal.toString)
      )
    }
  }

  test("ConfigDecoder.bigDecimal.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(BigDecimal(s)).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, BigDecimal].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.bigInt.success") {
    forall { (bigInt: BigInt) =>
      expect.eql(
        bigInt.asRight[ConfigError],
        ConfigDecoder[String, BigInt].decode(None, bigInt.toString)
      )
    }
  }

  test("ConfigDecoder.bigInt.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(BigInt(s)).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, BigInt].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.boolean.success") {
    val genBoolean =
      Gen.oneOf(
        "true",
        "yes",
        "on",
        "false",
        "no",
        "off"
      )

    forall(genBoolean) { boolean =>
      expect(ConfigDecoder[String, Boolean].decode(None, boolean.toString).isRight)
    }
  }

  test("ConfigDecoder.boolean.failure") {
    def isBoolean(s: String) =
      s.toLowerCase() match {
        case "true" | "yes" | "on"  => true
        case "false" | "no" | "off" => true
        case _                      => false
      }

    val gen =
      arbitrary[String].retryUntil(!isBoolean(_))

    forall(gen) { s =>
      expect(ConfigDecoder[String, Boolean].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.byte.success") {
    forall { (byte: Byte) =>
      expect.eql(byte.asRight[ConfigError], ConfigDecoder[String, Byte].decode(None, byte.toString))
    }
  }

  test("ConfigDecoder.byte.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toByte).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Byte].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.char.success") {
    forall { (char: Char) =>
      expect.eql(char.asRight[ConfigError], ConfigDecoder[String, Char].decode(None, char.toString))
    }
  }

  test("ConfigDecoder.char.failure") {
    val gen =
      arbitrary[String].retryUntil(_.length =!= 1)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Char].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.double.success") {
    forall { (double: Double) =>
      expect.eql(
        double.asRight[ConfigError],
        ConfigDecoder[String, Double].decode(None, double.toString)
      )
    }
  }

  test("ConfigDecoder.double.success percent") {
    forall { (double: Double) =>
      expect.eql(
        (double / 100f).asRight[ConfigError],
        ConfigDecoder[String, Double].decode(None, double.toString ++ "%")
      )
    }
  }

  test("ConfigDecoder.double.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toDouble).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Double].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.duration.success") {
    val gen =
      arbitrary[Duration]
        .retryUntil(_ ne Duration.Undefined)
        .retryUntil(duration => Try(Duration(duration.toString)).isSuccess)

    forall(gen) { duration =>
      val expected = Right(Duration(duration.toString))
      expect.same(expected, ConfigDecoder[String, Duration].decode(None, duration.toString))
    }
  }

  test("ConfigDecoder.duration.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(Duration(s)).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Duration].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.finiteDuration.success") {
    val gen =
      arbitrary[FiniteDuration]
        .retryUntil(d => Try(Duration(d.toString)).isSuccess)

    forall(gen) { finiteDuration =>
      val actual = ConfigDecoder[String, FiniteDuration].decode(None, finiteDuration.toString)
      val expected = Right(Duration(finiteDuration.toString))
      expect.same(expected, actual)
    }
  }

  test("ConfigDecoder.finiteDuration.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(Duration(s)).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, FiniteDuration].decode(None, s).isLeft)
    }
  }

  pureTest("ConfigDecoder.duration.failure.outOfRange") {
    forEach(List("1000000 days", "-1000000 days", "1e30 days")) { s =>
      expect(ConfigDecoder[String, Duration].decode(None, clue(s)).isLeft) and
        expect(ConfigDecoder[String, FiniteDuration].decode(None, clue(s)).isLeft)
    }
  }

  test("ConfigDecoder.float.success") {
    forall { (float: Float) =>
      expect.eql(
        float.asRight[ConfigError],
        ConfigDecoder[String, Float].decode(None, float.toString)
      )
    }
  }

  test("ConfigDecoder.float.success percent") {
    forall { (float: Float) =>
      expect.eql(
        (float / 100f).asRight[ConfigError],
        ConfigDecoder[String, Float].decode(None, float.toString ++ "%")
      )
    }
  }

  test("ConfigDecoder.float.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toFloat).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Float].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.int.success") {
    forall { (int: Int) =>
      expect.eql(int.asRight[ConfigError], ConfigDecoder[String, Int].decode(None, int.toString))
    }
  }

  test("ConfigDecoder.int.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toInt).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Int].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.long.success") {
    forall { (long: Long) =>
      expect.eql(long.asRight[ConfigError], ConfigDecoder[String, Long].decode(None, long.toString))
    }
  }

  test("ConfigDecoder.long.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toLong).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Long].decode(None, s).isLeft)
    }
  }

  checkAll(
    "ConfigDecoder",
    ContravariantTests[ConfigDecoder[*, String]].contravariant[String, String, String]
  )

  checkAll(
    "ConfigDecoder",
    MonadErrorTests[ConfigDecoder[String, *], ConfigError].monadError[String, String, String]
  )

  test("ConfigDecoder.secret.success") {
    forall { (int: Int) =>
      expect.eql(
        int.asRight[ConfigError],
        ConfigDecoder[Secret[String], Int].decode(None, Secret(int.show))
      )
    }
  }

  test("ConfigDecoder.secret.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toInt).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[Secret[String], Int].decode(None, Secret(s)).isLeft)
    }
  }

  test("ConfigDecoder.secret.failure.redacted") {
    forall(Gen.zip(Gen.alphaStr, arbitrary[Option[ConfigKey]])) { case (s, key) =>
      val expected = ConfigDecoder[String, Int].redacted.decode(key, s).swap.toOption
      val actual = ConfigDecoder[Secret[String], Int].decode(key, Secret(s)).swap.toOption
      expect(expected.isDefined) and
        expect.eql(expected.map(_.messages), actual.map(_.messages))
    }
  }

  test("ConfigDecoder.toSecret.failure.redacted") {
    forall(Gen.zip(Gen.alphaStr, arbitrary[Option[ConfigKey]])) { case (s, key) =>
      val expected = ConfigDecoder[String, Int].redacted.decode(key, s).swap.toOption
      val actual = ConfigDecoder[String, Secret[Int]].decode(key, s).swap.toOption
      expect(expected.isDefined) and
        expect.eql(expected.map(_.messages), actual.map(_.messages))
    }
  }

  test("ConfigDecoder.short.success") {
    forall { (short: Short) =>
      expect.eql(
        short.asRight[ConfigError],
        ConfigDecoder[String, Short].decode(None, short.toString)
      )
    }
  }

  test("ConfigDecoder.short.failure") {
    val gen =
      arbitrary[String].retryUntil(s => Try(s.toShort).isFailure)

    forall(gen) { s =>
      expect(ConfigDecoder[String, Short].decode(None, s).isLeft)
    }
  }

  test("ConfigDecoder.toString") {
    forall { (decoder: ConfigDecoder[String, String]) =>
      expect(decoder.toString.startsWith("ConfigDecoder$"))
    }
  }

  test("ConfigDecoder.redacted.nonSensitive") {
    forall { (key: Option[ConfigKey], value: String) =>
      val decoder =
        ConfigDecoder.instance[String, String] { (_, _) =>
          Left(ConfigError("message"))
        }

      val expected = "message"
      val actual = decoder.redacted.decode(key, value)
      expect.eql(Left(Chain.one(expected)), actual.leftMap(_.messages))
    }
  }

  test("ConfigDecoder.redacted.sensitive") {
    forall { (key: Option[ConfigKey], value: String) =>
      val decoder =
        ConfigDecoder.instance[String, String] { (_, _) =>
          Left(ConfigError.sensitive("message", "redacted"))
        }

      val expected = "redacted"
      val actual = decoder.redacted.decode(key, value)
      expect.eql(Left(Chain.one(expected)), actual.leftMap(_.messages))
    }
  }

  pureTest("ConfigDecoder.typeName") {
    expect.eql(None, ConfigDecoder[String].typeName) and
      expect.eql(Some("A"), ConfigDecoder[String].mapOption("A")(Some(_)).typeName) and
      expect.eql(Some("B"), ConfigDecoder[String].collect("B") { case s => s }.typeName) and
      expect.eql(Some("Int"), ConfigDecoder[String].as[Int].typeName) and
      expect.eql(Some("Int"), ConfigDecoder[String, Int].as(ConfigDecoder[Int]).typeName)
  }

  pureTest("ConfigDecoder.typeName.instances") {
    val typeNames =
      List(
        ConfigDecoder[String, BigDecimal].typeName,
        ConfigDecoder[String, BigInt].typeName,
        ConfigDecoder[String, Boolean].typeName,
        ConfigDecoder[String, Byte].typeName,
        ConfigDecoder[String, Char].typeName,
        ConfigDecoder[String, Double].typeName,
        ConfigDecoder[String, Duration].typeName,
        ConfigDecoder[String, FiniteDuration].typeName,
        ConfigDecoder[String, Float].typeName,
        ConfigDecoder[String, Int].typeName,
        ConfigDecoder[String, Long].typeName,
        ConfigDecoder[String, Short].typeName
      )

    val expected =
      List(
        "BigDecimal",
        "BigInt",
        "Boolean",
        "Byte",
        "Char",
        "Double",
        "Duration",
        "FiniteDuration",
        "Float",
        "Int",
        "Long",
        "Short"
      )

    expect.eql(expected.map(Some(_)), typeNames)
  }

  pureTest("ConfigDecoder.typeName.kept") {
    val decoder = ConfigDecoder[String, Int]
    expect.eql(Some("Int"), decoder.redacted.typeName) and
      expect.eql(Some("Int"), decoder.contramap[String](_.trim).typeName) and
      expect.eql(Some("Int"), decoder.map(_ + 1).typeName) and
      expect.eql(Some("Int"), decoder.mapEither((_, i) => Right(i)).typeName) and
      expect.eql(Some("Int"), decoder.flatMap(_ => ConfigDecoder[String]).typeName) and
      expect.eql(Some("Int"), ConfigDecoder[Secret[String], Int].typeName) and
      expect.eql(Some("Int"), ConfigDecoder[String, Secret[Int]].typeName)
  }

  pureTest("ConfigDecoder.secret") {
    val decoder = ConfigDecoder[String, Int].redacted
    expect(!ConfigDecoder[String, Int].secret) and
      expect(decoder.secret) and
      expect(decoder.as[Int].secret) and
      expect(ConfigDecoder[String].as(decoder).secret) and
      expect(decoder.collect("A") { case i => i }.secret) and
      expect(decoder.contramap[String](_.trim).secret) and
      expect(decoder.flatMap(_ => ConfigDecoder[String, Int]).secret) and
      expect(decoder.map(_ + 1).secret) and
      expect(decoder.mapEither((_, i) => Right(i)).secret) and
      expect(decoder.mapOption("A")(Some(_)).secret) and
      expect(ConfigDecoder[Secret[String], Int].secret) and
      expect(ConfigDecoder[String, Secret[Int]].secret)
  }
}
