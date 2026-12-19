/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Eq
import cats.effect.IO
import cats.laws.discipline.InvariantTests
import cats.syntax.all._
import java.nio.charset.StandardCharsets
import org.scalacheck.Arbitrary
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll
import org.scalacheck.Test
import scala.concurrent.duration.{Duration, FiniteDuration, NANOSECONDS}
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigCodecSuite extends SimpleIOSuite with Checkers with Discipline with Generators {
  implicit def configCodecEq[A, B](
    implicit arbA: Arbitrary[A],
    arbB: Arbitrary[B],
    eqA: Eq[A],
    eqB: Eq[B]
  ): Eq[ConfigCodec[A, B]] =
    Eq.instance { (c1, c2) =>
      Test.check {
        forAll { (a: A, b: B) =>
          c1.decode(None, a) === c2.decode(None, a) && c1.encode(b) === c2.encode(b)
        }
      }(_ => Test.Parameters.default.withMinSuccessfulTests(10)).passed
    }

  def codecOf[A, B](decoder: ConfigDecoder[A, B]): IO[ConfigCodec[A, B]] =
    matchOrFailFast[IO](decoder) { case codec: ConfigCodec[A, B] =>
      codec
    }

  def roundTrip[A, B](b: B)(implicit codec: ConfigCodec[A, B]): Boolean =
    codec.decode(None, codec.encode(b)) == Right(b)

  /**
    * Returns durations which Scala 2.12 parses without rounding.
    */
  val finiteDurationGen: Gen[FiniteDuration] =
    arbitrary[FiniteDuration].retryUntil { duration =>
      duration.unit == NANOSECONDS || duration.toNanos.toDouble.toLong == duration.toNanos
    }

  test("ConfigCodec.base64.roundTrip") {
    val gen =
      arbitrary[String].retryUntil { s =>
        new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8) == s
      }

    (
      codecOf(ConfigDecoder.Base64.stringBase64ConfigDecoder),
      codecOf(ConfigDecoder.Base64.base64ConfigDecoder[String])
    ).flatMapN { (stringBase64, base64String) =>
      forall(gen) { s =>
        expect.all(
          roundTrip[String, ConfigDecoder.Base64](ConfigDecoder.Base64(s))(stringBase64),
          roundTrip[ConfigDecoder.Base64, String](s)(base64String)
        )
      }
    }
  }

  test("ConfigCodec.bigDecimal.roundTrip") {
    forall { (bigDecimal: BigDecimal) => expect(roundTrip[String, BigDecimal](bigDecimal)) }
  }

  test("ConfigCodec.bigInt.roundTrip") {
    forall { (bigInt: BigInt) => expect(roundTrip[String, BigInt](bigInt)) }
  }

  test("ConfigCodec.boolean.roundTrip") {
    forall { (boolean: Boolean) => expect(roundTrip[String, Boolean](boolean)) }
  }

  test("ConfigCodec.byte.roundTrip") {
    forall { (byte: Byte) => expect(roundTrip[String, Byte](byte)) }
  }

  test("ConfigCodec.char.roundTrip") {
    forall { (char: Char) => expect(roundTrip[String, Char](char)) }
  }

  test("ConfigCodec.double.roundTrip") {
    forall { (double: Double) => expect(roundTrip[String, Double](double)) }
  }

  test("ConfigCodec.duration.roundTrip") {
    val gen: Gen[Duration] =
      Gen.frequency(
        8 -> finiteDurationGen,
        1 -> Gen.const(Duration.Inf),
        1 -> Gen.const(Duration.MinusInf)
      )

    forall(gen) { (duration: Duration) => expect(roundTrip[String, Duration](duration)) }
  }

  test("ConfigCodec.finiteDuration.roundTrip") {
    forall(finiteDurationGen) { (finiteDuration: FiniteDuration) =>
      expect(roundTrip[String, FiniteDuration](finiteDuration))
    }
  }

  test("ConfigCodec.float.roundTrip") {
    forall { (float: Float) => expect(roundTrip[String, Float](float)) }
  }

  test("ConfigCodec.identity.roundTrip") {
    forall { (s: String) => expect(roundTrip[String, String](s)) }
  }

  test("ConfigCodec.int.roundTrip") {
    forall { (int: Int) => expect(roundTrip[String, Int](int)) }
  }

  test("ConfigCodec.long.roundTrip") {
    forall { (long: Long) => expect(roundTrip[String, Long](long)) }
  }

  test("ConfigCodec.short.roundTrip") {
    forall { (short: Short) => expect(roundTrip[String, Short](short)) }
  }

  checkAll(
    "ConfigCodec",
    InvariantTests[ConfigCodec[String, *]].invariant[String, String, String]
  )

  test("ConfigCodec.imap") {
    forall { (key: Option[ConfigKey], s: String, i: Int) =>
      val codec = ConfigCodec[String, Int].imap(_ + 1)(_ - 1)
      val expected = ConfigDecoder[String, Int].map(_ + 1).decode(key, s)
      expect.eql(expected, codec.decode(key, s)) and
        expect.eql((i - 1).toString, codec.encode(i))
    }
  }

  test("ConfigCodec.imapEither") {
    forall { (key: Option[ConfigKey], s: String, i: Int) =>
      val f = (_: Option[ConfigKey], i: Int) => if (i > 0) Right(i) else Left(ConfigError("error"))
      val codec = ConfigCodec[String, Int].imapEither(f)(_ - 1)
      val expected = ConfigDecoder[String, Int].mapEither(f).decode(key, s)
      expect.eql(expected, codec.decode(key, s)) and
        expect.eql((i - 1).toString, codec.encode(i))
    }
  }

  test("ConfigCodec.imapOption") {
    forall { (key: Option[ConfigKey], s: String, i: Int) =>
      val f = (i: Int) => if (i > 0) Some(i) else None
      val codec = ConfigCodec[String, Int].imapOption("PosInt")(f)(_ - 1)
      val expected = ConfigDecoder[String, Int].mapOption("PosInt")(f).decode(key, s)
      expect.eql(expected, codec.decode(key, s)) and
        expect.eql((i - 1).toString, codec.encode(i))
    }
  }

  test("ConfigCodec.instance") {
    forall { (key: Option[ConfigKey], s: String) =>
      val decode: (Option[ConfigKey], String) => Either[ConfigError, String] =
        (key, s) => Right(key.fold(s)(_.description))
      val codec = ConfigCodec.instance(decode)(_.reverse)
      expect.eql(decode(key, s), codec.decode(key, s)) and
        expect.eql(s.reverse, codec.encode(s))
    }
  }

  test("ConfigCodec.lift") {
    forall { (s: String) =>
      val codec = ConfigCodec.lift[String, String](s => Right(s.trim))(_.reverse)
      expect.eql(s.trim.asRight[ConfigError], codec.decode(None, s)) and
        expect.eql(s.reverse, codec.encode(s))
    }
  }

  test("ConfigCodec.toString") {
    forall { (decoder: ConfigDecoder[String, String]) =>
      expect(decoder.withEncoder(identity).toString.startsWith("ConfigCodec$"))
    }
  }

  pureTest("ConfigCodec.typeName") {
    val codec = ConfigCodec[String, Int]
    expect.eql(Some("Int"), codec.typeName) and
      expect.eql(Some("Int"), codec.imap(_ + 1)(_ - 1).typeName) and
      expect.eql(Some("Int"), codec.imapEither((_, i) => Right(i))(identity).typeName) and
      expect.eql(Some("PosInt"), codec.imapOption("PosInt")(Some(_))(identity).typeName)
  }

  pureTest("ConfigCodec.secret") {
    val codec = ConfigDecoder[String, Int].redacted.withEncoder(_.toString)
    expect(!ConfigCodec[String, Int].secret) and
      expect(codec.secret) and
      expect(codec.imap(_ + 1)(_ - 1).secret) and
      expect(codec.imapEither((_, i) => Right(i))(identity).secret) and
      expect(codec.imapOption("PosInt")(Some(_))(identity).secret)
  }

  pureTest("ConfigDecoder.instances") {
    val decoders =
      List[ConfigDecoder[String, _]](
        ConfigDecoder[String, BigDecimal],
        ConfigDecoder[String, BigInt],
        ConfigDecoder[String, Boolean],
        ConfigDecoder[String, Byte],
        ConfigDecoder[String, Char],
        ConfigDecoder[String, Double],
        ConfigDecoder[String, Duration],
        ConfigDecoder[String, FiniteDuration],
        ConfigDecoder[String, Float],
        ConfigDecoder[String, Int],
        ConfigDecoder[String, Long],
        ConfigDecoder[String, Short],
        ConfigDecoder[String, String]
      )

    expect(decoders.forall(_.isInstanceOf[ConfigCodec[_, _]])) and
      expect(!ConfigDecoder[String, Secret[String]].isInstanceOf[ConfigCodec[_, _]])
  }

  test("ConfigDecoder.withEncoder") {
    forall { (decoder: ConfigDecoder[String, String], key: Option[ConfigKey], s: String) =>
      val codec = decoder.withEncoder(_.reverse)
      expect.eql(decoder.decode(key, s), codec.decode(key, s)) and
        expect.eql(s.reverse, codec.encode(s))
    }
  }

  pureTest("ConfigDecoder.withEncoder.typeName") {
    val decoder = ConfigDecoder[String].mapOption("A")(Some(_))
    expect.eql(Some("A"), decoder.withEncoder(identity).typeName) and
      expect.eql(None, ConfigDecoder[String].withEncoder(identity).typeName)
  }
}
