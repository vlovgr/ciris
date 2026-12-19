/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Applicative
import cats.Apply
import cats.Eval
import cats.FlatMap
import cats.Monad
import cats.NonEmptyParallel
import cats.Parallel
import cats.Show
import cats.arrow.FunctionK
import cats.effect.kernel.Async
import cats.effect.kernel.Resource
import cats.syntax.all._
import ciris.ConfigDecoder.Base64
import ciris.ConfigEntry.Default
import ciris.ConfigEntry.Failed
import ciris.ConfigEntry.Loaded

/**
  * Represents a configuration value or a composition of multiple values.
  *
  * If a configuration value is missing, we can use [[ConfigValue#or]] to
  * try and load the value from elsewhere. [[ConfigValue#default]] can be
  * used to set a default value if all other values are missing. If the
  * value is optional, [[ConfigValue#option]] can be used to default
  * to `None` if all values are missing.
  *
  * Values can be converted to a different type using [[ConfigValue#as]].
  * If the value might contain sensitive details, [[ConfigValue#secret]]
  * can be used to redact sensitive details from error messages while
  * also wrapping the value in [[Secret]], preventing the value from
  * being shown.
  *
  * Sometimes, we first need to load a configuration value to determine
  * how to continue loading the remaining values. In such cases, it's
  * suitable to use [[ConfigValue#cases]] or [[ConfigValue#ifS]], or
  * [[ConfigValue#flatMap]] when the possible values are not known.
  * When loading values in sequence, errors are not accumulated,
  * and so only the first error will be available.
  *
  * Parallel composition lets us achieve error accumulation. Functions
  * like `parMapN` and `parTupled` on tuples of [[ConfigValue]]s loads
  * several values while also accumulating errors. It is often helpful
  * to see all errors when loading configurations, so prefer options
  * which accumulate errors.
  *
  * Configuration values can be loaded using [[ConfigValue#load]], which
  * loads the value using a specified effect type. If a [[ConfigValue]]
  * contains `Resource`s for loading the configuration, there is also
  * the option to return a `Resource` with [[ConfigValue#resource]].
  *
  * @example {{{
  * scala> import cats.effect.IO
  * import cats.effect.IO
  *
  * scala> import cats.effect.unsafe.implicits.global
  * import cats.effect.unsafe.implicits.global
  *
  * scala> import cats.syntax.all._
  * import cats.syntax.all._
  *
  * scala> case class Config(maxRetries: Int, apiKey: Option[Secret[String]])
  * class Config
  *
  * scala> val maxRetries = env("MAX_RETRIES").or(prop("max.retries")).as[Int].default(5)
  * val maxRetries: ConfigValue[[x]Effect[x],Int] = ConfigValue$$88354410
  *
  * scala> val apiKey = env("API_KEY").or(prop("api.key")).secret.option
  * val apiKey: ConfigValue[[x]Effect[x],Option[Secret[String]]] = ConfigValue$$2109306667
  *
  * scala> val config = (maxRetries, apiKey).parMapN(Config(_, _))
  * val config: ConfigValue[[x]Effect[x],Config] = ConfigValue$$1463229407
  *
  * scala> config.load[IO].unsafeRunSync()
  * res0: Config = Config(5,None)
  * }}}
  */
sealed abstract class ConfigValue[+F[_], A] {
  private[this] final val self: ConfigValue[F, A] = this

