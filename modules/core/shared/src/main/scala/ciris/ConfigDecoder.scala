/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Contravariant
import cats.Invariant
import cats.MonadError
import cats.Show
import cats.syntax.all._
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern
import scala.annotation.tailrec
import scala.concurrent.duration.Duration
import scala.concurrent.duration.FiniteDuration
import scala.util.control.NonFatal

/**
  * Decodes configuration values from a first type to a second type.
  */
sealed abstract class ConfigDecoder[A, B] {

  /**
    * Returns a new [[ConfigDecoder]] which attempts to decode
    * values to the specified type.
    */
  final def as[C](implicit decoder: ConfigDecoder[B, C]): ConfigDecoder[A, C] =
    ConfigDecoder.withMetadata(decoder.typeName.orElse(typeName), secret || decoder.secret) {
      mapEither(decoder.decode)
    }

  /**
    * Returns a new [[ConfigDecoder]] which successfully decodes
    * values for which the specified partial function is defined.
    */
  final def collect[C](typeName: String)(f: PartialFunction[B, C])(
    implicit show: Show[B]
  ): ConfigDecoder[A, C] =
    ConfigDecoder.withMetadata(Some(typeName), secret) {
      ConfigDecoder.instance { (key, value) =>
        decode(key, value).flatMap { b =>
          f.andThen(_.asRight)
            .applyOrElse(
              b,
              (b: B) => Left(ConfigError.decode(typeName, key, b))
            )
        }
      }
    }

  /**
    * Returns a new [[ConfigDecoder]] which applies the
    * specified function on the value before decoding.
    */
  final def contramap[C](f: C => A): ConfigDecoder[C, B] =
    ConfigDecoder.withMetadata(typeName, secret) {
      ConfigDecoder.instance { (key, value) => decode(key, f(value)) }
    }

  /**
    * Attempts to decode the specified value to the second type.
    *
    * The key may be used for improved error messages. The key
    * is present for a single configuration value, and missing
    * for default values and composed values.
    *
    * @see [[ConfigError.decode]] for creating decode errors
    */
  def decode(key: Option[ConfigKey], value: A): Either[ConfigError, B]

  /**
    * Returns a new [[ConfigDecoder]] using the specified
    * function whenever the value is successfully decoded.
    */
  final def flatMap[C](f: B => ConfigDecoder[A, C]): ConfigDecoder[A, C] =
    ConfigDecoder.withMetadata(typeName, secret) {
      ConfigDecoder.instance { (key, value) =>
        decode(key, value).flatMap { a => f(a).decode(key, value) }
      }
    }

  /**
    * Returns a new [[ConfigDecoder]] which applies the
    * specified function on successfully decoded values.
    */
  final def map[C](f: B => C): ConfigDecoder[A, C] =
    ConfigDecoder.withMetadata(typeName, secret) {
      ConfigDecoder.instance { (key, value) => decode(key, value).map(f) }
    }

  /**
    * Returns a new [[ConfigDecoder]] which successfully decodes
    * values for which the specified function returns `Right`.
    */
  final def mapEither[C](f: (Option[ConfigKey], B) => Either[ConfigError, C]): ConfigDecoder[A, C] =
    ConfigDecoder.withMetadata(typeName, secret) {
      ConfigDecoder.instance { (key, value) => decode(key, value).flatMap(f(key, _)) }
    }

  /**
    * Returns a new [[ConfigDecoder]] which successfully decodes
    * values for which the specified function returns `Some`.
    */
  final def mapOption[C](typeName: String)(f: B => Option[C])(
    implicit show: Show[B]
  ): ConfigDecoder[A, C] =
    ConfigDecoder.withTypeName(Some(typeName)) {
      mapEither { (key, b) => f(b).toRight(ConfigError.decode(typeName, key, b)) }
    }

  /**
    * Returns a new [[ConfigDecoder]] which redacts
    * sensitive details from error messages.
    */
  final def redacted: ConfigDecoder[A, B] =
    ConfigDecoder.withMetadata(typeName, secret = true) {
      ConfigDecoder.instance { (key, value) => decode(key, value).leftMap(_.redacted) }
    }

