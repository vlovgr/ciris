/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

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
    * Returns the default value, unless it is redacted.
    */
  def defaultValue: Option[String]

  /**
    * Returns `true` if the field has a default value
    * which is redacted; otherwise `false`.
    */
  def defaultRedacted: Boolean

  /**
    * Returns the keys which have to be missing
    * for the default value to be used.
    */
  def defaultKeys: List[ConfigKey]

  /**
    * Returns `true` if the default value is shown as it
    * would be configured; otherwise `false`, for example
    * when it is shown using `toString`.
    */
  def defaultEncoded: Boolean

  /**
    * Returns `true` if the field has a default value
    * or is optional; otherwise `false`.
    */
  def optional: Boolean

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
    * Returns the conditions for when the default value
    * is used, if not all default keys have to be missing.
    */
  private[ciris] def defaultConditions: List[ConfigCondition]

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
    defaultValue: Option[String],
    defaultRedacted: Boolean,
    defaultKeys: List[ConfigKey],
    defaultConditions: List[ConfigCondition],
    defaultEncoded: Boolean,
    optional: Boolean,
    secret: Boolean,
    conditions: List[ConfigCondition],
    combinedAlternative: Boolean
  ) extends ConfigField {
    override final def toString: String = {
      val described = description.map(text => s"description = $text").toList
      val decoded = typeName.map(name => s"type = $name").toList
      val default =
        if (defaultRedacted) List("default redacted")
        else defaultValue.map(value => s"default = $value").toList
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