  /**
    * Returns a new [[ConfigValue]] which uses the specified
    * configuration if the value is missing.
    *
    * If the value is a compound value, an attempt to use
    * the specified configuration will be attempted if
    * all of its parts are either missing or successful.
    *
    * If the value is a default value, an attempt is made to
    * use the specified configuration, and if that is also
    * missing, the default value remains. If that is a compound
    * value, the default value only remains if all of its parts
    * are either missing or successful.
    *
    * Defaults in the specified configuration will override
    * any previous defaults.
    *
    * Errors from both the value and the specified configuration
    * are accumulated.
    */
  final def alt[G[x] >: F[x]](value: => ConfigValue[G, A]): ConfigValue[G, A] =
    new ConfigValue[G, A] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[A]] =
        self.to[H].flatMap {
          case Default(error, a) =>
            value.to[H].map {
              case Failed(nextError) if nextError.isNonFatal => Default(error.or(nextError), a)
              case Failed(nextError)                         => Failed(error.or(nextError))
              case Default(nextError, b)                     => Default(error.or(nextError), b)
              case Loaded(nextError, key, b)                 => Loaded(error.or(nextError), key, b)
            }

          case Failed(error) if error.isNonFatal =>
            value.to[H].map {
              case Failed(nextError)         => Failed(error.or(nextError))
              case Default(nextError, b)     => Default(error.or(nextError), b)
              case Loaded(nextError, key, b) => Loaded(error.or(nextError), key, b)
            }

          case failed @ Failed(_) =>
            Resource.pure(failed)

          case loaded @ Loaded(_, _, _) =>
            Resource.pure(loaded)
        }

      override private[ciris] final def node: ConfigNode =
        ConfigNode.alt(self.node, value.node)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which attempts to decode the
    * value to the specified type.
    */
  final def as[B](implicit decoder: ConfigDecoder[A, B]): ConfigValue[F, B] =
    transformWith(ConfigNode.As(decoder, self.node)) {
      case Default(error, a) =>
        decoder.decode(None, a) match {
          case Right(b)          => Default(error, b)
          case Left(decodeError) => Failed(error.or(decodeError))
        }

      case failed @ Failed(_) =>
        failed

      case Loaded(error, key, a) =>
        decoder.decode(key, a) match {
          case Right(b)          => Loaded(error, key, b)
          case Left(decodeError) => Failed(error.or(decodeError))
        }
    }

  /**
    * Returns an effect of the specified type which attempts
    * to load the configuration value.
    *
    * Note that if the [[ConfigValue]] contains any resources,
    * from using [[ConfigValue.resource]], these will be used
    * (acquired and released) as part of the returned effect.
    * If this behaviour is not desired, we can instead use
    * [[ConfigValue#resource]] to return a `Resource`.
    */
  final def attempt[G[x] >: F[x]](implicit G: Async[G]): G[Either[ConfigError, A]] =
    to[G].use { result =>
      G.pure(result match {
        case Default(_, a)   => Right(a)
        case Failed(error)   => Left(error)
        case Loaded(_, _, a) => Right(a)
      })
    }

  /**
    * Returns a new [[ConfigValue]] which base64 decodes the value.
    *
    * The value has to be String-like in the sense that we can decode
    * it to String and then back again after base64 decoding. This is
    * the case for both `String` and `Secret[String]`, for example.
    *
    * The base64 decoded bytes have to be valid UTF-8. If they are
    * not, for example when the value is binary data like a key,
    * decoding fails with an error instead.
    */
  final def base64(
    implicit decoderString: ConfigDecoder[A, String],
    decoderA: ConfigDecoder[String, A]
  ): ConfigValue[F, A] =
    self.as[String].as[Base64].as[A]

  /**
    * Returns a new [[ConfigValue]] which loads the configuration
    * returned by the specified function for the value.
    *
    * Loading works like [[ConfigValue#flatMap]], except the
    * configurations for the specified values are known
    * without loading the value.
    */
  final def cases[G[x] >: F[x], B](values: Iterable[A])(
    f: A => ConfigValue[G, B]
  ): ConfigValue[G, B] =
    ConfigValue.withNode(ConfigNode.Cases(self.node, values.toList.map(a => (a, f(a).node)))) {
      self.flatMap(f)
    }

  /**
    * Returns the same [[ConfigValue]] but lifted to the
    * specified effect type.
    */
  final def covary[G[x] >: F[x]]: ConfigValue[G, A] =
    self

  /**
    * Returns a new [[ConfigValue]] which uses the specified default
    * if the value is missing.
    *
    * If a previous default value has been specified, a later default
    * will override the earlier. If a default value is specified for
    * a composition of values, the default will be used in case all
    * values are either missing or are default values themselves.
    *
    * Using `.default(a)` is equivalent to using `.or(default(a))`.
    */
  final def default(value: => A): ConfigValue[F, A] =
    transformWith(ConfigNode.Default(value, self.node)) {
      case Default(error, _)                => Default(error, value)
      case Failed(error) if error.isMissing => Default(error, value)
      case failed @ Failed(_)               => failed
      case loaded @ Loaded(_, _, _)         => loaded
    }

  /**
    * Returns a new [[ConfigValue]] with the specified
    * description for fields without a description.
    */
  final def describe(description: String): ConfigValue[F, A] =
    ConfigValue.withNode(ConfigNode.Described(description, self.node))(self)

  /**
    * Alias for `evalMap(f).flatten`.
    */
  final def evalFlatMap[G[x] >: F[x], B](f: A => G[ConfigValue[G, B]]): ConfigValue[G, B] =
    evalMap(f).flatten

  /**
    * Returns a new [[ConfigValue]] which applies the
    * specified effectful function on the value.
    */
  final def evalMap[G[x] >: F[x], B](f: A => G[B]): ConfigValue[G, B] =
    new ConfigValue[G, B] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[B]] =
        self.to[H].evalMap(_.traverse[H, B](f))

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Mapped(self.node)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which applies the specified effectful
    * function on the value, with an inverse for describing defaults.
    */
  final def evalImap[G[x] >: F[x], B](f: A => G[B])(g: B => A): ConfigValue[G, B] =
    ConfigValue.withNode(ConfigNode.imap(g, self.node))(evalMap(f))

  /**
    * Return a new [[ConfigValue]] which applies the specified effectful function on the value, and discards the result
    */
  final def evalTap[G[x] >: F[x], B](f: A => G[B]): ConfigValue[G, A] =
    new ConfigValue[G, A] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[A]] =
        self.to[H].evalTap {
          case Default(_, a)   => H.void(f(a))
          case Failed(_)       => H.unit
          case Loaded(_, _, a) => H.void(f(a))
        }

      override private[ciris] final def node: ConfigNode =
        self.node

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Return a new [[ConfigValue]] which applies the specified effectful function on the value or error, and discards the result
    */
  final def evalAttemptTap[G[x] >: F[x], B](f: Either[ConfigError, A] => G[B]): ConfigValue[G, A] =
    new ConfigValue[G, A] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[A]] =
        self.to[H].evalTap[B] {
          case Default(_, a)   => f(a.asRight[ConfigError])
          case Failed(error)   => f(error.asLeft[A])
          case Loaded(_, _, a) => f(a.asRight[ConfigError])
        }

      override private[ciris] final def node: ConfigNode =
        self.node

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns the fields of the configuration, which
    * are known without loading the configuration.
    */
  final def fields: ConfigFields =
    ConfigFields.fromNode(node)

  /**
    * Returns a new [[ConfigValue]] which loads the specified
    * configuration using the value.
    */
  final def flatMap[G[x] >: F[x], B](f: A => ConfigValue[G, B]): ConfigValue[G, B] =
    new ConfigValue[G, B] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[B]] =
        self.to[H].flatMap {
          case Default(ConfigError.Empty, a) =>
            f(a).to[H]

          case Default(e1, a) =>
            f(a).to[H].map {
              case Default(e2, b)     => Default(e1.and(e2), b)
              case failed @ Failed(_) => failed
              case Loaded(e2, _, b)   => Loaded(e2, None, b)
            }

          case failed @ Failed(_) =>
            Resource.eval(H.pure(failed))

          case Loaded(e1, key, a) =>
            f(a).to[H].map {
              case Default(ConfigError.Empty, b) => Loaded(e1, key, b)
              case Default(_, b)                 => Loaded(e1, None, b)
              case Failed(e2)                    => ConfigEntry.failed(ConfigError.Loaded.and(e2))
              case Loaded(_, _, b)               => ConfigEntry.loaded(None, b)
            }
        }

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Dynamic(self.node)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which loads `ifTrue` if
    * the value is `true`, and otherwise `ifFalse`.
    *
    * Loading works like [[ConfigValue#flatMap]], except both
    * configurations are known without loading the value.
    */
  final def ifS[G[x] >: F[x], B](ifTrue: => ConfigValue[G, B], ifFalse: => ConfigValue[G, B])(
    implicit ev: A <:< Boolean
  ): ConfigValue[G, B] =
    ConfigValue.withNode(
      ConfigNode.Cases(self.node, List((true, ifTrue.node), (false, ifFalse.node)))
    ) {
      self.flatMap[G, B](a => if (ev(a)) ifTrue else ifFalse)
    }

  /**
    * Returns a new [[ConfigValue]] which applies the specified
    * function on the value, with an inverse for describing defaults.
    */
  final def imap[B](f: A => B)(g: B => A): ConfigValue[F, B] =
    transformWith(ConfigNode.imap(g, self.node))(_.map(f))

  /**
    * Returns an effect of the specified type which loads
    * the configuration value.
    *
    * Note that if the [[ConfigValue]] contains any resources,
    * from using [[ConfigValue.resource]], these will be used
    * (acquired and released) as part of the returned effect.
    * If this behaviour is not desired, we can instead use
    * [[ConfigValue#resource]] to return a `Resource`.
    */
  final def load[G[x] >: F[x]](implicit G: Async[G]): G[A] =
    to[G].use {
      case Default(_, a)   => G.pure(a)
      case Failed(error)   => G.raiseError(error.throwable)
      case Loaded(_, _, a) => G.pure(a)
    }

  /**
    * Returns a new [[ConfigValue]] which applies the
    * specified function on the value.
    */
  final def map[B](f: A => B): ConfigValue[F, B] =
    transform(_.map(f))

  /**
    * Returns a new [[ConfigValue]] which uses `None` as the
    * default if the value is missing.
    *
    * Using `.option` is equivalent to using `.map(_.some).default(None)`.
    */
  final def option: ConfigValue[F, Option[A]] =
    transformWith(ConfigNode.Optional(self.node)) {
      case Default(error, _)                => Default(error, None)
      case Failed(error) if error.isMissing => Default(error, None)
      case failed @ Failed(_)               => failed
      case Loaded(error, key, a)            => Loaded(error, key, Some(a))
    }

  /**
    * Returns a new [[ConfigValue]] which uses the specified
    * configuration if the value is missing.
    *
    * If the value is a compound value, an attempt to use
    * the specified configuration will only be attempted if
    * all of its parts are missing.
    *
    * If the value is a default value, an attempt is made to
    * use the specified configuration, and if that is also
    * missing, the default value remains. If that is a compound
    * value, the default value only remains if all of its parts
    * are missing.
    *
    * Defaults in the specified configuration will override
    * any previous defaults.
    *
    * Errors from both the value and the specified configuration
    * are accumulated.
    */
  final def or[G[x] >: F[x]](value: => ConfigValue[G, A]): ConfigValue[G, A] =
    new ConfigValue[G, A] {
      override final def to[H[x] >: G[x]](implicit H: Async[H]): Resource[H, ConfigEntry[A]] =
        self.to[H].flatMap {
          case Default(error, a) =>
            value.to[H].map {
              case Failed(nextError) if nextError.isMissing => Default(error.or(nextError), a)
              case Failed(nextError)                        => Failed(error.or(nextError))
              case Default(nextError, b)                    => Default(error.or(nextError), b)
              case Loaded(nextError, key, b)                => Loaded(error.or(nextError), key, b)
            }

          case Failed(error) if error.isMissing =>
            value.to[H].map {
              case Failed(nextError)         => Failed(error.or(nextError))
              case Default(nextError, b)     => Default(error.or(nextError), b)
              case Loaded(nextError, key, b) => Loaded(error.or(nextError), key, b)
            }

          case failed @ Failed(_) =>
            Resource.pure(failed)

          case loaded @ Loaded(_, _, _) =>
            Resource.pure(loaded)
        }

      override private[ciris] final def node: ConfigNode =
        ConfigNode.or(self.node, value.node)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] with sensitive
    * details redacted from error messages.
    *
    * Using `.redacted` is equivalent to using
    * `.secret.map(_.value)`, except without
    * requiring a `Show` instance.
    */
  final def redacted: ConfigValue[F, A] =
    transformWith(ConfigNode.Secret(self.node))(_.mapError(_.redacted))

  /**
    * Returns a `Resource` with the specified effect
    * type which loads the configuration value.
    */
  final def resource[G[x] >: F[x]](implicit G: Async[G]): Resource[G, A] =
    to[G].evalMap[A] {
      case Default(_, a)   => G.pure(a)
      case Failed(error)   => G.raiseError(error.throwable)
      case Loaded(_, _, a) => G.pure(a)
    }

  /**
    * Returns a new [[ConfigValue]] which treats the value
    * like it might contain sensitive details.
    *
    * Sensitive details are redacted from error messages.
    * The value is wrapped in [[Secret]], which prevents
    * the value from being shown.
    *
    * Using `.secret` is equivalent to using
    * `.redacted.map(Secret(_))`.
    */
  final def secret(implicit show: Show[A]): ConfigValue[F, Secret[A]] =
    transformWith(ConfigNode.Secret(self.node)) {
      case Default(error, a)     => Default(error.redacted, Secret(a)(show))
      case Failed(error)         => Failed(error.redacted)
      case Loaded(error, key, a) => Loaded(error.redacted, key, Secret(a)(show))
    }

  /**
    * Returns a new [[ConfigValue]] which uses the `Right` value,
    * or applies the function from the specified configuration
    * on the `Left` value.
    *
    * Loading works like [[ConfigValue#flatMap]], except the
    * configuration is known without loading the value.
    */
  final def select[G[x] >: F[x], B, C](ff: => ConfigValue[G, B => C])(
    implicit ev: A <:< Either[B, C]
  ): ConfigValue[G, C] =
    ConfigValue.withNode(ConfigNode.Select(self.node, ff.node)) {
      self.flatMap[G, C] { a =>
        ev(a) match {
          case Left(b)  => ff.map(_(b))
          case Right(c) => ConfigValue.default(c)
        }
      }
    }

  private[ciris] def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]]

  /**
    * Returns a static description without loading the value.
    */
  private[ciris] def node: ConfigNode

  private[ciris] final def transform[B](
    f: ConfigEntry[A] => ConfigEntry[B]
  ): ConfigValue[F, B] =
    transformWith(ConfigNode.Mapped(self.node))(f)

  private[ciris] final def transformWith[B](node: => ConfigNode)(
    f: ConfigEntry[A] => ConfigEntry[B]
  ): ConfigValue[F, B] = {
    def _node: ConfigNode = node
    new ConfigValue[F, B] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[B]] =
        self.to[G].map(f)

      override private[ciris] final def node: ConfigNode =
        _node

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }
  }

  /**
    * Returns a new [[ConfigValue]] which treats the value
    * as a secret which can only be used once.
    *
    * Sensitive details are redacted from error messages. The
    * value is wrapped in [[UseOnceSecret]] which prevents
    * multiple accesses to the secret and which nullifies
    * the secret once it has been used.
    */
  final def useOnceSecret(implicit ev: A <:< Array[Char]): ConfigValue[F, UseOnceSecret] =
    new ConfigValue[F, UseOnceSecret] {
      override final def to[G[x] >: F[x]](
        implicit G: Async[G]
      ): Resource[G, ConfigEntry[UseOnceSecret]] =
        self.redacted.to[G].evalMap(_.traverse(UseOnceSecret[G](_)))

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Secret(self.node)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which loads the specified
    * value if the value is `true`, and otherwise `None`.
    */
  final def whenS[G[x] >: F[x], B](value: => ConfigValue[G, B])(
    implicit ev: A <:< Boolean
  ): ConfigValue[G, Option[B]] =
    ifS[G, Option[B]](value.map[Option[B]](Some(_)), ConfigValue.default(Option.empty[B]))
}