  /**
    * Returns a new [[ConfigCodec]] which decodes values with this
    * decoder, and encodes values using the specified function.
    */
  final def withEncoder(encode: B => A): ConfigCodec[A, B] = {
    val decoder = this
    val _encode = encode
    new ConfigCodec[A, B] {
      override final def decode(key: Option[ConfigKey], value: A): Either[ConfigError, B] =
        decoder.decode(key, value)

      override final def encode(value: B): A =
        _encode(value)

      override private[ciris] final def typeName: Option[String] =
        decoder.typeName

      override private[ciris] final def secret: Boolean =
        decoder.secret

      override final def toString: String =
        "ConfigCodec$" + System.identityHashCode(this)
    }
  }

  /**
    * Returns the name of the type values are decoded to, if known.
    */
  private[ciris] def typeName: Option[String] =
    None

  /**
    * Returns `true` if values might contain sensitive
    * details; otherwise `false`.
    */
  private[ciris] def secret: Boolean =
    false
}

/**
  * @groupname Create Creating Instances
  * @groupprio Create 0
  *
  * @groupname Decoders Decoder Instances
  * @groupprio Decoders 1
  *
  * @groupname Instances Type Class Instances
  * @groupprio Instances 2
  */
object ConfigDecoder {

  /**
    * Returns a new [[ConfigDecoder]] for the specified type
    * without performing any kind of decoding.
    *
    * @group Create
    */
  final def identity[A]: ConfigDecoder[A, A] =
    identityConfigDecoder

  /**
    * Returns a new [[ConfigDecoder]] for the specified type
    * without performing any kind of decoding. Alias for the
    * [[ConfigDecoder.identity]] function.
    *
    * @group Create
    */
  final def apply[A]: ConfigDecoder[A, A] =
    identity

  /**
    * Returns a [[ConfigDecoder]] instance between the two
    * specified types if an instance is available.
    *
    * @group Create
    */
  final def apply[A, B](implicit decoder: ConfigDecoder[A, B]): ConfigDecoder[A, B] =
    decoder

  /**
    * @group Decoders
    */
  implicit final def stringBigDecimalConfigDecoder: ConfigDecoder[String, BigDecimal] =
    ConfigCodec.stringBigDecimalConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringBigIntConfigDecoder: ConfigDecoder[String, BigInt] =
    ConfigCodec.stringBigIntConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringBooleanConfigDecoder: ConfigDecoder[String, Boolean] =
    ConfigCodec.stringBooleanConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringByteConfigDecoder: ConfigDecoder[String, Byte] =
    ConfigCodec.stringByteConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringCharConfigDecoder: ConfigDecoder[String, Char] =
    ConfigCodec.stringCharConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringDoubleConfigDecoder: ConfigDecoder[String, Double] =
    ConfigCodec.stringDoubleConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringDurationConfigDecoder: ConfigDecoder[String, Duration] =
    ConfigCodec.stringDurationConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringFiniteDurationConfigDecoder: ConfigDecoder[String, FiniteDuration] =
    ConfigCodec.stringFiniteDurationConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringFloatConfigDecoder: ConfigDecoder[String, Float] =
    ConfigCodec.stringFloatConfigCodec

  /**
    * @group Decoders
    */
  implicit final def identityConfigDecoder[A]: ConfigDecoder[A, A] =
    ConfigCodec.identityConfigCodec

  /**
    * @group Decoders
    */
  implicit final def secretConfigDecoder[A, B](
    implicit decoder: ConfigDecoder[A, B]
  ): ConfigDecoder[Secret[A], B] =
    decoder.redacted.contramap(_.value)

  /**
    * @group Decoders
    */
  implicit final def toSecretConfigDecoder[A, B](
    implicit decoder: ConfigDecoder[A, B],
    show: Show[B]
  ): ConfigDecoder[A, Secret[B]] =
    decoder.redacted.map(Secret(_))

  /**
    * Returns a new [[ConfigDecoder]] which decodes values
    * using the specified function, with access to the key.
    *
    * If the decode function does not need access to the key,
    * then we can use [[ConfigDecoder.lift]] instead.
    *
    * @group Create
    */
  final def instance[A, B](
    decode: (Option[ConfigKey], A) => Either[ConfigError, B]
  ): ConfigDecoder[A, B] = {
    val _decode = decode
    new ConfigDecoder[A, B] {
      override final def decode(key: Option[ConfigKey], value: A): Either[ConfigError, B] =
        _decode(key, value)

      override final def toString: String =
        "ConfigDecoder$" + System.identityHashCode(this)
    }
  }

