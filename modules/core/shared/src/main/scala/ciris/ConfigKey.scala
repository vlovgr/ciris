/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.{Eq, Show}

/**
  * Provides a description of a key used for loading configuration values.
  *
  * @example {{{
  * scala> val apiKey = ConfigKey.env("API_KEY")
  * apiKey: ConfigKey = ConfigKey(environment variable API_KEY)
  *
  * scala> apiKey.description
  * res0: String = environment variable API_KEY
  * }}}
  */
sealed abstract class ConfigKey {

  /**
    * Returns a description of a key used for loading
    * configuration values.
    */
  def description: String

  override final def hashCode: Int =
    description.hashCode

  override final def equals(that: Any): Boolean =
    that match {
      case key: ConfigKey => ConfigKey.configKeyEq.eqv(this, key)
      case _              => false
    }

  override final def toString: String =
    s"ConfigKey($description)"
}

/**
  * @groupname Create Creating Instances
  * @groupprio Create 0
  *
  * @groupname Instances Type Class Instances
  * @groupprio Instances 1
  */
object ConfigKey extends ConfigKeyRuntimePlatform {

  /**
    * Returns a new [[ConfigKey]] with the specified description.
    *
    * @group Create
    */
  final def apply(description: => String): ConfigKey = {
    def _description = description
    new ConfigKey {
      override final def description: String =
        _description
    }
  }

  /**
    * Returns a new [[ConfigKey]] for the specified environment variable.
    *
    * @example {{{
    * scala> val apiKey = ConfigKey.env("API_KEY")
    * apiKey: ConfigKey = ConfigKey(environment variable API_KEY)
    *
    * scala> apiKey.description
    * res0: String = environment variable API_KEY
    * }}}
    *
    * @group Create
    */
  final def env(name: String): ConfigKey =
    new EnvKey(name)

  /**
    * Returns a new [[ConfigKey]] described by a
    * prefix and the name, separated by a space.
    *
    * @group Create
    */
  final def named(prefix: String, name: String): ConfigKey =
    named(prefix, name, "")

  /**
    * Returns a new [[ConfigKey]] described by a prefix,
    * the name and a suffix, each separated by a space.
    *
    * @group Create
    */
  final def named(prefix: String, name: String, suffix: String): ConfigKey =
    new NamedKey(prefix, name, suffix)

  /**
    * Returns a new [[ConfigKey]] for the specified system property.
    *
    * @example {{{
    * scala> val apiKey = ConfigKey.prop("api.key")
    * apiKey: ConfigKey = ConfigKey(system property api.key)
    *
    * scala> apiKey.description
    * res0: String = system property api.key
    * }}}
    *
    * @group Create
    */
  final def prop(name: String): ConfigKey =
    new PropKey(name)

  /**
    * Returns the description for the specified [[ConfigKey]].
    *
    * This function enables pattern matching on [[ConfigKey]]s.
    *
    * @example {{{
    * scala> val apiKey = ConfigKey.env("API_KEY")
    * apiKey: ConfigKey = ConfigKey(environment variable API_KEY)
    *
    * scala> apiKey match { case ConfigKey(description) => description }
    * res0: String = environment variable API_KEY
    * }}}
    *
    * @group Create
    */
  final def unapply(key: ConfigKey): Some[String] =
    Some(key.description)

  /**
    * @group Instances
    */
  implicit final val configKeyEq: Eq[ConfigKey] =
    Eq.by(_.description)

  /**
    * @group Instances
    */
  implicit final val configKeyShow: Show[ConfigKey] =
    Show.fromToString

  /**
    * Extracts the name of keys created using `env`.
    *
    * @group Create
    */
  object Env {
    final def unapply(key: ConfigKey): Option[String] =
      key match {
        case key: EnvKey => Some(key.name)
        case _           => None
      }
  }

  /**
    * Extracts the prefix, name and suffix of keys
    * created using `named`, `env` or `prop`.
    *
    * @group Create
    */
  object Named {
    final def unapply(key: ConfigKey): Option[(String, String, String)] =
      key match {
        case key: NamedKey => Some((key.prefix, key.name, key.suffix))
        case _             => None
      }
  }

  /**
    * Extracts the name of keys created using `prop`.
    *
    * @group Create
    */
  object Prop {
    final def unapply(key: ConfigKey): Option[String] =
      key match {
        case key: PropKey => Some(key.name)
        case _            => None
      }
  }

  private sealed class NamedKey(val prefix: String, val name: String, val suffix: String)
      extends ConfigKey {
    override final def description: String = {
      val before = if (prefix.isEmpty) "" else s"$prefix "
      val after = if (suffix.isEmpty) "" else s" $suffix"
      s"$before$name$after"
    }
  }

  private final class EnvKey(variable: String)
      extends NamedKey("environment variable", variable, "")

  private final class PropKey(property: String) extends NamedKey("system property", property, "")
}
