/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

/**
  * Default of a field, which is used when keys are missing.
  */
sealed abstract class ConfigDefault {

  /**
    * Returns the default value, unless it is redacted or
    * there is no value, like when using `option` or when
    * an alternative is used instead. Only the first field
    * of a combination has the value.
    */
  def value: Option[String]

  /**
    * Returns `true` if the default value is
    * redacted; otherwise `false`.
    */
  def redacted: Boolean

  /**
    * Returns `true` if the default value is shown as it
    * would be configured; otherwise `false`, for example
    * when it is shown using `toString`.
    */
  def encoded: Boolean

  /**
    * Returns `true` if the default is for a combination
    * of values, rather than for the field; otherwise `false`.
    */
  def combined: Boolean

  /**
    * Returns the keys which have to be missing
    * for the default to be used.
    */
  def keys: List[ConfigKey]

  /**
    * Returns the conditions for when the default
    * is used, if not all keys have to be missing.
    */
  def conditions: List[ConfigCondition]
}

private[ciris] object ConfigDefault {
  final case class ConfigDefaultImpl(
    value: Option[String],
    redacted: Boolean,
    encoded: Boolean,
    combined: Boolean,
    keys: List[ConfigKey],
    conditions: List[ConfigCondition]
  ) extends ConfigDefault {
    override final def toString: String = {
      val shown = if (redacted) List("redacted") else value.map(value => s"value = $value").toList
      val whole = if (combined) List("combined") else Nil
      val missing = s"keys = ${keys.map(_.description).mkString(", ")}"
      val when = conditions.map(condition => s"when ${condition.description}")
      (shown ++ whole ++ (missing :: when)).mkString("ConfigDefault(", ", ", ")")
    }
  }
}