  /**
    * @group Decoders
    */
  implicit final def stringIntConfigDecoder: ConfigDecoder[String, Int] =
    ConfigCodec.stringIntConfigCodec

  /**
    * Returns a new [[ConfigDecoder]] which decodes values
    * using the specified function.
    *
    * If the decode function needs access to the key, then
    * we can use [[ConfigDecoder.instance]] instead.
    *
    * @group Create
    */
  final def lift[A, B](decode: A => Either[ConfigError, B]): ConfigDecoder[A, B] =
    ConfigDecoder.instance((_, value) => decode(value))

  /**
    * @group Decoders
    */
  implicit final def stringLongConfigDecoder: ConfigDecoder[String, Long] =
    ConfigCodec.stringLongConfigCodec

  /**
    * @group Decoders
    */
  implicit final def stringShortConfigDecoder: ConfigDecoder[String, Short] =
    ConfigCodec.stringShortConfigCodec

  /**
    * @group Instances
    */
  implicit final def configDecoderContravariant[B]: Contravariant[ConfigDecoder[*, B]] =
    new Contravariant[ConfigDecoder[*, B]] {
      override final def contramap[A, C](decoder: ConfigDecoder[A, B])(
        f: C => A
      ): ConfigDecoder[C, B] =
        decoder.contramap(f)
    }

  /**
    * @group Instances
    */
  implicit final def configDecoderMonadError[A]: MonadError[ConfigDecoder[A, *], ConfigError] =
    new MonadError[ConfigDecoder[A, *], ConfigError] {
      override final def flatMap[B, C](
        decoder: ConfigDecoder[A, B]
      )(f: B => ConfigDecoder[A, C]): ConfigDecoder[A, C] =
        decoder.flatMap(f)

      override final def map[B, C](decoder: ConfigDecoder[A, B])(f: B => C): ConfigDecoder[A, C] =
        decoder.map(f)

      override final def pure[B](b: B): ConfigDecoder[A, B] =
        ConfigDecoder.lift(_ => Right(b))

      override final def handleErrorWith[B](
        decoder: ConfigDecoder[A, B]
      )(f: ConfigError => ConfigDecoder[A, B]): ConfigDecoder[A, B] =
        ConfigDecoder.instance { (key, value) =>
          decoder.decode(key, value).handleErrorWith { error => f(error).decode(key, value) }
        }

      override final def raiseError[B](error: ConfigError): ConfigDecoder[A, B] =
        ConfigDecoder.lift(_ => Left(error))

      override final def tailRecM[B, C](initial: B)(
        f: B => ConfigDecoder[A, Either[B, C]]
      ): ConfigDecoder[A, C] =
        ConfigDecoder.instance { (key, value) =>
          @tailrec def go(decoder: ConfigDecoder[A, Either[B, C]]): Either[ConfigError, C] =
            decoder.decode(key, value) match {
              case left @ Left(_)          => left.asInstanceOf[Either[ConfigError, C]]
              case Right(right @ Right(_)) => right.asInstanceOf[Either[ConfigError, C]]
              case Right(Left(b))          => go(f(b))
            }

          go(f(initial))
        }
    }

  private[ciris] final def withMetadata[A, B](typeName: Option[String], secret: Boolean)(
    decoder: ConfigDecoder[A, B]
  ): ConfigDecoder[A, B] = {
    val _typeName = typeName
    val _secret = secret
    new ConfigDecoder[A, B] {
      override final def decode(key: Option[ConfigKey], value: A): Either[ConfigError, B] =
        decoder.decode(key, value)

      override private[ciris] final def typeName: Option[String] =
        _typeName

      override private[ciris] final def secret: Boolean =
        _secret

      override final def toString: String =
        "ConfigDecoder$" + System.identityHashCode(this)
    }
  }

  private[ciris] final def withTypeName[A, B](typeName: Option[String])(
    decoder: ConfigDecoder[A, B]
  ): ConfigDecoder[A, B] =
    withMetadata(typeName, decoder.secret)(decoder)

