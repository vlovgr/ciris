/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import ciris.ConfigDefault.ConfigDefaultImpl

/**
  * Field of a configuration, which is loaded from one of the keys.
  */
sealed abstract class ConfigField {

  /**
    * Returns the keys in the order they are tried.
    */
  def keys: List[ConfigKey]

  /**
    * Returns the description of the field, if any.
    */
  def description: Option[String]

  /**
    * Returns the name of the type the field is decoded to, if known.
    */
  def typeName: Option[String]

  /**
    * Returns the defaults, where later defaults are
    * used instead of earlier ones when they apply.
    */
  def defaults: List[ConfigDefault]

  /**
    * Returns `true` if the field has defaults,
    * so it can be missing; otherwise `false`.
    */
  final def optional: Boolean =
    defaults.nonEmpty

  /**
    * Returns `true` if the field might contain
    * sensitive details; otherwise `false`.
    */
  def secret: Boolean

  /**
    * Returns the conditions which all have to
    * hold for the field to be used.
    */
  def conditions: List[ConfigCondition]

  /**
    * Returns `true` if the field is part of a combination
    * of values used as an alternative with `or` or `alt`,
    * when there is no default for the alternatives.
    */
  private[ciris] def combinedAlternative: Boolean
}

private[ciris] object ConfigField {
  final case class ConfigFieldImpl(
    keys: List[ConfigKey],
    description: Option[String],
    typeName: Option[String],
    defaults: List[ConfigDefaultImpl],
    secret: Boolean,
    conditions: List[ConfigCondition],
    combinedAlternative: Boolean
  ) extends ConfigField {
    override final def toString: String = {
      val described = description.map(text => s"description = $text").toList
      val decoded = typeName.map(name => s"type = $name").toList
      val default =
        defaults.flatMap { default =>
          if (default.redacted) List("default redacted")
          else default.value.map(value => s"default = $value").toList
        }
      val required = if (optional) Nil else List("required")
      val sensitive = if (secret) List("secret") else Nil
      val when = conditions.map(condition => s"when ${condition.description}")
      val parts =
        keys.map(_.description).mkString(" or ") ::
          described ++ decoded ++ default ++ required ++ sensitive ++ when
      parts.mkString("ConfigField(", ", ", ")")
    }
  }
}