/**
  * @groupname Create Creating Instances
  * @groupprio Create 0
  *
  * @groupname Instances Type Class Instances
  * @groupprio Instances 1
  *
  * @groupname Newtypes Newtypes
  * @groupprio Newtypes 2
  *
  * @groupname Syntax Syntax
  * @groupprio Syntax 3
  */
object ConfigValue extends ConfigValueTupleSyntax {

  /**
    * Returns a new [[ConfigValue]] which loads a configuration
    * value using a callback.
    *
    * @group Create
    */
  final def async[F[_], A](
    k: (Either[Throwable, ConfigValue[F, A]] => Unit) => F[Option[F[Unit]]]
  ): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource
          .eval(G.async[ConfigValue[F, A]](k(_).asInstanceOf[G[Option[G[Unit]]]]))
          .flatMap(_.to[G])

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which loads a configuration
    * value using a callback.
    *
    * @group Create
    */
  final def async_[F[_], A](
    k: (Either[Throwable, ConfigValue[F, A]] => Unit) => Unit
  ): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource.eval(G.async_(k)).flatMap(_.to[G])

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which loads the specified
    * blocking value.
    *
    * @group Create
    */
  final def blocking[F[_], A](value: => ConfigValue[F, A]): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource.eval(G.blocking(value)).flatMap(_.to[G])

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] with the specified
    * default value.
    *
    * @group Create
    */
  final def default[A](value: A): ConfigValue[Effect, A] =
    ConfigValue.pure(ConfigEntry.default(value))

  /**
    * Returns a new [[ConfigValue]] which evaluates the
    * effect for the specified value.
    *
    * @group Create
    */
  final def eval[F[_], A](value: F[ConfigValue[F, A]]): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource.eval(value).asInstanceOf[Resource[G, ConfigValue[F, A]]].flatMap(_.to[G])

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] which failed with
    * the specified error.
    *
    * @group Create
    */
  final def failed[A](error: ConfigError): ConfigValue[Effect, A] =
    ConfigValue.pure(ConfigEntry.failed(error))

  /**
    * Returns a new [[ConfigValue]] which loaded
    * successfully with the specified value.
    *
    * @group Create
    */
  final def loaded[A](key: ConfigKey, value: A): ConfigValue[Effect, A] =
    ConfigValue.pure(ConfigEntry.loaded(Some(key), value))

  /**
    * Returns a new [[ConfigValue]] which failed because
    * the value was missing.
    *
    * @group Create
    */
  final def missing[A](key: ConfigKey): ConfigValue[Effect, A] =
    ConfigValue.failed(ConfigError.Missing(key))

  /**
    * Alias for `ConfigValue.missing(ConfigKey(description))`.
    */
  final def missing[A](description: => String): ConfigValue[Effect, A] =
    ConfigValue.missing(ConfigKey(description))

  /**
    * Alias for `ConfigValue.default(value)`.
    *
    * @group Create
    */
  final def pure[A](value: A): ConfigValue[Effect, A] =
    ConfigValue.default(value)

  private[ciris] final def pure[F[_], A](entry: ConfigEntry[A]): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource.pure(entry)

      override private[ciris] final def node: ConfigNode =
        ConfigNode.fromEntry(entry)

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  /**
    * Returns a new [[ConfigValue]] for the specified resource.
    *
    * @group Create
    */
  final def resource[F[_], A](resource: Resource[F, ConfigValue[F, A]]): ConfigValue[F, A] = {
    val _resource = resource
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        _resource.asInstanceOf[Resource[G, ConfigValue[F, A]]].flatMap(_.to[G])

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }
  }

  /**
    * Returns a new [[ConfigValue]] which loads the specified
    * value, while describing it as a value for the specified
    * key, without having to load the value.
    *
    * @group Create
    */
  final def source[F[_], A](key: ConfigKey)(value: => ConfigValue[F, A]): ConfigValue[F, A] =
    withNode(ConfigNode.Key(key, None))(value)

  /**
    * Returns a new [[ConfigValue]] which loads the specified
    * value, while describing it as a value of the specified
    * type for the specified key, without loading the value.
    *
    * @group Create
    */
  final def source[F[_], A](key: ConfigKey, typeName: String)(
    value: => ConfigValue[F, A]
  ): ConfigValue[F, A] =
    withNode(ConfigNode.Key(key, Some(typeName)))(value)

  /**
    * Returns a new [[ConfigValue]] which suspends loading
    * of the specified value.
    *
    * @group Create
    */
  final def suspend[F[_], A](value: => ConfigValue[F, A]): ConfigValue[F, A] =
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        Resource.suspend(G.delay(value.to[G]))

      override private[ciris] final def node: ConfigNode =
        ConfigNode.Unknown

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }

  private[ciris] final def withNode[F[_], A](node: => ConfigNode)(
    value: => ConfigValue[F, A]
  ): ConfigValue[F, A] = {
    def _node: ConfigNode = node
    new ConfigValue[F, A] {
      override final def to[G[x] >: F[x]](implicit G: Async[G]): Resource[G, ConfigEntry[A]] =
        value.to[G]

      override private[ciris] final def node: ConfigNode =
        _node

      override final def toString: String =
        "ConfigValue$" + System.identityHashCode(this)
    }
  }

  /**
    * Returns the same instance as `configValueMonad`.
    *
    * @group Instances
    */
  final def configValueFlatMap[F[_]]: FlatMap[ConfigValue[F, *]] =
    configValueMonad

  /**
    * Returns a `Monad` where `pure` is `default`.
    *
    * @group Instances
    */
  implicit final def configValueMonad[F[_]]: Monad[ConfigValue[F, *]] =
    new Monad[ConfigValue[F, *]] {
      override final def pure[A](a: A): ConfigValue[F, A] =
        ConfigValue.pure(a)

      override final def flatMap[A, B](
        value: ConfigValue[F, A]
      )(f: A => ConfigValue[F, B]): ConfigValue[F, B] =
        value.flatMap(f)

      override final def map[A, B](
        value: ConfigValue[F, A]
      )(f: A => B): ConfigValue[F, B] =
        value.map(f)

      override final def ap[A, B](
        ff: ConfigValue[F, A => B]
      )(fa: ConfigValue[F, A]): ConfigValue[F, B] =
        withNode(ConfigNode.product(ff.node, fa.node, sequential = true))(super.ap(ff)(fa))

      override final def ap2[A, B, Z](
        ff: ConfigValue[F, (A, B) => Z]
      )(fa: ConfigValue[F, A], fb: ConfigValue[F, B]): ConfigValue[F, Z] =
        withNode(ConfigNode.Product(List(fa.node, fb.node, ff.node), sequential = true)) {
          super.ap2(ff)(fa, fb)
        }

      override final def ifM[B](
        fa: ConfigValue[F, Boolean]
      )(ifTrue: => ConfigValue[F, B], ifFalse: => ConfigValue[F, B]): ConfigValue[F, B] =
        fa.ifS(ifTrue, ifFalse)

      override final def imap[A, B](fa: ConfigValue[F, A])(f: A => B)(
        g: B => A
      ): ConfigValue[F, B] =
        fa.imap(f)(g)

      override final def map2[A, B, Z](
        fa: ConfigValue[F, A],
        fb: ConfigValue[F, B]
      )(f: (A, B) => Z): ConfigValue[F, Z] =
        withNode(ConfigNode.Mapped(ConfigNode.Tupled(fa.node, fb.node, sequential = true))) {
          super.map2(fa, fb)(f)
        }

      override final def map2Eval[A, B, Z](
        fa: ConfigValue[F, A],
        fb: Eval[ConfigValue[F, B]]
      )(f: (A, B) => Z): Eval[ConfigValue[F, Z]] =
        fb.map(map2(fa, _)(f))

      override final def product[A, B](
        fa: ConfigValue[F, A],
        fb: ConfigValue[F, B]
      ): ConfigValue[F, (A, B)] =
        withNode(ConfigNode.Tupled(fa.node, fb.node, sequential = true))(super.product(fa, fb))

      override final def productL[A, B](
        fa: ConfigValue[F, A]
      )(fb: ConfigValue[F, B]): ConfigValue[F, A] =
        withNode(ConfigNode.product(fa.node, fb.node, sequential = true))(super.productL(fa)(fb))

      override final def productR[A, B](
        fa: ConfigValue[F, A]
      )(fb: ConfigValue[F, B]): ConfigValue[F, B] =
        withNode(ConfigNode.product(fa.node, fb.node, sequential = true))(super.productR(fa)(fb))

      /**
        * Note: this is intentionally not stack safe, as the `flatMap`
        * on `ConfigValue` cannot be expressed in a tail-recursive way.
        */
      override final def tailRecM[A, B](
        a: A
      )(f: A => ConfigValue[F, Either[A, B]]): ConfigValue[F, B] =
        f(a).flatMap {
          case Left(a)  => tailRecM(a)(f)
          case Right(b) => default(b)
        }
    }

  /**
    * Returns the same instance as `configValueParApplicative`.
    *
    * @group Instances
    */
  final def configValueParApply[F[_]]: Apply[Par[F, *]] =
    configValueParApplicative

  /**
    * Returns an `Applicative` which accumulates errors,
    * where `pure` is `default`.
    *
    * @group Instances
    */
  implicit final def configValueParApplicative[F[_]]: Applicative[Par[F, *]] =
    new Applicative[Par[F, *]] {
      override final def pure[A](a: A): Par[F, A] =
        Par[F, A](ConfigValue.pure(a))

      override final def ap[A, B](pab: Par[F, A => B])(pa: Par[F, A]): Par[F, B] =
        Par {
          new ConfigValue[F, B] {
            override final def to[G[x] >: F[x]](
              implicit G: Async[G]
            ): Resource[G, ConfigEntry[B]] =
              (pab.unwrap.to[G], pa.unwrap.to[G]).parMapN {
                case (Default(e1, ab), Default(e2, a)) =>
                  Default(e1.and(e2), ab.apply(a))
                case (Default(_, _), failed @ Failed(_)) =>
                  failed
                case (Default(ConfigError.Empty, ab), Loaded(e2, key, a)) =>
                  Loaded(e2, key, ab.apply(a))
                case (Default(_, ab), Loaded(e2, _, a)) =>
                  Loaded(e2, None, ab.apply(a))

                case (failed @ Failed(_), Default(_, _)) =>
                  failed
                case (Failed(e1), Failed(e2)) =>
                  ConfigEntry.failed(e1.and(e2))
                case (Failed(e1), Loaded(_, _, _)) =>
                  ConfigEntry.failed(ConfigError.Loaded.and(e1))

                case (Loaded(e1, key, ab), Default(ConfigError.Empty, a)) =>
                  Loaded(e1, key, ab(a))
                case (Loaded(e1, _, ab), Default(_, a)) =>
                  Loaded(e1, None, ab(a))
                case (Loaded(_, _, _), Failed(e2)) =>
                  ConfigEntry.failed(ConfigError.Loaded.and(e2))
                case (Loaded(_, _, ab), Loaded(_, _, a)) =>
                  ConfigEntry.loaded(None, ab(a))
              }

            override private[ciris] final def node: ConfigNode =
              ConfigNode.product(pab.unwrap.node, pa.unwrap.node, sequential = false)

            override final def toString: String =
              "ConfigValue$" + System.identityHashCode(this)
          }
        }

      override final def imap[A, B](pa: Par[F, A])(f: A => B)(g: B => A): Par[F, B] =
        Par(pa.unwrap.imap(f)(g))

      override final def map[A, B](pa: Par[F, A])(f: A => B): Par[F, B] =
        Par(pa.unwrap.map(f))

      override final def product[A, B](fa: Par[F, A], fb: Par[F, B]): Par[F, (A, B)] =
        Par(
          withNode(ConfigNode.Tupled(fa.unwrap.node, fb.unwrap.node, sequential = false)) {
            super.product(fa, fb).unwrap
          }
        )
    }

  /**
    * Returns the same instance as `configValueParallel`.
    *
    * @group Instances
    */
  final def configValueNonEmptyParallel[G[_]]: NonEmptyParallel.Aux[ConfigValue[G, *], Par[G, *]] =
    configValueParallel

  /**
    * Returns a `Parallel` where functions like `parMapN`
    * and `parTraverse` accumulate errors.
    *
    * @group Instances
    */
  implicit final def configValueParallel[G[_]]: Parallel.Aux[ConfigValue[G, *], Par[G, *]] =
    new Parallel[ConfigValue[G, *]] {
      override final type F[A] = Par[G, A]

      override final val applicative: Applicative[Par[G, *]] =
        configValueParApplicative

      override final val monad: Monad[ConfigValue[G, *]] =
        configValueMonad

      override final val parallel: FunctionK[ConfigValue[G, *], Par[G, *]] =
        new FunctionK[ConfigValue[G, *], Par[G, *]] {
          override final def apply[A](value: ConfigValue[G, A]): Par[G, A] =
            Par(value)
        }

      override final val sequential: FunctionK[Par[G, *], ConfigValue[G, *]] =
        new FunctionK[Par[G, *], ConfigValue[G, *]] {
          override final def apply[A](par: Par[G, A]): ConfigValue[G, A] =
            par.unwrap
        }
    }

  /**
    * Newtype for parallel composition of configuration values.
    *
    * @group Newtypes
    */
  final type Par[F[_], A] = Par.Type[F, A]

  /**
    * @group Newtypes
    */
  object Par {
    type Base

    sealed trait Tag extends Any

    type Type[F[_], A] <: Base with Tag

    /**
      * Returns a [[Par]] instance for the specified [[ConfigValue]].
      */
    final def apply[F[_], A](value: ConfigValue[F, A]): Par[F, A] =
      value.asInstanceOf[Par[F, A]]

    implicit final class Ops[F[_], A] private[ciris] (
      private val par: Par[F, A]
    ) extends AnyVal {

      /**
        * Returns the underlying [[ConfigValue]] for the instance.
        */
      final def unwrap: ConfigValue[F, A] =
        par.asInstanceOf[ConfigValue[F, A]]
    }
  }
}