  private[ciris] final case class Base64(value: String)

  private[ciris] object Base64 {
    implicit def base64ConfigDecoder[A](
      implicit decoder: ConfigDecoder[String, A]
    ): ConfigDecoder[Base64, A] =
      decoder match {
        case codec: ConfigCodec[String, A] =>
          codec.contramap[Base64](_.value).withEncoder(value => Base64(codec.encode(value)))
        case _ =>
          decoder.contramap(_.value)
      }

    private val whitespace: Pattern = Pattern.compile("\\s+")

    implicit val stringBase64ConfigDecoder: ConfigDecoder[String, Base64] =
      decodeBase64.withEncoder(encodeBase64)

    private def decodeBase64: ConfigDecoder[String, Base64] =
      ConfigDecoder.withTypeName(Some("Base64")) {
        ConfigDecoder[String].mapEither { case (key, value) =>
          def error(trailing: String): ConfigError =
            ConfigError(key match {
              case Some(key) => s"Unable to base64 decode ${key.description}$trailing"
              case None      => s"Unable to base64 decode$trailing"
            })

          try {
            val trimmed = whitespace.matcher(value).replaceAll("")
            val decoded = java.util.Base64.getDecoder.decode(trimmed)
            val utf8 =
              StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            Right(Base64(utf8.decode(ByteBuffer.wrap(decoded)).toString))
          } catch {
            case _: CharacterCodingException =>
              Left(error(": decoded value is not valid UTF-8"))
            case e if NonFatal(e) =>
              Left(error(""))
          }
        }
      }

    private def encodeBase64(base64: Base64): String =
      java.util.Base64.getEncoder.encodeToString(base64.value.getBytes(StandardCharsets.UTF_8))
  }
}

/**
  * Decodes configuration values from a first type to a second type,
  * and encodes values from the second type back to the first type.
  */
sealed abstract class ConfigCodec[A, B] extends ConfigDecoder[A, B] {

  /**
    * Encodes the specified value back to the first type.
    */
  def encode(value: B): A

  /**
    * Returns a new [[ConfigCodec]] which applies the specified
    * function on decoded values, and the inverse when encoding.
    */
  final def imap[C](f: B => C)(g: C => B): ConfigCodec[A, C] =
    map(f).withEncoder(c => encode(g(c)))

  /**
    * Returns a new [[ConfigCodec]] like [[ConfigDecoder#mapEither]],
    * with the inverse function used when encoding.
    */
  final def imapEither[C](f: (Option[ConfigKey], B) => Either[ConfigError, C])(
    g: C => B
  ): ConfigCodec[A, C] =
    mapEither(f).withEncoder(c => encode(g(c)))

  /**
    * Returns a new [[ConfigCodec]] like [[ConfigDecoder#mapOption]],
    * with the inverse function used when encoding.
    */
  final def imapOption[C](typeName: String)(f: B => Option[C])(g: C => B)(
    implicit show: Show[B]
  ): ConfigCodec[A, C] =
    mapOption(typeName)(f).withEncoder(c => encode(g(c)))
}

/**
  * @groupname Create Creating Instances
  * @groupprio Create 0
  *
  * @groupname Codecs Codec Instances
  * @groupprio Codecs 1
  *
  * @groupname Instances Type Class Instances
  * @groupprio Instances 2
  */
object ConfigCodec {

  /**
    * Returns a new [[ConfigCodec]] for the specified type
    * without performing any kind of decoding or encoding.
    *
    * @group Create
    */
  final def identity[A]: ConfigCodec[A, A] =
    identityConfigCodec

  /**
    * Returns a new [[ConfigCodec]] for the specified type
    * without performing any kind of decoding or encoding.
    * Alias for the [[ConfigCodec.identity]] function.
    *
    * @group Create
    */
  final def apply[A]: ConfigCodec[A, A] =
    identity

  /**
    * Returns a [[ConfigCodec]] instance between the two
    * specified types if an instance is available.
    *
    * @group Create
    */
  final def apply[A, B](implicit codec: ConfigCodec[A, B]): ConfigCodec[A, B] =
    codec

