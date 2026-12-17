/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Eq
import cats.laws.discipline.InvariantTests
import cats.syntax.all._
import java.nio.charset.StandardCharsets
import org.scalacheck.Arbitrary
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll
import org.scalacheck.Test
import scala.concurrent.duration.{Duration, FiniteDuration, NANOSECONDS}

final class ConfigCodecSpec extends DisciplineSuite with Generators {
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
      }(_ => scalaCheckTestParameters.withMinSuccessfulTests(10)).passed
    }

  def codecOf[A, B](decoder: ConfigDecoder[A, B]): ConfigCodec[A, B] =
    decoder match {
      case codec: ConfigCodec[A, B] => codec
      case _                        => fail(s"$decoder is not a ConfigCodec")
    }

  def roundTrip[A, B](b: B)(implicit codec: ConfigCodec[A, B]): Boolean =
    codec.decode(None, codec.encode(b)) == Right(b)

  /**
    * Returns durations which Scala 2.12 parses without rounding.
    */
  val finiteDurationGen: Gen[FiniteDuration] =
    arbitrary[FiniteDuration].filter { duration =>
      duration.unit == NANOSECONDS || duration.toNanos.toDouble.toLong == duration.toNanos
    }

  property("ConfigCodec.base64.roundTrip") {
    val gen =
      arbitrary[String].filter { s =>
        new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8) == s
      }

    val stringBase64 = codecOf(ConfigDecoder.Base64.stringBase64ConfigDecoder)
    val base64String = codecOf(ConfigDecoder.Base64.base64ConfigDecoder[String])

    forAll(gen) { s =>
      roundTrip[String, ConfigDecoder.Base64](ConfigDecoder.Base64(s))(stringBase64) &&
      roundTrip[ConfigDecoder.Base64, String](s)(base64String)
    }
  }

  property("ConfigCodec.bigDecimal.roundTrip") {
    forAll { (bigDecimal: BigDecimal) => roundTrip[String, BigDecimal](bigDecimal) }
  }

  property("ConfigCodec.bigInt.roundTrip") {
    forAll { (bigInt: BigInt) => roundTrip[String, BigInt](bigInt) }
  }

  property("ConfigCodec.boolean.roundTrip") {
    forAll { (boolean: Boolean) => roundTrip[String, Boolean](boolean) }
  }

  property("ConfigCodec.byte.roundTrip") {
    forAll { (byte: Byte) => roundTrip[String, Byte](byte) }
  }

  property("ConfigCodec.char.roundTrip") {
    forAll { (char: Char) => roundTrip[String, Char](char) }
  }

  property("ConfigCodec.double.roundTrip") {
    forAll { (double: Double) => roundTrip[String, Double](double) }
  }

  property("ConfigCodec.duration.roundTrip") {
    val gen: Gen[Duration] =
      Gen.frequency(
        8 -> finiteDurationGen,
        1 -> Gen.const(Duration.Inf),
        1 -> Gen.const(Duration.MinusInf)
      )

    forAll(gen) { (duration: Duration) => roundTrip[String, Duration](duration) }
  }

  property("ConfigCodec.finiteDuration.roundTrip") {
    forAll(finiteDurationGen) { (finiteDuration: FiniteDuration) =>
      roundTrip[String, FiniteDuration](finiteDuration)
    }
  }

  property("ConfigCodec.float.roundTrip") {
    forAll { (float: Float) => roundTrip[String, Float](float) }
  }

  property("ConfigCodec.identity.roundTrip") {
    forAll { (s: String) => roundTrip[String, String](s) }
  }

  property("ConfigCodec.int.roundTrip") {
    forAll { (int: Int) => roundTrip[String, Int](int) }
  }

  property("ConfigCodec.long.roundTrip") {
    forAll { (long: Long) => roundTrip[String, Long](long) }
  }

  property("ConfigCodec.short.roundTrip") {
    forAll { (short: Short) => roundTrip[String, Short](short) }
  }

  checkAll(
    "ConfigCodec",
    InvariantTests[ConfigCodec[String, *]].invariant[String, String, String]
  )

  property("ConfigCodec.imap") {
    forAll { (key: Option[ConfigKey], s: String, i: Int) =>
      val codec = ConfigCodec[String, Int].imap(_ + 1)(_ - 1)
      val expected = ConfigDecoder[String, Int].map(_ + 1).decode(key, s)
      codec.decode(key, s) === expected && codec.encode(i) === (i - 1).toString
    }
  }

  property("ConfigCodec.imapEither") {
    forAll { (key: Option[ConfigKey], s: String, i: Int) =>
      val f = (_: Option[ConfigKey], i: Int) => if (i > 0) Right(i) else Left(ConfigError("error"))
      val codec = ConfigCodec[String, Int].imapEither(f)(_ - 1)
      val expected = ConfigDecoder[String, Int].mapEither(f).decode(key, s)
      codec.decode(key, s) === expected && codec.encode(i) === (i - 1).toString
    }
  }

  property("ConfigCodec.imapOption") {
    forAll { (key: Option[ConfigKey], s: String, i: Int) =>
      val f = (i: Int) => if (i > 0) Some(i) else None
      val codec = ConfigCodec[String, Int].imapOption("PosInt")(f)(_ - 1)
      val expected = ConfigDecoder[String, Int].mapOption("PosInt")(f).decode(key, s)
      codec.decode(key, s) === expected && codec.encode(i) === (i - 1).toString
    }
  }

  property("ConfigCodec.instance") {
    forAll { (key: Option[ConfigKey], s: String) =>
      val decode: (Option[ConfigKey], String) => Either[ConfigError, String] =
        (key, s) => Right(key.fold(s)(_.description))
      val codec = ConfigCodec.instance(decode)(_.reverse)
      codec.decode(key, s) === decode(key, s) && codec.encode(s) === s.reverse
    }
  }

  property("ConfigCodec.lift") {
    forAll { (s: String) =>
      val codec = ConfigCodec.lift[String, String](s => Right(s.trim))(_.reverse)
      codec.decode(None, s) === Right(s.trim) && codec.encode(s) === s.reverse
    }
  }

  property("ConfigCodec.toString") {
    forAll { (decoder: ConfigDecoder[String, String]) =>
      decoder.withEncoder(identity).toString.startsWith("ConfigCodec$")
    }
  }

  test("ConfigCodec.typeName") {
    val codec = ConfigCodec[String, Int]
    assertEquals(codec.typeName, Some("Int"))
    assertEquals(codec.imap(_ + 1)(_ - 1).typeName, None)
    assertEquals(codec.imapEither((_, i) => Right(i))(identity).typeName, None)
    assertEquals(codec.imapOption("PosInt")(Some(_))(identity).typeName, Some("PosInt"))
  }

  test("ConfigDecoder.instances") {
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

    assert(decoders.forall(_.isInstanceOf[ConfigCodec[_, _]]))
    assert(!ConfigDecoder[String, Secret[String]].isInstanceOf[ConfigCodec[_, _]])
  }

  property("ConfigDecoder.withEncoder") {
    forAll { (decoder: ConfigDecoder[String, String], key: Option[ConfigKey], s: String) =>
      val codec = decoder.withEncoder(_.reverse)
      codec.decode(key, s) === decoder.decode(key, s) && codec.encode(s) === s.reverse
    }
  }

  test("ConfigDecoder.withEncoder.typeName") {
    val decoder = ConfigDecoder[String].mapOption("A")(Some(_))
    assertEquals(decoder.withEncoder(identity).typeName, Some("A"))
    assertEquals(ConfigDecoder[String].withEncoder(identity).typeName, None)
  }
}