  /**
    * @group Codecs
    */
  implicit final val stringBigDecimalConfigCodec: ConfigCodec[String, BigDecimal] =
    ConfigCodec[String].imapOption("BigDecimal") { s =>
      try {
        Some(BigDecimal(s))
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringBigIntConfigCodec: ConfigCodec[String, BigInt] =
    ConfigCodec[String].imapOption("BigInt") { s =>
      try {
        Some(BigInt(s))
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringBooleanConfigCodec: ConfigCodec[String, Boolean] =
    ConfigCodec[String].imapOption("Boolean") { s =>
      if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes") || s.equalsIgnoreCase("on"))
        Some(true)
      else if (s.equalsIgnoreCase("false") || s.equalsIgnoreCase("no") || s.equalsIgnoreCase("off"))
        Some(false)
      else
        None
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringByteConfigCodec: ConfigCodec[String, Byte] =
    ConfigCodec[String].imapOption("Byte") { s =>
      try {
        Some(s.toByte)
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringCharConfigCodec: ConfigCodec[String, Char] =
    ConfigCodec[String]
      .collect("Char") { case s if s.length == 1 => s.charAt(0) }
      .withEncoder(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringDoubleConfigCodec: ConfigCodec[String, Double] =
    ConfigCodec[String].imapOption("Double") { s =>
      try {
        Some {
          if (s.lastOption.exists(_ == '%')) {
            s.init.toDouble / 100d
          } else {
            s.toDouble
          }
        }
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringDurationConfigCodec: ConfigCodec[String, Duration] =
    ConfigCodec[String].imapOption("Duration") { s =>
      try {
        Some(Duration(s))
      } catch {
        case _: IllegalArgumentException =>
          None
      }
    } {
      case Duration.Inf      => "Inf"
      case Duration.MinusInf => "MinusInf"
      case duration          => duration.toString
    }

  /**
    * @group Codecs
    */
  implicit final val stringFiniteDurationConfigCodec: ConfigCodec[String, FiniteDuration] =
    ConfigCodec[String, Duration]
      .collect("FiniteDuration") { case finite: FiniteDuration => finite }
      .withEncoder(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringFloatConfigCodec: ConfigCodec[String, Float] =
    ConfigCodec[String].imapOption("Float") { s =>
      try {
        Some {
          if (s.lastOption.exists(_ == '%')) {
            s.init.toFloat / 100f
          } else {
            s.toFloat
          }
        }
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final def identityConfigCodec[A]: ConfigCodec[A, A] =
    ConfigCodec.lift[A, A](_.asRight)(a => a)

  /**
    * Returns a new [[ConfigCodec]] which decodes values using the
    * first function, with access to the key, and encodes values
    * using the second function.
    *
    * @group Create
    */
  final def instance[A, B](decode: (Option[ConfigKey], A) => Either[ConfigError, B])(
    encode: B => A
  ): ConfigCodec[A, B] =
    ConfigDecoder.instance(decode).withEncoder(encode)

  /**
    * @group Codecs
    */
  implicit final val stringIntConfigCodec: ConfigCodec[String, Int] =
    ConfigCodec[String].imapOption("Int") { s =>
      try {
        Some(s.toInt)
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * Returns a new [[ConfigCodec]] which decodes values using
    * the first function, and encodes values using the second.
    *
    * @group Create
    */
  final def lift[A, B](decode: A => Either[ConfigError, B])(encode: B => A): ConfigCodec[A, B] =
    ConfigDecoder.lift(decode).withEncoder(encode)

  /**
    * @group Codecs
    */
  implicit final val stringLongConfigCodec: ConfigCodec[String, Long] =
    ConfigCodec[String].imapOption("Long") { s =>
      try {
        Some(s.toLong)
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Codecs
    */
  implicit final val stringShortConfigCodec: ConfigCodec[String, Short] =
    ConfigCodec[String].imapOption("Short") { s =>
      try {
        Some(s.toShort)
      } catch {
        case _: NumberFormatException =>
          None
      }
    }(_.toString)

  /**
    * @group Instances
    */
  implicit final def configCodecInvariant[A]: Invariant[ConfigCodec[A, *]] =
    new Invariant[ConfigCodec[A, *]] {
      override final def imap[B, C](codec: ConfigCodec[A, B])(f: B => C)(
        g: C => B
      ): ConfigCodec[A, C] =
        codec.imap(f)(g)
    }
}
